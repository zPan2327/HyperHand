package io.github.zpan2327.hyperhand

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import io.github.zpan2327.hyperhand.glass.dialogs.LocalNumberPicker
import io.github.zpan2327.hyperhand.smartkey.data.RuleRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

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
@Composable
fun SettingsScreen(
    values: SettingsValues,
    vm: SettingsViewModel,
    statusInsetPx: Int,
    bottomInsetPx: Int,
    onOpenKeyMapping: () -> Unit,
) {
    val scroll = rememberScrollState()
    val density = LocalDensity.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val collapse by remember {
        derivedStateOf {
            val headerPx = with(density) { HyperDimens.headerBlock.toPx() }
            (scroll.value / headerPx).coerceIn(0f, 1f)
        }
    }
    val topPad = with(density) { statusInsetPx.toDp() } + HyperDimens.barH + HyperDimens.headerBlock
    val bottomPad = with(density) { bottomInsetPx.toDp() } + 106.dp

    // 高级参数展开态：旧版是 static，跨 Activity 重建保留；rememberSaveable 等价。
    var advancedOpen by rememberSaveable { mutableStateOf(false) }

    // 按键映射总开关（写 RuleRepository，异步，失败要回退）。
    var smartKeyOn by remember {
        mutableStateOf(runCatching { RuleRepository(context).isMasterEnabled() }.getOrDefault(true))
    }
    var smartKeySummary by remember { mutableStateOf(smartKeySummaryText(context)) }
    var status by remember { mutableStateOf("") }
    var restarting by remember { mutableStateOf(false) }
    var confirmRestart by remember { mutableStateOf(false) }

    var chooser by remember { mutableStateOf<ChoiceRequest?>(null) }

    Box(Modifier.fillMaxSize()) {
        HyperPage(
            scrollState = scroll,
            contentPadding = PaddingValues(top = topPad, bottom = bottomPad),
        ) {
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
                if (smartKeyOn) {
                    HyperNavRow(
                        title = stringResource(R.string.set_004),
                        summary = smartKeySummary,
                        onClick = onOpenKeyMapping,
                    )
                }
            }

            // ================================================== 2. 单手模式增强
            HyperSectionTitle(stringResource(R.string.set_005))
            HyperCard {
                HyperSwitchRow(
                    title = stringResource(R.string.set_006),
                    summary = stringResource(R.string.set_007),
                    checked = values.enabled,
                    onCheckedChange = { on -> vm.edit { it.copy(enabled = on) } },
                )

                if (values.enabled) {
                    // -------------------------------------------- 常用
                    val modes = remember(context) { Cfg.modeShort(context) }
                    HyperChoiceRow(
                        title = stringResource(R.string.set_008),
                        summary = stringResource(R.string.set_009),
                        selectedText = modes.getOrElse(values.mode) { "" },
                        onClick = {
                            chooser = ChoiceRequest(
                                title = context.getString(R.string.set_008),
                                labels = modes.toList(),
                                summaries = Cfg.modeSummaries(context).toList(),
                                selected = values.mode,
                                onPick = { vm.applyMode(it) },
                            )
                        },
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

                    if (advancedOpen) {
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
                        HyperChoiceRow(
                            title = stringResource(R.string.set_051),
                            summary = stringResource(R.string.set_052),
                            selectedText = curves.getOrElse(values.animCurve) { "" },
                            onClick = {
                                chooser = ChoiceRequest(
                                    title = context.getString(R.string.set_051),
                                    labels = curves.toList(),
                                    summaries = Cfg.animCurveSummaries(context).toList(),
                                    selected = values.animCurve,
                                    onPick = { picked ->
                                        vm.edit { it.copy(animCurve = picked) }
                                        vm.commitAnimNow()
                                    },
                                )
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
                        HyperChoiceRow(
                            title = stringResource(R.string.set_060),
                            summary = stringResource(R.string.set_061),
                            selectedText = sides.getOrElse(values.topShadeSide) { "" },
                            enabled = values.topShade,
                            onClick = {
                                chooser = ChoiceRequest(
                                    title = context.getString(R.string.set_060),
                                    labels = sides.toList(),
                                    summaries = Cfg.topSideSummaries(context).toList(),
                                    selected = values.topShadeSide,
                                    onPick = { picked -> vm.edit { it.copy(topShadeSide = picked) } },
                                )
                            },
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

            // ================================================== 3. 快捷菜单滑选
            HyperSectionTitle(stringResource(R.string.set_081))
            HyperCard {
                HyperSwitchRow(
                    title = stringResource(R.string.set_082),
                    summary = stringResource(R.string.set_083),
                    checked = values.slideEnabled,
                    onCheckedChange = { on -> vm.edit { it.copy(slideEnabled = on) } },
                )
                if (values.slideEnabled) {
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

            // ================================================== 4. 个性化
            HyperSectionTitle(stringResource(R.string.section_personalize))
            HyperCard {
                HyperChoiceRow(
                    title = stringResource(R.string.row_language),
                    summary = stringResource(R.string.row_language_summary),
                    selectedText = Lang.names(context).getOrElse(Lang.currentIndex(context)) { "" },
                    onClick = {
                        chooser = ChoiceRequest(
                            title = context.getString(R.string.row_language),
                            labels = Lang.names(context).toList(),
                            summaries = Lang.summaries(context).toList(),
                            selected = Lang.currentIndex(context),
                            onPick = { picked ->
                                if (picked != Lang.currentIndex(context)) {
                                    Lang.select(context, picked)
                                }
                            },
                        )
                    },
                )
            }

            // ================================================== 5. 底部操作
            Spacer(Modifier.height(20.dp))
            HyperSecondaryButton(
                text = stringResource(R.string.set_090),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                onClick = {
                    vm.resetDefaults()
                    vm.commit()
                    status = context.getString(R.string.set_099)
                },
            )
            Spacer(Modifier.height(10.dp))
            HyperSecondaryButton(
                text = stringResource(R.string.set_091),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                enabled = !restarting,
                onClick = { confirmRestart = true },
            )
            HyperTextLabel(
                text = stringResource(R.string.set_092),
                color = hyperColors.summary,
                size = HyperText.cap,
                lineHeight = 20.sp,
                modifier = Modifier.padding(start = 4.dp, top = 10.dp, end = 4.dp),
            )
            HyperTextLabel(
                text = status.ifEmpty { stringResource(R.string.set_093) },
                color = hyperColors.section,
                size = HyperText.cap,
                lineHeight = 20.sp,
                modifier = Modifier.padding(start = 4.dp, top = 12.dp, end = 4.dp),
            )
        }

        CollapsingTopBar(
            title = stringResource(R.string.main_002),
            subtitle = stringResource(R.string.main_004),
            collapse = collapse,
            statusInsetPx = statusInsetPx,
            showLarge = true,
            plain = false,
        )
    }

    chooser?.let { req ->
        ChoiceDialog(
            request = req,
            onDismiss = { chooser = null },
        )
    }

    if (confirmRestart) {
        ConfirmDialog(
            title = stringResource(R.string.main_041),
            body = stringResource(R.string.main_042),
            confirmText = stringResource(R.string.main_043),
            onDismiss = { confirmRestart = false },
            onConfirm = {
                confirmRestart = false
                restarting = true
                status = context.getString(R.string.main_061)
                scope.launch {
                    // 必须后台：首次 su 会弹授权框，最多等 10s。
                    val hasRoot = withContext(Dispatchers.IO) { RootShell.hasRoot() }
                    if (!hasRoot) {
                        // 未授权 root 直接中止：不 killall，也不退回 reload（与旧实现一致）。
                        restarting = false
                        status = context.getString(R.string.main_062) +
                            context.getString(R.string.main_063)
                        toast(context, context.getString(R.string.main_064))
                        return@launch
                    }
                    val err = withContext(Dispatchers.IO) {
                        RootShell.su(
                            "killall com.android.systemui; killall com.miui.home; " +
                                "sleep 1; input keyevent 3",
                            25_000L,
                        )
                    }
                    restarting = false
                    if (err == null) {
                        status = context.getString(R.string.main_065) +
                            context.getString(R.string.main_066)
                        toast(context, context.getString(R.string.main_067))
                    } else {
                        // 已确认有 root、命令本身失败：让系统界面自行重启兜底。
                        runCatching {
                            context.sendBroadcast(
                                Intent(HyperHand.ACTION_SET).apply {
                                    setPackage("com.android.systemui")
                                    putExtra(Cfg.K_ACTION, "reload")
                                },
                            )
                        }
                        status = context.getString(R.string.main_068) + err +
                            context.getString(R.string.main_069)
                        toast(context, context.getString(R.string.main_070))
                    }
                }
            },
        )
    }
}

/** 破坏性操作确认框（对应旧 `Ui.confirmDialog` 的 MiuixDialog）。 */
@Composable
private fun ConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = hyperColors
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .background(colors.card, SquircleShape(32.dp))
                .padding(24.dp),
        ) {
            HyperTextLabel(
                text = title,
                color = colors.title,
                size = HyperText.hero,
                weight = HyperWeight.medium,
                lineHeight = 26.sp,
            )
            HyperTextLabel(
                text = body,
                color = colors.summary,
                size = HyperText.sum,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HyperSecondaryButton(
                    text = stringResource(android.R.string.cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                HyperPrimaryButton(
                    text = confirmText,
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm,
                )
            }
        }
    }
}

private fun toast(context: android.content.Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

// ---------------------------------------------------------------- 数值行

/**
 * 数值行：右侧当前值 + 上下双箭头，点行弹单列滚轮（`LocalNumberPicker`，
 * 与按键映射页的数值选择器是同一个组件）。选项由 min/max/step 生成，与旧
 * `ValueRow.options()` 的算法一致（上限 512 项）。
 */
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

    if (open) {
        val values = remember(min, max, step) { buildOptions(min, max, step) }
        val labels = remember(values, unit, decimals) {
            values.map { v ->
                val s = formatValue(v, decimals)
                if (unit.isEmpty()) s else "$s $unit"
            }
        }
        val startIndex = remember(values, value) { nearestIndex(values, value) }
        NumberPickerDialog(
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
}

// ---------------------------------------------------------------- 弹窗

/** 单列数值滚轮。宿主结构与旧 `MiuixNumberPickerHost` 一致（标题 + 滚轮 + 两个按钮）。 */
@Composable
private fun NumberPickerDialog(
    title: String,
    labels: List<String>,
    initialIndex: Int,
    onDismiss: () -> Unit,
    onConfirm: (Int) -> Unit,
) {
    val colors = hyperColors
    var selected by remember { mutableIntStateOf(initialIndex.coerceIn(0, labels.lastIndex.coerceAtLeast(0))) }
    val last = (labels.size - 1).coerceAtLeast(0)

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .background(colors.card, SquircleShape(32.dp))
                .padding(24.dp),
        ) {
            HyperTextLabel(
                text = title,
                color = colors.title,
                size = HyperText.row,
                weight = HyperWeight.medium,
                lineHeight = 22.sp,
            )
            LocalNumberPicker(
                value = selected.coerceIn(0, last),
                onValueChange = { selected = it },
                range = 0..last,
                label = { labels.getOrNull(it) ?: "" },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HyperSecondaryButton(
                    text = stringResource(android.R.string.cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                HyperPrimaryButton(
                    text = stringResource(android.R.string.ok),
                    modifier = Modifier.weight(1f),
                    onClick = { onConfirm(selected) },
                )
            }
        }
    }
}

/** 单选列表弹窗（触发模式 / 动画曲线 / 面板左右 / 语言）。 */
private class ChoiceRequest(
    val title: String,
    val labels: List<String>,
    val summaries: List<String>,
    val selected: Int,
    val onPick: (Int) -> Unit,
)

@Composable
private fun ChoiceDialog(
    request: ChoiceRequest,
    onDismiss: () -> Unit,
) {
    val colors = hyperColors
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .background(colors.card, SquircleShape(32.dp))
                .padding(vertical = 16.dp),
        ) {
            HyperTextLabel(
                text = request.title,
                color = colors.title,
                size = HyperText.row,
                weight = HyperWeight.medium,
                lineHeight = 22.sp,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                request.labels.forEachIndexed { index, label ->
                    val isSelected = index == request.selected
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onDismiss()
                                request.onPick(index)
                            }
                            .padding(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        HyperTextLabel(
                            text = label,
                            color = if (isSelected) colors.primary else colors.title,
                            size = HyperText.row,
                            weight = if (isSelected) HyperWeight.medium else HyperWeight.regular,
                            lineHeight = 22.sp,
                        )
                        request.summaries.getOrNull(index)?.takeIf { it.isNotEmpty() }?.let { s ->
                            HyperTextLabel(
                                text = s,
                                color = colors.summary,
                                size = HyperText.sum,
                                lineHeight = 19.sp,
                                modifier = Modifier.padding(top = 2.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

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
