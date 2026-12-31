package io.github.zpan2327.hyperhand.smartkey.ui

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.zpan2327.hyperhand.glass.HhIcons
import io.github.zpan2327.hyperhand.glass.R
import io.github.zpan2327.hyperhand.smartkey.data.ActionType
import io.github.zpan2327.hyperhand.smartkey.data.Condition
import io.github.zpan2327.hyperhand.smartkey.data.KeyMapping
import io.github.zpan2327.hyperhand.smartkey.data.KeyType
import io.github.zpan2327.hyperhand.smartkey.data.PressType
import io.github.zpan2327.hyperhand.smartkey.data.TimeMode
import io.github.zpan2327.hyperhand.theme.LocalSkBackdrop
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.NumberPicker
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPopup
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.symbol.Add
import top.yukonga.miuix.kmp.utils.MiuixPopupUtils.Companion.PopupLayout
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.RadioButtonPreference
import top.yukonga.miuix.kmp.symbol.Symbol
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 按键映射页与子页面共用的 Miuix 组件封装。
 *
 * 约定：所有行都直接使用 Miuix 官方组件（SmallTitle / GlassCard / ArrowPreference /
 * SwitchPreference / RadioButtonPreference / BasicComponent / GlassDialogButton），
 * 不再手写行布局、分隔线、图标格与内边距——字体、行高、按压反馈、触感全部交回库处理，
 * 这样和 App 主设置页的观感保持一致。
 */

// ---------------------------------------------------------------- 区块

/** 分组标题：与主设置页 HyperSectionTitle 同度量（12dp 页边距 + 14dp 内缩 = 26dp 文字起点）。 */
@Composable
fun SkSectionTitle(text: String) {
    SmallTitle(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        insideMargin = PaddingValues(start = 14.dp, top = 14.dp, end = 28.dp, bottom = 6.dp),
    )
}

/**
 * 可下拉切换的分组标题：点标题在文字正下方弹 OS4 玻璃下拉浮层（GlassDropdownPopup +
 * GlassPopupItem），无点击水波纹，度量与 [SkSectionTitle] 一致。
 */
@Composable
fun SkSectionTitleDropdown(
    text: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
) {
    val haptics = rememberSkHaptics()
    val backdrop = LocalSkBackdrop.current
    var expanded by remember { mutableStateOf(false) }
    // Popup 宿主在退出动画播完前必须保持挂载，由 onDismissFinished 卸载。
    val mounted = remember { mutableStateOf(false) }
    var anchorBounds by remember { mutableStateOf(Rect.Zero) }

    val setExpanded: (Boolean) -> Unit = { next ->
        if (expanded != next) {
            expanded = next
            if (next) mounted.value = true
        }
    }

    // 内边距加在 Box 外层，Box 自身只框住文字 + 箭头，浮层左边缘与标题文字对齐。
    Box(Modifier.padding(start = 14.dp, top = 14.dp, end = 28.dp, bottom = 6.dp)) {
        Row(
            modifier = Modifier
                .onGloballyPositioned { coords ->
                    val b = coords.boundsInWindow()
                    // 锚点放在标题下沿（零高度矩形），玻璃面板从文字正下方展开。
                    anchorBounds = Rect(b.left, b.bottom, b.right, b.bottom)
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                ) {
                    haptics.tick()
                    setExpanded(true)
                },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = text,
                style = MiuixTheme.textStyles.subtitle,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = HhIcons.ChevronForward,
                contentDescription = null,
                modifier = Modifier
                    .size(width = 10.dp, height = 16.dp)
                    .rotate(90f),
                tint = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
        }
    }

    if (mounted.value) {
        PopupLayout(
            visible = mounted,
            enableWindowDim = false,
            enableBackHandler = false,
            enterTransition = EnterTransition.None,
            exitTransition = ExitTransition.None,
            renderInRootScaffold = true,
            enableTouchBlocking = expanded,
        ) {
            Box(modifier = Modifier.fillMaxSize()) {
                GlassDropdownPopup(
                    show = expanded,
                    onDismissRequest = { setExpanded(false) },
                    anchorBounds = anchorBounds,
                    backdrop = backdrop,
                    onDismissFinished = { mounted.value = false },
                ) {
                    options.forEachIndexed { index, label ->
                        GlassPopupItem(
                            text = label,
                            selected = index == selectedIndex,
                            onClick = {
                                haptics.tick()
                                setExpanded(false)
                                onSelect(index)
                            },
                        )
                    }
                }
            }
        }
    }
}

