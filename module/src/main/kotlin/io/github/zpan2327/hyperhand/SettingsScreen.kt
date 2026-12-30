package io.github.zpan2327.hyperhand

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.fadeOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntSize
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import io.github.zpan2327.hyperhand.smartkey.data.RuleRepository
import io.github.zpan2327.hyperhand.theme.rememberScrollEdgeHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * 卡片高度变化的动画：开关切换时卡片平滑收缩/展开。
 *
 * 旧实现 `expand()` 是手写 ValueAnimator 把容器高度从 0 量到 measuredHeight；Compose 侧
 * 用 `animateContentSize` 做同一件事 —— 内容增删后高度平滑过渡，不再「瞬间出现/消失」。
 * 刚度取 400（StiffnessMediumLow），与旧实现 300ms 的减速曲线观感接近。
 */
private val CARD_RESIZE: FiniteAnimationSpec<IntSize> =
    spring(dampingRatio = 1f, stiffness = 400f)

/**
 * 「设置」页 —— 复刻 `SettingsPage.java` 的版式与数据流。
 *
 * ```
 * 按键映射        总开关 + 「规则与按键」导航行
 * 单手模式增强    总开关 + 常用四项 + 「显示高级参数」→ 识别/触发区/外观/面板/算法
 * 快捷菜单滑选    总开关 + 角度/容差/最小行程
 * 个性化          语言
 * 底部            恢复默认 / 重启作用域 / 提示
 * ```
 *
 * | 旧实现 | 新实现 |
 * |---|---|
 * | `Ui.SwitchView` + `dirty(sw)` + `markDirty()` | `HyperSwitchRow` + `vm.edit {}`（改即提交） |
 * | `Ui.ValueRow` + `numberRow()` → NumberPicker | `NumberRow`（内部自管滚轮弹窗） |
 * | `Ui.ChoiceRow` + `choiceDropdown` | `ChoiceRow` + 列表弹窗 |
 * | `expand(box, sw, show)` 手写高度动画 | `if (checked) { … }` |
 * | `applyEnabledStates()` 手动同步 12 处禁用态 | `enabled` 由 `values` 派生 |
 *
 * 最后一条是迁移的主要收益：旧版要在 12 个位置分别 `setEnabled`，漏一处就会出现
 * 「开关关了、依赖它的行还能点」；现在是状态的纯函数，不可能不同步。
 */
/**
 * 概览页统计卡可一键锚定的设置分区（LazyColumn item 下标）。
 * - HAND：单手模式增强（item 1）
 * - SLIDE：快捷菜单滑选（item 2）
 */
enum class SettingsSection(val itemIndex: Int) {
    HAND(1),
    SLIDE(2),
}

