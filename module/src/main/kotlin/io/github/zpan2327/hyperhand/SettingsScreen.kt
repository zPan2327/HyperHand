package io.github.zpan2327.hyperhand

import android.widget.Toast
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.preference.ArrowPreference
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.draw.alpha
import androidx.compose.runtime.withFrameNanos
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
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
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.layerBackdrop
import io.github.zpan2327.hyperhand.smartkey.data.RuleRepository
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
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

/**
 * 锚点滚动曲线：全程单调、速度连续，不会中途停下再启动。
 * 起步轻快，随后平滑减速，末段拖着一条缓出的长尾轻轻落位 —— 「最后一下」的
 * 非线性停顿来自减速收尾，而不是两段动画拼接。
 */
private val AnchorScrollEasing = CubicBezierEasing(0.22f, 0f, 0f, 1f)

/** 当前滚动位置（像素）：前面各项高度之和 + 首个可见项已滚过的偏移。尺寸未齐时返回 null。 */
private fun scrollOffsetPx(scroll: LazyListState, itemSizes: Map<Int, Int>): Float? {
    var sum = 0
    for (i in 0 until scroll.firstVisibleItemIndex) {
        val size = itemSizes[i] ?: return null
        sum += size
    }
    return sum + scroll.firstVisibleItemScrollOffset.toFloat()
}

/**
 * 锚点滚动到指定 item：顶栏折叠与列表滚动在**同一个逐帧循环**里同步推进，只有一次连续运动。
 *
 * 用 `scrollToItem` 按进度精确落位，不走 nestedScroll 通道（顶栏 `onPreScroll` 就不会吃掉位移），
 * 同时按同一进度手动写 `heightOffset` 与 `contentOffset`，顶栏磨砂随滚动自然出现。
 */
private suspend fun animateAnchorScroll(
    scroll: LazyListState,
    behavior: ScrollBehavior,
    distance: Float,
    itemSizes: Map<Int, Int>,
    itemIndex: Int,
) {
    val state = behavior.state
    val limit = state.heightOffsetLimit
    val startScroll = scrollOffsetPx(scroll, itemSizes)
    if (startScroll == null) {
        // 极少见：项高度还没量齐，退回直接定位，保证落点正确。
        scroll.scrollToItem(itemIndex)
        if (limit < 0f) state.heightOffset = limit
        state.contentOffset = -distance
        return
    }

    val fromHeight = state.heightOffset
    val targetHeight = if (limit < 0f) limit else fromHeight
    val durationNanos = 680_000_000L
    var startNanos = -1L
    while (true) {
        val now = withFrameNanos { it }
        if (startNanos < 0L) startNanos = now
        val t = ((now - startNanos).toFloat() / durationNanos).coerceIn(0f, 1f)
        val p = AnchorScrollEasing.transform(t)

        val pos = startScroll + (distance - startScroll) * p
        var remain = pos.coerceAtLeast(0f)
        var idx = 0
        while (idx < itemIndex) {
            val size = itemSizes[idx] ?: break
            if (remain < size) break
            remain -= size
            idx++
        }
        scroll.scrollToItem(idx, remain.toInt())
        state.heightOffset = fromHeight + (targetHeight - fromHeight) * p
        state.contentOffset = -pos
        if (t >= 1f) break
    }
    // 消除逐帧取整带来的零头，精确落在目标项顶部。
    scroll.scrollToItem(itemIndex, 0)
    state.heightOffset = targetHeight
    state.contentOffset = -distance
}