/** 标准卡片：miuix GlassCard（20dp 圆角），行内边距交给各 Preference 自己的 16dp InsideMargin。 */
@Composable
fun SkCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    GlassCard(modifier = modifier.fillMaxWidth(), content = content)
}

/**
 * 组内「＋ 添加…」行：官方 BasicComponent（56dp 最小行高、16dp 内边距、按压反馈），
 * 主色文字 + Miuix Symbol 加号图标。
 */
@Composable
fun SkAddRow(text: String, onClick: () -> Unit) {
    val haptics = rememberSkHaptics()
    BasicComponent(
        title = text,
        titleColor = BasicComponentDefaults.titleColor(color = MiuixTheme.colorScheme.primary),
        startAction = {
            Symbol(
                symbol = MiuixIcons.Symbol.Add,
                contentDescription = null,
                modifier = Modifier.size(22.dp),
                tint = MiuixTheme.colorScheme.primary,
            )
        },
        onClick = {
            haptics.tick()
            onClick()
        },
    )
}

// ---------------------------------------------------------------- OS4 玻璃上下文菜单

/** 玻璃下拉菜单里的一项动作（删除等危险操作传 [danger] = true 显示为红色）。 */
data class SkMenuAction(
    val text: String,
    val danger: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * OS4 玻璃上下文菜单：锚在 [anchorBounds] 下方弹出（GlassDropdownPopup + GlassPopupItem），
 * 退出动画结束后自动卸载宿主。调用方需要一直组合它，只切换 [show]。
 */
@Composable
fun SkGlassMenuHost(
    show: Boolean,
    anchorBounds: Rect,
    actions: List<SkMenuAction>,
    onDismissRequest: () -> Unit,
) {
    val backdrop = LocalSkBackdrop.current
    val haptics = rememberSkHaptics()
    val mounted = remember { mutableStateOf(false) }
    LaunchedEffect(show) { if (show) mounted.value = true }
    if (!mounted.value) return
    PopupLayout(
        visible = mounted,
        enableWindowDim = false,
        enableBackHandler = false,
        enterTransition = EnterTransition.None,
        exitTransition = ExitTransition.None,
        renderInRootScaffold = true,
        enableTouchBlocking = show,
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            GlassDropdownPopup(
                show = show,
                onDismissRequest = onDismissRequest,
                anchorBounds = anchorBounds,
                backdrop = backdrop,
                onDismissFinished = { mounted.value = false },
            ) {
                actions.forEach { action ->
                    GlassPopupItem(
                        text = action.text,
                        onClick = {
                            haptics.tick()
                            onDismissRequest()
                            action.onClick()
                        },
                        contentColor = if (action.danger) {
                            MiuixTheme.colorScheme.error
                        } else {
                            MiuixTheme.colorScheme.onSurfaceContainer
                        },
                    )
                }
            }
        }
    }
}

/** 可长按的箭头行：点按触发 [onClick]，长按在行下方弹出 [menuActions] 玻璃菜单。 */
@Composable
fun SkLongPressArrowRow(
    title: String,
    summary: String?,
    onClick: () -> Unit,
    menuActions: List<SkMenuAction>,
) {
    val haptics = rememberSkHaptics()
    var menuOpen by remember { mutableStateOf(false) }
    var bounds by remember { mutableStateOf(Rect.Zero) }
    val anchor = remember(bounds) { Rect(bounds.left, bounds.bottom, bounds.left, bounds.bottom) }
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .onGloballyPositioned { bounds = it.boundsInWindow() }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = LocalIndication.current,
                onClick = {
                    haptics.tick()
                    onClick()
                },
                onLongClick = {
                    haptics.popup()
                    menuOpen = true
                },
            ),
    ) {
        ArrowPreference(title = title, summary = summary, onClick = null)
        SkGlassMenuHost(
            show = menuOpen,
            anchorBounds = anchor,
            actions = menuActions,
            onDismissRequest = { menuOpen = false },
        )
    }
}