@Composable
fun SettingsScreen(
    values: SettingsValues,
    vm: SettingsViewModel,
    statusInsetPx: Int,
    bottomInsetPx: Int,
    onOpenKeyMapping: () -> Unit,
    onOpenTheme: () -> Unit,
    scrollTarget: SettingsSection? = null,
    onScrollTargetConsumed: () -> Unit = {},
) {
    val scroll = rememberLazyListState()
    val density = LocalDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHyperHaptics()
    val edgeHaptic = rememberScrollEdgeHaptic()

    // 概览页点「单手模式增强 / 快捷菜单滑选」后直接锚定到对应分区顶部。
    LaunchedEffect(scrollTarget) {
        val target = scrollTarget ?: return@LaunchedEffect
        scroll.scrollToItem(target.itemIndex)
        onScrollTargetConsumed()
    }

    // MIUIX 的折叠行为：页面把手势接到顶栏的 nestedScrollConnection 上。
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())
    // 顶栏的模糊背板：先铺底色再录内容（同 SonyPods BarBlurHost），静止时玻璃与背景同色无痕。
    val barBg = hyperColors.bg
    val barBackdrop = rememberLayerBackdrop(backgroundColor = barBg)

    // 高级参数展开态：旧版是 static，跨 Activity 重建保留；rememberSaveable 等价。
    var advancedOpen by rememberSaveable { mutableStateOf(false) }

    // 按键映射总开关（写 RuleRepository，异步，失败要回退）。
    var smartKeyOn by remember {
        mutableStateOf(runCatching { RuleRepository(context).isMasterEnabled() }.getOrDefault(true))
    }
    var smartKeySummary by remember { mutableStateOf(smartKeySummaryText(context)) }
    var status by remember { mutableStateOf("") }
    // 恢复默认参数是破坏性操作，先弹确认框（GlassDialog）再执行。
    var confirmReset by remember { mutableStateOf(false) }


    HyperScaffold(
        title = stringResource(R.string.main_002),
        backdrop = barBackdrop,
        scrollBehavior = behavior,
    ) { inner ->
        Box(Modifier.fillMaxSize()) {
        // LazyColumn 而不是 Column + verticalScroll：后者测量时拿到无限高度约束，
        // 节点尺寸 = 内容总高度（数千 dp），而 layerBackdrop 会把**整个节点**录进
        // GraphicsLayer —— 滚动/横滑时每帧重录一张比屏幕大十几倍的图层。实测横滑
        // 90 分位帧时间 19ms（LSP 同场景 9ms），其中约 9ms 来自这层录制。
        // LazyColumn 的节点尺寸恒为屏幕大小、只组合可见项，录制成本回到屏幕量级。
        LazyColumn(
            state = scroll,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(barBackdrop)
                .hyperGlassBackground()
                .nestedScroll(behavior.nestedScrollConnection)
                .then(edgeHaptic),
            contentPadding = PaddingValues(
                start = hyperPagePadding(),
                end = hyperPagePadding(),
                top = inner.calculateTopPadding(),
                bottom = inner.calculateBottomPadding() + 106.dp,
            ),
        ) {
            // 大标题由 TopAppBar(largeTitle) 钉在条体内（上滑不随内容位移，SonyPods 同款）；
            // 原副标题“改动后立即生效”按需求删除，首个元素即分组标题（SonyPods SettingsPage 同构）。

            item {
            // ================================================== 1. 按键映射
            HyperSectionTitle(stringResource(R.string.set_001))
            HyperCard {
                HyperSwitchRow(
                    title = stringResource(R.string.set_002),
                    summary = stringResource(R.string.set_003),
                    checked = smartKeyOn,
                    onCheckedChange = { next ->
                        scope.launch {
                            val ok = withContext(Dispatchers.IO) {
                                runCatching { RuleRepository(context).setMasterEnabled(next) }
                                    .getOrDefault(false)
                            }
                            if (ok) {
                                smartKeyOn = next
                                status = context.getString(
                                    if (next) R.string.set_095 else R.string.set_096,
                                )
                            } else {
                                status = context.getString(R.string.set_094)
                            }
                        }
                    },
                )
                AnimatedVisibility(
                    visible = smartKeyOn,
                    enter = expandVertically(
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(animationSpec = tween(160)),
                    exit = shrinkVertically(
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(animationSpec = tween(120)),
                ) {
                    Column {

                        HyperNavRow(
                            title = stringResource(R.string.set_004),
                            summary = smartKeySummary,
                            onClick = onOpenKeyMapping,
                        )
                
                    }
                }
            }
            }

            item {
            // ================================================== 2. 单手模式增强
            HyperSectionTitle(stringResource(R.string.set_005))
            HyperCard {
                HyperSwitchRow(
                    title = stringResource(R.string.set_006),
                    summary = stringResource(R.string.set_007),
                    checked = values.enabled,
                    onCheckedChange = { on -> vm.edit { it.copy(enabled = on) } },
                )

                AnimatedVisibility(
                    visible = values.enabled,
                    enter = expandVertically(
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(animationSpec = tween(160)),
                    exit = shrinkVertically(
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(animationSpec = tween(120)),
                ) {
                    Column {

                        // -------------------------------------------- 常用
                        val modes = remember(context) { Cfg.modeShort(context) }
                        HyperDropdownRow(
                            title = stringResource(R.string.set_008),
                            summary = stringResource(R.string.set_009),
                            options = modes.toList(),
                            selectedIndex = values.mode,
                            onSelect = { vm.applyMode(it) },
                        )
                        HyperSwitchRow(
                            title = stringResource(R.string.set_010),
                            summary = stringResource(R.string.set_011),
                            checked = values.blurBg,
                            onCheckedChange = { on -> vm.edit { it.copy(blurBg = on) } },
                        )
                        HyperSwitchRow(
                            title = stringResource(R.string.set_012),
                            summary = stringResource(R.string.set_013),
                            checked = values.topShade,
                            onCheckedChange = { on -> vm.edit { it.copy(topShade = on) } },
                        )
                        HyperSwitchRow(
                            title = stringResource(R.string.set_014),
                            summary = stringResource(R.string.set_015),
                            checked = advancedOpen,
                            onCheckedChange = { advancedOpen = it },
                        )

                        AnimatedVisibility(
                        visible = advancedOpen,
                        enter = expandVertically(
                            animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                            expandFrom = Alignment.Top,
                        ) + fadeIn(animationSpec = tween(160)),
                        exit = shrinkVertically(
                            animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                            shrinkTowards = Alignment.Top,
                        ) + fadeOut(animationSpec = tween(120)),
                    ) {
                        Column {

                                // ------------------------------------------ 识别判定
                                HyperCardSection(stringResource(R.string.set_016))
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_017),
                                    summary = stringResource(R.string.set_018),
                                    checked = values.monitorEnabled,
                                    onCheckedChange = { on -> vm.edit { it.copy(monitorEnabled = on) } },
                                )
                                NumberRow(stringResource(R.string.set_019), stringResource(R.string.set_020), "dp", values.minDyDp, 0, 0f, 60f, 1f) { v ->
                                    vm.edit { it.copy(minDyDp = v) }
                                }
                                NumberRow(stringResource(R.string.set_021), stringResource(R.string.set_022), "dp/s", values.minVelDp, 0, 0f, 800f, 10f) { v ->
                                    vm.edit { it.copy(minVelDp = v) }
                                }
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_023),
                                    summary = stringResource(R.string.set_024),
                                    checked = values.slowEnabled,
                                    onCheckedChange = { on -> vm.edit { it.copy(slowEnabled = on) } },
                                )
                                NumberRow(stringResource(R.string.set_025), stringResource(R.string.set_026), "dp", values.slowDyDp, 0, 1f, 120f, 1f, values.slowEnabled) { v ->
                                    vm.edit { it.copy(slowDyDp = v) }
                                }
                                NumberRow(stringResource(R.string.set_027), stringResource(R.string.set_028), "dp/s", values.minAvgVelDp, 0, 0f, 400f, 5f, values.slowEnabled) { v ->
                                    vm.edit { it.copy(minAvgVelDp = v) }
                                }
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_029),
                                    summary = stringResource(R.string.set_030),
                                    checked = values.endBoost,
                                    onCheckedChange = { on -> vm.edit { it.copy(endBoost = on) } },
                                )
                                NumberRow(stringResource(R.string.set_031), stringResource(R.string.set_032), "dp", values.endZoneDp, 0, 8f, 80f, 1f, values.endBoost) { v ->
                                    vm.edit { it.copy(endZoneDp = v) }
                                }
                                NumberRow(stringResource(R.string.set_033), stringResource(R.string.set_034), "", values.minConfidence, 2, 0.10f, 1.0f, 0.02f) { v ->
                                    vm.edit { it.copy(minConfidence = v) }
                                }

                                // ------------------------------------------ 触发区
                                HyperCardSection(stringResource(R.string.set_035))
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_036),
                                    summary = stringResource(R.string.set_037),
                                    checked = values.zoneRatioMode,
                                    onCheckedChange = { on -> vm.edit { it.copy(zoneRatioMode = on) } },
                                )
                                NumberRow(stringResource(R.string.set_038), stringResource(R.string.set_039), "%", values.zoneRatio * 100f, 0, 5f, 30f, 1f, values.zoneRatioMode) { v ->
                                    vm.edit { it.copy(zoneRatio = v / 100f) }
                                }
                                // 与「按比例」互斥：开了比例就不按 dp（对应旧 applyEnabledStates 的 !zoneRatioMode）。
                                NumberRow(stringResource(R.string.set_040), stringResource(R.string.set_041), "dp", values.zoneDp, 0, 20f, 200f, 1f, !values.zoneRatioMode) { v ->
                                    vm.edit { it.copy(zoneDp = v) }
                                }
                                NumberRow(stringResource(R.string.set_042), stringResource(R.string.set_043), "%", values.widthRatio * 100f, 0, 20f, 100f, 5f) { v ->
                                    vm.edit { it.copy(widthRatio = v / 100f) }
                                }
                                NumberRow(stringResource(R.string.set_044), stringResource(R.string.set_045), "%", values.zoneBias * 100f, 0, -40f, 40f, 5f) { v ->
                                    vm.edit { it.copy(zoneBias = v / 100f) }
                                }

                                // ------------------------------------------ 外观与动效
                                HyperCardSection(stringResource(R.string.set_046))
                                NumberRow(stringResource(R.string.set_047), stringResource(R.string.set_048), "dp", values.blurRadiusDp, 0, 0f, 60f, 1f, values.blurBg) { v ->
                                    vm.edit { it.copy(blurRadiusDp = v) }
                                }
                                NumberRow(stringResource(R.string.set_049), stringResource(R.string.set_050), "%", values.blurDim, 0, 0f, 60f, 1f, values.blurBg) { v ->
                                    vm.edit { it.copy(blurDim = v) }
                                }
                                val curves = remember(context) { Cfg.animCurveShort(context) }
                                HyperDropdownRow(
                                    title = stringResource(R.string.set_051),
                                    summary = stringResource(R.string.set_052),
                                    options = curves.toList(),
                                    selectedIndex = values.animCurve,
                                    onSelect = { picked ->
                                        vm.edit { it.copy(animCurve = picked) }
                                        vm.commitAnimNow()
                                    },
                                )
                                NumberRow(stringResource(R.string.set_053), stringResource(R.string.set_054), "×", values.animScale, 2, 0.60f, 2.00f, 0.05f) { v ->
                                    vm.edit { it.copy(animScale = v) }
                                    vm.commitAnimNow()
                                }

                                // ------------------------------------------ 面板手势与互斥
                                HyperCardSection(stringResource(R.string.set_057))
                                NumberRow(stringResource(R.string.set_058), stringResource(R.string.set_059), "dp", values.topShadeDyDp, 0, 8f, 80f, 1f, values.topShade) { v ->
                                    vm.edit { it.copy(topShadeDyDp = v) }
                                }
                                val sides = remember(context) { Cfg.topSideShort(context) }
                                HyperDropdownRow(
                                    title = stringResource(R.string.set_060),
                                    summary = stringResource(R.string.set_061),
                                    options = sides.toList(),
                                    selectedIndex = values.topShadeSide,
                                    enabled = values.topShade,
                                    onSelect = { picked -> vm.edit { it.copy(topShadeSide = picked) } },
                                )
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_062),
                                    summary = stringResource(R.string.set_063),
                                    checked = values.shadeGuard,
                                    onCheckedChange = { on -> vm.edit { it.copy(shadeGuard = on) } },
                                )
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_064),
                                    summary = stringResource(R.string.set_065),
                                    checked = values.claimZone,
                                    onCheckedChange = { on -> vm.edit { it.copy(claimZone = on) } },
                                )
                                NumberRow(stringResource(R.string.set_066), stringResource(R.string.set_067), "dp", values.launcherHotDp, 0, 0f, 40f, 1f) { v ->
                                    vm.edit { it.copy(launcherHotDp = v) }
                                }

                                // ------------------------------------------ 算法细节
                                HyperCardSection(stringResource(R.string.set_068))
                                HyperSwitchRow(
                                    title = stringResource(R.string.set_069),
                                    summary = stringResource(R.string.set_070),
                                    checked = values.adaptive,
                                    onCheckedChange = { on -> vm.edit { it.copy(adaptive = on) } },
                                )
                                NumberRow(stringResource(R.string.set_071), stringResource(R.string.set_072), "ms", values.velWindowMs, 0, 20f, 200f, 5f) { v ->
                                    vm.edit { it.copy(velWindowMs = v) }
                                }
                                NumberRow(stringResource(R.string.set_073), stringResource(R.string.set_074), "dp/s", values.maxVelocityDp, 0, 300f, 8000f, 100f) { v ->
                                    vm.edit { it.copy(maxVelocityDp = v) }
                                }
                                NumberRow(stringResource(R.string.set_075), stringResource(R.string.set_076), "", values.minMonotonic, 2, 0.40f, 1.0f, 0.02f) { v ->
                                    vm.edit { it.copy(minMonotonic = v) }
                                }
                                NumberRow(stringResource(R.string.set_077), stringResource(R.string.set_078), stringResource(R.string.unit_times), values.maxSlope, 1, 0.5f, 4.0f, 0.1f) { v ->
                                    vm.edit { it.copy(maxSlope = v) }
                                }
                                NumberRow(stringResource(R.string.set_079), stringResource(R.string.set_080), "ms", values.cooldownMs, 0, 0f, 2000f, 50f) { v ->
                                    vm.edit { it.copy(cooldownMs = v) }
                                }
                        
                        }
                    }
                
                    }
                }
            }
            }

            item {
            // ================================================== 3. 快捷菜单滑选
            HyperSectionTitle(stringResource(R.string.set_081))
            HyperCard {
                HyperSwitchRow(
                    title = stringResource(R.string.set_082),
                    summary = stringResource(R.string.set_083),
                    checked = values.slideEnabled,
                    onCheckedChange = { on -> vm.edit { it.copy(slideEnabled = on) } },
                )
                AnimatedVisibility(
                    visible = values.slideEnabled,
                    enter = expandVertically(
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                        expandFrom = Alignment.Top,
                    ) + fadeIn(animationSpec = tween(160)),
                    exit = shrinkVertically(
                        animationSpec = spring(dampingRatio = 0.9f, stiffness = 420f),
                        shrinkTowards = Alignment.Top,
                    ) + fadeOut(animationSpec = tween(120)),
                ) {
                    Column {

                        NumberRow(stringResource(R.string.set_084), stringResource(R.string.set_085), "°", values.slideAngleDeg, 0, 15f, 90f, 5f) { v ->
                            vm.edit { it.copy(slideAngleDeg = v) }
                        }
                        NumberRow(stringResource(R.string.set_086), stringResource(R.string.set_087), "dp", values.slideSlopDp, 0, 2f, 40f, 1f) { v ->
                            vm.edit { it.copy(slideSlopDp = v) }
                        }
                        NumberRow(stringResource(R.string.set_088), stringResource(R.string.set_089), "dp", values.slideMinTravelDp, 0, 4f, 60f, 1f) { v ->
                            vm.edit { it.copy(slideMinTravelDp = v) }
                        }
                
                    }
                }
            }
            }

            item {
            // ================================================== 4. 个性化
            HyperSectionTitle(stringResource(R.string.section_personalize))
            HyperCard {
                HyperDropdownRow(
                    title = stringResource(R.string.row_language),
                    summary = stringResource(R.string.row_language_summary),
                    options = Lang.names(context).toList(),
                    selectedIndex = Lang.currentIndex(context),
                    onSelect = { picked ->
                        if (picked != Lang.currentIndex(context)) {
                            Lang.select(context, picked)
                        }
                    },
                )
                HyperNavRow(
                    title = stringResource(R.string.row_theme),
                    summary = stringResource(R.string.row_theme_summary),
                    onClick = onOpenTheme,
                )
            }
            }

            item {
            // ================================================== 5. 底部操作
            // 只保留「恢复默认参数」；重启入口统一在概览页右上角菜单。
            // 文字用危险红（SonyPods 警示红 #FF5A52），提示这是破坏性操作。
            Spacer(Modifier.height(20.dp))
            HyperSecondaryButton(
                text = stringResource(R.string.set_090),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                contentColor = HyperDanger,
                onClick = { confirmReset = true },
            )
            }
        }
        }


        // 恢复默认参数的确认框（破坏性操作，先问再做）。
        // 始终保留在组合树里，由 show 驱动显隐：GlassDialog / WindowDialog 的收起动画
        // 需要组件留在树上播完，之前在 `if (confirmReset)` 里会直接卸载导致动画断掉。
        val dialogBackdrop = LocalHyperBackdrop.current
        val onOk: () -> Unit = {
            haptics.clickPrimary()
            confirmReset = false
            vm.resetDefaults()
            vm.commit()
            status = context.getString(R.string.set_099)
        }
        if (dialogBackdrop != null) {
            GlassDialog(
                show = confirmReset,
                onDismissRequest = { confirmReset = false },
                backdrop = dialogBackdrop,
                title = stringResource(R.string.set_090),
                summary = stringResource(R.string.set_103),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GlassDialogButton(
                        onClick = {
                            haptics.tick()
                            confirmReset = false
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(android.R.string.cancel)) }
                    GlassDialogButton(
                        onClick = onOk,
                        modifier = Modifier.weight(1f),
                        role = GlassDialogButtonRole.Primary,
                    ) { Text(stringResource(android.R.string.ok)) }
                }
            }
        } else {
            WindowDialog(
                show = confirmReset,
                title = stringResource(R.string.set_090),
                summary = stringResource(R.string.set_103),
                onDismissRequest = { confirmReset = false },
                onDismissFinished = {},
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    TextButton(
                        text = stringResource(android.R.string.cancel),
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            confirmReset = false
                        },
                    )
                    TextButton(
                        text = stringResource(android.R.string.ok),
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.textButtonColorsPrimary(),
                        onClick = onOk,
                    )
                }
            }
        }
    }
}