/** 锚点到位后指向目标选项的灰色填充反馈（类似按压态）：淡入 → 保持 → 淡出，总时长约 1s。 */
@Composable
private fun AnchorTargetHighlight(active: Boolean, modifier: Modifier = Modifier) {
    val alpha = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active) {
            alpha.animateTo(1f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
        } else {
            alpha.animateTo(0f, tween(durationMillis = 200, easing = FastOutSlowInEasing))
        }
    }
    if (alpha.value > 0.001f) {
        val fill = MiuixTheme.colorScheme.onSurface.copy(alpha = 0.10f * alpha.value)
        Box(
            modifier = modifier
                .clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp))
                .background(fill),
        )
    }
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
    active: Boolean = true,
    moduleActive: Boolean = true,
) {
    val scroll = rememberLazyListState()
    val density = LocalDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHyperHaptics()

    // MIUIX 的折叠行为：页面把手势接到顶栏的 nestedScrollConnection 上。
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())

    // 记住出现过的 item 高度：锚点滚动需要算出目标项顶部的绝对偏移，才能把滚动量同步给顶栏。
    val itemSizes = remember { mutableMapOf<Int, Int>() }
    // 锚点到位后要短暂高亮的目标分区（灰色填充反馈）；highlightSeq 保证连续点同一项也会重新计时。
    var highlightTarget by remember { mutableStateOf<SettingsSection?>(null) }
    var highlightSeq by remember { mutableIntStateOf(0) }

    // 高亮计时独立于 scrollTarget 的 LaunchedEffect：onScrollTargetConsumed() 会把外部
    // scrollTarget 置回 null 从而取消锚点协程，放在同一个协程里 delay 会导致永远不清理高亮。
    // 总时长：淡入 120ms + 保持 680ms + 淡出 200ms ≈ 1s。
    LaunchedEffect(highlightSeq) {
        if (highlightTarget != null) {
            delay(800L)
            highlightTarget = null
        }
    }

    // 概览页点「单手模式增强 / 快捷菜单滑选」：等 Pager 切到设置页并停稳后再滚动（`active`），
    // 避免切页动画与滚动同时进行造成落点偏移；跳转后把滚动距离按手势滚动的语义同步给
    // 顶栏状态机（否则跳过去后顶栏的玻璃/模糊不会亮起）。
    LaunchedEffect(scrollTarget, active) {
        val target = scrollTarget ?: return@LaunchedEffect
        if (!active) return@LaunchedEffect
        // 等目标项之前的所有 item 高度都量到（进入设置页第一帧通常就能拿到 0/1/2）。
        val distance = snapshotFlow {
            scroll.layoutInfo.visibleItemsInfo.forEach { itemSizes[it.index] = it.size }
            var sum = 0
            var complete = true
            for (i in 0 until target.itemIndex) {
                val size = itemSizes[i]
                if (size == null) {
                    complete = false
                    break
                }
                sum += size
            }
            if (complete) sum else -1
        }.first { it >= 0 }.toFloat()
        animateAnchorScroll(scroll, behavior, distance, itemSizes, target.itemIndex)
        highlightTarget = target
        highlightSeq++
        onScrollTargetConsumed()
    }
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
    // 日志对话框与清除确认框状态；统计信息异步读取（IO 线程）。
    var showLogDialog by remember { mutableStateOf(false) }
    var confirmClearLogs by remember { mutableStateOf(false) }
    val logExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri ->
        if (uri != null) {
            scope.launch(Dispatchers.IO) {
                val ok = runCatching {
                    val stream = context.contentResolver.openOutputStream(uri)
                        ?: throw IllegalStateException("openOutputStream returned null")
                    stream.use { out -> HyperLog.exportZip(context, out) }
                    true
                }.getOrDefault(false)
                withContext(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        context.getString(if (ok) R.string.log_toast_export_ok else R.string.log_toast_export_fail),
                        Toast.LENGTH_SHORT,
                    ).show()
                }
            }
        }
    }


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
                .scrollEndHaptic()
                .overScrollTopAppBar(behavior)
                .nestedScroll(behavior.nestedScrollConnection),
            overscrollEffect = null,
            contentPadding = PaddingValues(
                start = hyperPagePadding(),
                end = hyperPagePadding(),
                top = inner.calculateTopPadding(),
                // 底部多留一些：保证「快捷菜单滑选」分区也能滚到屏幕顶部（锚点定位），
                // 同时不改变原有可滚动范围之外的任何行为。
                bottom = inner.calculateBottomPadding() + 190.dp,
            ),
        ) {
            // 大标题由 TopAppBar(largeTitle) 钉在条体内（上滑不随内容位移，SonyPods 同款）；
            // 原副标题“改动后立即生效”按需求删除，首个元素即分组标题（SonyPods SettingsPage 同构）。

            item {
            ModuleGateBox(enabled = moduleActive) {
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
            }

            item {
            ModuleGateBox(enabled = moduleActive) {
            // ================================================== 2. 单手模式增强
            HyperSectionTitle(stringResource(R.string.set_005))
            HyperCard {
                Box(Modifier.fillMaxWidth()) {
                    HyperSwitchRow(
                        title = stringResource(R.string.set_006),
                        summary = stringResource(R.string.set_007),
                        checked = values.enabled,
                        onCheckedChange = { on -> vm.edit { it.copy(enabled = on) } },
                    )
                    AnchorTargetHighlight(
                        active = highlightTarget == SettingsSection.HAND,
                        modifier = Modifier.matchParentSize(),
                    )
                }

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
            }

            item {
            ModuleGateBox(enabled = moduleActive) {
            // ================================================== 3. 快捷菜单滑选
            HyperSectionTitle(stringResource(R.string.set_081))
            HyperCard {
                Box(Modifier.fillMaxWidth()) {
                    HyperSwitchRow(
                        title = stringResource(R.string.set_082),
                        summary = stringResource(R.string.set_083),
                        checked = values.slideEnabled,
                        onCheckedChange = { on -> vm.edit { it.copy(slideEnabled = on) } },
                    )
                    AnchorTargetHighlight(
                        active = highlightTarget == SettingsSection.SLIDE,
                        modifier = Modifier.matchParentSize(),
                    )
                }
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
            // ================================================== 4.5 日志（参考 KernelSU 导出诊断）
            HyperSectionTitle(stringResource(R.string.section_log))
            HyperCard {
                HyperNavRow(
                    title = stringResource(R.string.log_row_title),
                    summary = stringResource(R.string.log_row_summary, HyperLog.RETENTION_DAYS),
                    onClick = {
                        haptics.tick()
                        HyperLog.i("UI", "open log dialog")
                        showLogDialog = true
                    },
                )
            }
            }

            item {
            ModuleGateBox(enabled = moduleActive) {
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

        // 日志对话框：1:1 参考 KernelSU SendLogDialog 的结构——
        // 只保留居中标题 + 卡片内两行纯标题动作（导出 / 清除）+ 底部整宽取消按钮，去掉多余说明文字。
        val logDialogContent: @Composable () -> Unit = {
            Text(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp, bottom = 12.dp),
                text = stringResource(R.string.log_dialog_title),
                fontSize = MiuixTheme.textStyles.title4.fontSize,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
                textAlign = TextAlign.Center,
                color = MiuixTheme.colorScheme.onSurface,
            )
            GlassCard(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 24.dp),
                insideMargin = PaddingValues(0.dp),
            ) {
                ArrowPreference(
                    title = stringResource(R.string.log_export),
                    summary = null,
                    onClick = {
                        haptics.clickPrimary()
                        showLogDialog = false
                        HyperLog.i("Log", "user tapped export logs")
                        logExportLauncher.launch(HyperLog.defaultZipName())
                    },
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(0.5.dp)
                        .background(MiuixTheme.colorScheme.dividerLine),
                )
                ArrowPreference(
                    title = stringResource(R.string.log_clear),
                    summary = null,
                    onClick = {
                        haptics.tick()
                        // 先收起主日志框再弹确认框；取消确认时再回到主日志框。
                        showLogDialog = false
                        confirmClearLogs = true
                    },
                    insideMargin = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                )
            }
            GlassDialogButton(
                onClick = {
                    haptics.tick()
                    showLogDialog = false
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp, bottom = 24.dp)
                    .padding(horizontal = 24.dp),
            ) {
                Text(stringResource(android.R.string.cancel), style = MiuixTheme.textStyles.button)
            }
        }

        val confirmClearLogDialogContent: @Composable () -> Unit = {
            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GlassDialogButton(
                    onClick = {
                        confirmClearLogs = false
                        showLogDialog = true
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(android.R.string.cancel)) }
                GlassDialogButton(
                    onClick = {
                        haptics.tick()
                        confirmClearLogs = false
                        scope.launch(Dispatchers.IO) {
                            HyperLog.clear(context)
                            withContext(Dispatchers.Main) {
                                Toast.makeText(context, R.string.log_toast_cleared, Toast.LENGTH_SHORT).show()
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                ) { Text(text = stringResource(R.string.log_clear), color = HyperDanger) }
            }
        }

        GlassDialog(
            show = showLogDialog,
            onDismissRequest = { showLogDialog = false },
            backdrop = dialogBackdrop,
            insideMargin = androidx.compose.ui.unit.DpSize(0.dp, 0.dp),
        ) { logDialogContent() }

        if (dialogBackdrop != null) {
            GlassDialog(
                show = confirmClearLogs,
                onDismissRequest = { confirmClearLogs = false },
                backdrop = dialogBackdrop,
                title = stringResource(R.string.log_clear),
                summary = stringResource(R.string.log_clear_confirm_summary),
            ) { confirmClearLogDialogContent() }
        } else {
            WindowDialog(
                show = confirmClearLogs,
                title = stringResource(R.string.log_clear),
                summary = stringResource(R.string.log_clear_confirm_summary),
                onDismissRequest = { confirmClearLogs = false },
                onDismissFinished = {},
            ) { confirmClearLogDialogContent() }
        }
    }
}

@Composable
private fun ModuleGateBox(enabled: Boolean, content: @Composable () -> Unit) {
    Box(modifier = if (enabled) Modifier else Modifier.alpha(0.4f)) {
        // LazyColumn 的 item 会把多个子项纵向排列，Box 会把标题与卡片叠在左上角；
        // 用 Column 保持原有的「标题在上、卡片在下」排布，外层 Box 仅用于叠放透明点击遮罩。
        Column { content() }
        if (!enabled) {
            // 透明可点击遮罩盖在最上层吃掉全部点击（不吞纵向滑动，列表仍可滚动查看）。
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        enabled = true,
                        onClick = {},
                    ),
            )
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