/** 卡片里的一行普通跳转项（标题 + 摘要 + 右箭头），可带右侧当前值。 */
@Composable
fun SkArrowRow(
    title: String,
    summary: String? = null,
    endText: String? = null,
    onClick: () -> Unit,
) {
    val haptics = rememberSkHaptics()
    ArrowPreference(
        title = title,
        summary = summary,
        endActions = if (endText != null) {
            {
                Text(
                    text = endText,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        } else {
            {}
        },
        onClick = {
            haptics.tick()
            onClick()
        },
    )
}

// ---------------------------------------------------------------- 对话框底座

/** 对话框内的分组小标题。 */
@Composable
private fun SkDialogGroupLabel(text: String) {
    SmallTitle(
        text = text,
        modifier = Modifier.fillMaxWidth(),
        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        insideMargin = PaddingValues(start = 2.dp, top = 2.dp, end = 2.dp, bottom = 6.dp),
    )
}

/** 对话框底部按钮行：官方 GlassDialogButton，等宽、间距 12dp；危险操作文字用 error 色。 */
@Composable
private fun SkDialogButtons(
    leftText: String? = null,
    onLeft: (() -> Unit)? = null,
    leftDanger: Boolean = false,
    rightText: String,
    onRight: () -> Unit,
    rightPrimary: Boolean = true,
) {
    val haptics = rememberSkHaptics()
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (leftText != null) {
            GlassDialogButton(
                onClick = {
                    haptics.tick()
                    onLeft?.invoke()
                },
                modifier = Modifier.weight(1f),
            ) {
                Text(
                    text = leftText,
                    style = MiuixTheme.textStyles.button,
                    color = if (leftDanger) MiuixTheme.colorScheme.error else Color.Unspecified,
                )
            }
        }
        GlassDialogButton(
            onClick = {
                haptics.clickPrimary()
                onRight()
            },
            modifier = Modifier.weight(1f),
            role = if (rightPrimary) GlassDialogButtonRole.Primary else GlassDialogButtonRole.Normal,
        ) {
            Text(text = rightText, style = MiuixTheme.textStyles.button)
        }
    }
}

// ---------------------------------------------------------------- 选择类对话框

/**
 * 单选列表对话框（执行动作选择等）：Miuix RadioButtonPreference 行 + GlassDialogButton。
 * 选中即回调 [onSelect]（由调用方写回草稿），点「完成」关闭；给了 [onDelete] 才出现删除。
 */
@Composable
fun SkOptionDialog(
    show: Boolean,
    title: String,
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
    summary: String? = null,
    deleteLabel: String = stringResource(R.string.sk_051),
    onDelete: (() -> Unit)? = null,
) {
    val haptics = rememberSkHaptics()
    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = title,
        summary = summary,
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    options.forEachIndexed { index, label ->
                        RadioButtonPreference(
                            title = label,
                            selected = index == selectedIndex,
                            onClick = {
                                haptics.tick()
                                onSelect(index)
                            },
                        )
                    }
                }
            }
            SkDialogButtons(
                leftText = onDelete?.let { deleteLabel },
                onLeft = onDelete,
                leftDanger = true,
                rightText = stringResource(R.string.sk_052),
                onRight = onDismiss,
                rightPrimary = false,
            )
        }
    }
}

/**
 * 触发按键编辑对话框：物理按键 + 按压方式两组单选项。
 * 修改即时写回草稿；底部可「删除」或「完成」。
 */
@Composable
fun SkTriggerDialog(
    show: Boolean,
    mapping: KeyMapping,
    onKeyChange: (KeyType) -> Unit,
    onPressChange: (PressType) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSkHaptics()
    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = stringResource(R.string.sk_053),
        summary = stringResource(R.string.sk_054, mapping.key.label, mapping.press.label),
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                SkDialogGroupLabel(stringResource(R.string.sk_055))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    KeyType.values().forEach { key ->
                        RadioButtonPreference(
                            title = key.label,
                            selected = key == mapping.key,
                            onClick = {
                                haptics.tick()
                                onKeyChange(key)
                            },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                SkDialogGroupLabel(stringResource(R.string.sk_056))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    PressType.values().forEach { press ->
                        RadioButtonPreference(
                            title = press.label,
                            selected = press == mapping.press,
                            onClick = {
                                haptics.tick()
                                onPressChange(press)
                            },
                        )
                    }
                }
            }
            SkDialogButtons(
                leftText = stringResource(R.string.sk_051),
                onLeft = onDelete,
                leftDanger = true,
                rightText = stringResource(R.string.sk_052),
                onRight = onDismiss,
                rightPrimary = false,
            )
        }
    }
}