@Composable
private fun NumberRow(
    title: String,
    summary: String,
    unit: String,
    value: Float,
    decimals: Int,
    min: Float,
    max: Float,
    step: Float,
    enabled: Boolean = true,
    onChange: (Float) -> Unit,
) {
    var open by remember { mutableStateOf(false) }

    HyperValueRow(
        title = title,
        summary = summary,
        value = formatValue(value, decimals),
        unit = unit,
        enabled = enabled,
        onClick = { if (enabled) open = true },
    )

    val values = remember(min, max, step) { buildOptions(min, max, step) }
    val labels = remember(values, unit, decimals) {
        values.map { v ->
            val s = formatValue(v, decimals)
            if (unit.isEmpty()) s else "$s $unit"
        }
    }
    val startIndex = remember(values, value) { nearestIndex(values, value) }
    // 始终保留在组合树中，由 show 驱动显隐：GlassDialog 的收起动画需要组件留到动画结束。
    NumberPickerDialog(
        show = open,
        title = title,
        labels = labels,
        initialIndex = startIndex,
        onDismiss = { open = false },
        onConfirm = { index ->
            open = false
            values.getOrNull(index)?.let(onChange)
        },
    )
}

// ---------------------------------------------------------------- 弹窗

/** 单列数值滚轮。宿主结构与旧 `MiuixNumberPickerHost` 一致（标题 + 滚轮 + 两个按钮）。 */
@Composable
private fun NumberPickerDialog(
    show: Boolean,
    title: String,
    labels: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val last = (labels.size - 1).coerceAtLeast(0)
    val haptics = rememberHyperHaptics()
    var selected by remember {
        mutableIntStateOf(initialIndex.coerceIn(0, last))
    }
    // 每次打开时把滚轮重置到当前值（关闭后保留到退出动画结束，避免收起时跳变）。
    LaunchedEffect(show) {
        if (show) selected = initialIndex.coerceIn(0, last)
    }

    val dialogBackdrop = LocalHyperBackdrop.current
    val picker: @Composable () -> Unit = {
        NumberPicker(
            value = selected,
            onValueChange = { selected = it },
            range = 0..last,
            label = { labels.getOrNull(it) ?: "" },
            modifier = Modifier.fillMaxWidth(),
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (dialogBackdrop != null) {
                GlassDialogButton(
                    onClick = {
                        haptics.tick()
                        onDismiss()
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(android.R.string.cancel)) }
                GlassDialogButton(
                    onClick = {
                        haptics.clickPrimary()
                        onConfirm(selected)
                    },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text(stringResource(android.R.string.ok)) }
            } else {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptics.tick()
                        onDismiss()
                    },
                )
                TextButton(
                    text = stringResource(android.R.string.ok),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        haptics.clickPrimary()
                        onConfirm(selected)
                    },
                )
            }
        }
    }
    if (dialogBackdrop != null) {
        GlassDialog(
            show = show,
            onDismissRequest = onDismiss,
            backdrop = dialogBackdrop,
            title = title,
        ) { picker() }
    } else {
        WindowDialog(
            show = show,
            title = title,
            onDismissRequest = onDismiss,
            onDismissFinished = {},
        ) { picker() }
    }
}