/** 状态条件对话框：条件没有独立参数页，只提供「更换应用 / 删除」。 */
@Composable
fun SkConditionDialog(
    show: Boolean,
    condition: Condition,
    onPickApps: (() -> Unit)?,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = condition.type.label,
        summary = condition.detail(androidx.compose.ui.platform.LocalContext.current)
            ?: stringResource(R.string.sk_057),
        onDismissRequest = onDismiss,
    ) {
        SkDialogButtons(
            leftText = stringResource(R.string.sk_051),
            onLeft = onDelete,
            leftDanger = true,
            rightText = if (onPickApps != null) stringResource(R.string.sk_058) else stringResource(R.string.sk_052),
            onRight = { onPickApps?.invoke() ?: onDismiss() },
            rightPrimary = onPickApps != null,
        )
    }
}

/**
 * 「添加触发按键」对话框：只选物理按键 + 按压方式，确认后追加一条映射（动作先留空，
 * 可在「就执行」里再设置 / 新增执行动作）。
 */
@Composable
fun SkNewTriggerDialog(
    show: Boolean,
    onConfirm: (KeyType, PressType) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSkHaptics()
    // 每次打开都从默认值开始，避免误加。
    var key by remember(show) { mutableStateOf(KeyType.VOLUME_UP) }
    var press by remember(show) { mutableStateOf(PressType.SHORT) }

    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = stringResource(R.string.sk_059),
        summary = stringResource(R.string.sk_088, key.label, press.label),
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
            ) {
                SkDialogGroupLabel(stringResource(R.string.sk_055))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    KeyType.values().forEach { item ->
                        RadioButtonPreference(
                            title = item.label,
                            selected = item == key,
                            onClick = { haptics.tick(); key = item },
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                SkDialogGroupLabel(stringResource(R.string.sk_056))
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    PressType.values().forEach { item ->
                        RadioButtonPreference(
                            title = item.label,
                            selected = item == press,
                            onClick = { haptics.tick(); press = item },
                        )
                    }
                }
            }
            SkDialogButtons(
                leftText = stringResource(R.string.sk_061),
                onLeft = onDismiss,
                rightText = stringResource(R.string.sk_062),
                onRight = { onConfirm(key, press) },
                rightPrimary = true,
            )
        }
    }
}

/** 「添加执行动作」对话框：只选执行动作，确认后写到待设置的触发或新增一条映射。 */
@Composable
fun SkNewActionDialog(
    show: Boolean,
    summary: String,
    onConfirm: (ActionType) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSkHaptics()
    var action by remember(show) { mutableStateOf(ActionType.NEXT) }

    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = stringResource(R.string.sk_063),
        summary = summary,
        onDismissRequest = onDismiss,
    ) {
        Column(Modifier.fillMaxWidth()) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    Modifier
                        .heightIn(max = 420.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    ActionType.selectable.forEach { item ->
                        RadioButtonPreference(
                            title = item.label,
                            selected = item == action,
                            onClick = { haptics.tick(); action = item },
                        )
                    }
                }
            }
            SkDialogButtons(
                leftText = stringResource(R.string.sk_061),
                onLeft = onDismiss,
                rightText = stringResource(R.string.sk_062),
                onRight = { onConfirm(action) },
                rightPrimary = true,
            )
        }
    }
}

/** 「有未保存修改」的退出确认。 */
@Composable
fun SkDiscardChangesDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = stringResource(R.string.sk_065),
        summary = stringResource(R.string.sk_066),
        onDismissRequest = onDismiss,
    ) {
        SkDialogButtons(
            leftText = stringResource(R.string.sk_061),
            onLeft = onDismiss,
            rightText = stringResource(R.string.sk_067),
            onRight = onConfirm,
            rightPrimary = false,
        )
    }
}

// ---------------------------------------------------------------- 生效时间段对话框

private enum class TimeField { START, END }

/**
 * 「生效时间段」对话框：全天 / 仅白天 / 仅夜晚 / 自定义时间段（单选）；
 * 选「自定义时间段」时展开开始 / 结束时间两行，点开是用 Miuix NumberPicker 组成的时间选择器。
 * 所有修改都在本地状态里，点「完成」才写回草稿，取消/返回不污染。
 */
@Composable
fun SkTimeModeDialog(
    show: Boolean,
    mode: TimeMode,
    startMinute: Int,
    endMinute: Int,
    onApply: (TimeMode, Int, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = rememberSkHaptics()
    var curMode by remember(show) { mutableStateOf(mode) }
    var curStart by remember(show) { mutableIntStateOf(startMinute) }
    var curEnd by remember(show) { mutableIntStateOf(endMinute) }
    var picking by remember(show) { mutableStateOf<TimeField?>(null) }
    var pickHour by remember(show) { mutableIntStateOf(0) }
    var pickMinute by remember(show) { mutableIntStateOf(0) }

    val title = when (picking) {
        null -> stringResource(R.string.sk_time_dialog_title)
        TimeField.START -> stringResource(R.string.sk_time_picker_start)
        TimeField.END -> stringResource(R.string.sk_time_picker_end)
    }
    val summary = if (picking == null) stringResource(R.string.sk_time_dialog_summary) else null

    GlassDialog(
        show = show,
        backdrop = LocalSkBackdrop.current,
        title = title,
        summary = summary,
        onDismissRequest = {
            if (picking != null) picking = null else onDismiss()
        },
    ) {
        Column(Modifier.fillMaxWidth()) {
            if (picking == null) {
                GlassCard(modifier = Modifier.fillMaxWidth()) {
                    TimeMode.values().forEach { item ->
                        val detail = when (item) {
                            TimeMode.ALL -> null
                            TimeMode.DAY -> stringResource(R.string.sk_time_day_summary)
                            TimeMode.NIGHT -> stringResource(R.string.sk_time_night_summary)
                            TimeMode.CUSTOM -> null
                        }
                        RadioButtonPreference(
                            title = item.label,
                            summary = detail,
                            selected = item == curMode,
                            onClick = {
                                haptics.tick()
                                curMode = item
                            },
                        )
                    }
                }
                if (curMode == TimeMode.CUSTOM) {
                    Spacer(Modifier.height(12.dp))
                    GlassCard(modifier = Modifier.fillMaxWidth()) {
                        ArrowPreference(
                            title = stringResource(R.string.sk_time_start),
                            endActions = {
                                Text(
                                    text = formatMinute(curStart),
                                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                            onClick = {
                                haptics.tick()
                                pickHour = curStart / 60
                                pickMinute = curStart % 60
                                picking = TimeField.START
                            },
                        )
                        ArrowPreference(
                            title = stringResource(R.string.sk_time_end),
                            endActions = {
                                Text(
                                    text = formatMinute(curEnd),
                                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                                )
                            },
                            onClick = {
                                haptics.tick()
                                pickHour = curEnd / 60
                                pickMinute = curEnd % 60
                                picking = TimeField.END
                            },
                        )
                    }
                }
                SkDialogButtons(
                    leftText = stringResource(R.string.sk_061),
                    onLeft = onDismiss,
                    rightText = stringResource(R.string.sk_052),
                    onRight = { onApply(curMode, curStart, curEnd) },
                    rightPrimary = true,
                )
            } else {
                // 时间选择器：时 / 分两列 Miuix NumberPicker。
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center,
                ) {
                    NumberPicker(
                        value = pickHour,
                        onValueChange = { pickHour = it },
                        range = 0..23,
                        label = { "%02d".format(it) },
                        modifier = Modifier.weight(1f),
                        wrapAround = true,
                    )
                    Text(
                        text = ":",
                        style = MiuixTheme.textStyles.title1,
                        color = MiuixTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 4.dp),
                    )
                    NumberPicker(
                        value = pickMinute,
                        onValueChange = { pickMinute = it },
                        range = 0..59,
                        label = { "%02d".format(it) },
                        modifier = Modifier.weight(1f),
                        wrapAround = true,
                    )
                }
                SkDialogButtons(
                    leftText = stringResource(R.string.sk_061),
                    onLeft = { picking = null },
                    rightText = stringResource(R.string.sk_052),
                    onRight = {
                        val total = pickHour * 60 + pickMinute
                        if (picking == TimeField.START) curStart = total else curEnd = total
                        picking = null
                    },
                    rightPrimary = true,
                )
            }
        }
    }
}