/** 单选列表弹窗（触发模式 / 动画曲线 / 面板左右 / 语言）。 */

// ---------------------------------------------------------------- 工具

/** 与 `Ui.fmt` 逐字一致：0 位小数走整数，其余 US locale 固定小数位。 */
private fun formatValue(value: Float, decimals: Int): String =
    if (decimals <= 0) {
        Math.round(value).toString()
    } else {
        String.format(Locale.US, "%." + decimals + "f", value)
    }

/** 由 min/max/step 生成选项，与旧 `ValueRow.options()` 同算法（最多 512 项）。 */
private fun buildOptions(min: Float, max: Float, step: Float): List<Float> {
    if (step <= 0f || max < min) return listOf(min)
    val count = minOf(512, Math.round((max - min) / step) + 1)
    return List(count) { i -> minOf(max, min + i * step) }
}

/** 当前值可能不在步长网格上：取最近的一项，保证「打开时高亮的就是当前值」。 */
private fun nearestIndex(values: List<Float>, value: Float): Int {
    var best = 0
    var diff = if (values.isEmpty()) 0f else Math.abs(values[0] - value)
    for (i in values.indices) {
        val d = Math.abs(values[i] - value)
        if (d < diff) {
            diff = d
            best = i
        }
    }
    return best
}

/** 按键映射入口副标题：只报规则条数（对应旧 `smartKeySummary()`）。 */
private fun smartKeySummaryText(context: android.content.Context): String = try {
    val rules = RuleRepository(context).loadRules()
    val enabled = rules.count { it.enabled }
    when {
        rules.isEmpty() -> context.getString(R.string.set_097)
        enabled == rules.size -> context.resources.getQuantityString(
            R.plurals.set_rules_count, rules.size, rules.size,
        )
        else -> context.resources.getQuantityString(
            R.plurals.set_rules_count_enabled, rules.size, rules.size, enabled,
        )
    }
} catch (t: Throwable) {
    context.getString(R.string.set_098)
}
