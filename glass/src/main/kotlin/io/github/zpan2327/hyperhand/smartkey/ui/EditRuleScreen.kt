package io.github.zpan2327.hyperhand.smartkey.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import io.github.zpan2327.hyperhand.glass.R
import io.github.zpan2327.hyperhand.smartkey.data.ActionType
import io.github.zpan2327.hyperhand.smartkey.data.Condition
import io.github.zpan2327.hyperhand.smartkey.data.ConditionType
import io.github.zpan2327.hyperhand.smartkey.data.KeyMapping
import io.github.zpan2327.hyperhand.smartkey.data.KeyType
import io.github.zpan2327.hyperhand.smartkey.data.Logic
import io.github.zpan2327.hyperhand.smartkey.data.PressType
import io.github.zpan2327.hyperhand.smartkey.data.PriorityLevel
import io.github.zpan2327.hyperhand.smartkey.data.Rule
import io.github.zpan2327.hyperhand.theme.LocalSkBackdrop
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.glass.GlassTextField
import top.yukonga.miuix.kmp.preference.ArrowPreference

/**
 * 规则编辑页内容：名称 → 触发 → 状态条件 → 执行动作 → 规则设置。
 *
 * UI 全部使用 Miuix 官方组件：GlassTextField（规则名称）、GlassCard + ArrowPreference /
 * SwitchPreference / GlassDropdownPreference（各分区行）、GlassDialog + RadioButtonPreference
 * （各类选择弹窗）。不再手写行布局与分隔线，度量与主设置页一致。
 */
@Composable
fun ColumnScope.EditRuleScreenContent(
    draft: MutableState<Rule>,
    onAddCondition: () -> Unit,
    onPickApps: (conditionIndex: Int) -> Unit,
    onOverlayOpenChange: (Boolean) -> Unit = {},
) {
    var state by draft
    val context = LocalContext.current
    val backdrop = LocalSkBackdrop.current
    val haptics = rememberSkHaptics()

    var triggerIndex by remember { mutableStateOf(-1) }
    var actionIndex by remember { mutableStateOf(-1) }
    var conditionIndex by remember { mutableStateOf(-1) }
    var addTriggerOpen by remember { mutableStateOf(false) }
    var addActionOpen by remember { mutableStateOf(false) }
    var timeDialogOpen by remember { mutableStateOf(false) }

    val overlayOpen = triggerIndex >= 0 || actionIndex >= 0 || conditionIndex >= 0 ||
        addTriggerOpen || addActionOpen || timeDialogOpen
    SideEffect { onOverlayOpenChange(overlayOpen) }

    // ------------------------------------------------------------ 规则名称
    GlassTextField(
        value = state.name,
        onValueChange = { state = state.copy(name = it) },
        label = stringResource(R.string.sk_084),
        useLabelAsPlaceholder = true,
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
    )

    // ------------------------------------------------------------ 当以下情况发生
    CardGap()
    SkSectionTitle(stringResource(R.string.sk_087))
    SkCard {
        state.mappings.forEachIndexed { index, mapping ->
            ArrowPreference(
                title = stringResource(R.string.sk_088, mapping.key.label, mapping.press.label),
                summary = mapping.pressDetail(),
                onClick = {
                    haptics.tick()
                    triggerIndex = index
                },
            )
        }
        SkAddRow(text = stringResource(R.string.sk_059)) { addTriggerOpen = true }
    }

    // ------------------------------------------------------------ 且满足以下全部 / 任一状态
    CardGap()
    SkSectionTitleDropdown(
        text = if (state.logic == Logic.AND) {
            stringResource(R.string.sk_cond_header_and)
        } else {
            stringResource(R.string.sk_cond_header_or)
        },
        // 下拉菜单：任一状态 / 全部状态
        options = listOf(Logic.OR.shortLabel, Logic.AND.shortLabel),
        selectedIndex = if (state.logic == Logic.OR) 0 else 1,
        onSelect = { index ->
            state = state.copy(logic = if (index == 0) Logic.OR else Logic.AND)
        },
    )
    SkCard {
        state.conditions.forEachIndexed { index, condition ->
            SkLongPressArrowRow(
                title = condition.type.label,
                summary = condition.detail(context),
                onClick = { conditionIndex = index },
                menuActions = listOf(
                    SkMenuAction(stringResource(R.string.sk_080)) {
                        state = state.copy(conditions = state.conditions + condition)
                    },
                    SkMenuAction(stringResource(R.string.sk_menu_edit)) {
                        conditionIndex = index
                    },
                    SkMenuAction(stringResource(R.string.sk_051), danger = true) {
                        state = state.copy(
                            conditions = state.conditions.filterIndexed { i, _ -> i != index }
                        )
                    },
                ),
            )
        }
        SkAddRow(text = stringResource(R.string.sk_090), onClick = onAddCondition)
    }

    // ------------------------------------------------------------ 就执行
    CardGap()
    SkSectionTitle(stringResource(R.string.sk_091))
    SkCard {
        state.mappings.forEachIndexed { index, mapping ->
            SkLongPressArrowRow(
                title = mapping.action.label,
                summary = stringResource(R.string.sk_092, mapping.key.label, mapping.press.label),
                onClick = { actionIndex = index },
                menuActions = listOf(
                    SkMenuAction(stringResource(R.string.sk_080)) {
                        state = state.copy(mappings = state.mappings + mapping)
                    },
                    SkMenuAction(stringResource(R.string.sk_menu_edit)) {
                        actionIndex = index
                    },
                    SkMenuAction(stringResource(R.string.sk_051), danger = true) {
                        state = state.copy(
                            mappings = state.mappings.filterIndexed { i, _ -> i != index }
                        )
                    },
                ),
            )
        }
        SkAddRow(text = stringResource(R.string.sk_063)) { addActionOpen = true }
    }

    // ------------------------------------------------------------ 规则设置
    CardGap()
    SkSectionTitle(stringResource(R.string.sk_093))
    SkCard {
        if (backdrop != null) {
            GlassDropdownPreference(
                title = stringResource(R.string.sk_097),
                summary = stringResource(R.string.sk_098),
                items = PriorityLevel.values().map { it.label },
                selectedIndex = state.priority.ordinal,
                onSelectedIndexChange = { index ->
                    state = state.copy(priority = PriorityLevel.values()[index])
                },
                backdrop = backdrop,
            )
        } else {
            SkArrowRow(
                title = stringResource(R.string.sk_097),
                summary = stringResource(R.string.sk_098),
                endText = state.priority.label,
                onClick = {
                    val values = PriorityLevel.values()
                    state = state.copy(priority = values[(state.priority.ordinal + 1) % values.size])
                },
            )
        }
        ArrowPreference(
            title = stringResource(R.string.sk_time_row_title),
            summary = state.timeDetail(context),
            onClick = {
                haptics.tick()
                timeDialogOpen = true
            },
        )
    }

    // ------------------------------------------------------------ 对话框
    val triggerMapping = state.mappings.getOrNull(triggerIndex)
    SkTriggerDialog(
        show = triggerMapping != null,
        mapping = triggerMapping ?: KeyMapping(KeyType.VOLUME_UP),
        onKeyChange = { key -> updateMapping(draft, triggerIndex) { it.copy(key = key) } },
        onPressChange = { press -> updateMapping(draft, triggerIndex) { it.copy(press = press) } },
        onDelete = {
            val index = triggerIndex
            triggerIndex = -1
            if (index >= 0) {
                state = state.copy(mappings = state.mappings.filterIndexed { i, _ -> i != index })
            }
        },
        onDismiss = { triggerIndex = -1 },
    )

    val actionMapping = state.mappings.getOrNull(actionIndex)
    val actionOptions = ActionType.selectable
    SkOptionDialog(
        show = actionMapping != null,
        title = stringResource(R.string.sk_099),
        summary = stringResource(R.string.sk_100),
        options = actionOptions.map { it.label },
        selectedIndex = actionOptions.indexOf(actionMapping?.action ?: ActionType.NEXT).coerceAtLeast(0),
        onSelect = { index ->
            updateMapping(draft, actionIndex) { it.copy(action = actionOptions[index]) }
        },
        onDismiss = { actionIndex = -1 },
        onDelete = {
            val index = actionIndex
            actionIndex = -1
            if (index >= 0) {
                state = state.copy(mappings = state.mappings.filterIndexed { i, _ -> i != index })
            }
        },
    )

    val condition = state.conditions.getOrNull(conditionIndex)
    val pickAppsAction: (() -> Unit)? = if (condition != null && condition.type in appConditionTypes) {
        {
            val index = conditionIndex
            conditionIndex = -1
            onPickApps(index)
        }
    } else {
        null
    }
    SkConditionDialog(
        show = condition != null,
        condition = condition ?: Condition(ConditionType.SCREEN_ON),
        onPickApps = pickAppsAction,
        onDelete = {
            val index = conditionIndex
            conditionIndex = -1
            if (index >= 0) {
                state = state.copy(conditions = state.conditions.filterIndexed { i, _ -> i != index })
            }
        },
        onDismiss = { conditionIndex = -1 },
    )

    SkNewTriggerDialog(
        show = addTriggerOpen,
        onConfirm = { key, press ->
            state = state.copy(mappings = state.mappings + KeyMapping(key = key, press = press))
            addTriggerOpen = false
        },
        onDismiss = { addTriggerOpen = false },
    )

    // 「添加执行动作」：优先给尚未设置动作（保持原功能）的触发补上动作，否则新增一条映射。
    val pendingIndex = state.mappings.indexOfFirst { it.action == ActionType.PASS_THROUGH }
    val baseMapping = state.mappings.getOrNull(pendingIndex) ?: state.mappings.lastOrNull()
    val actionDialogSummary = if (pendingIndex >= 0) {
        stringResource(
            R.string.sk_action_for_trigger,
            state.mappings[pendingIndex].key.label,
            state.mappings[pendingIndex].press.label,
        )
    } else {
        stringResource(
            R.string.sk_064,
            baseMapping?.key?.label ?: KeyType.VOLUME_UP.label,
            baseMapping?.press?.label ?: PressType.SHORT.label,
        )
    }
    SkNewActionDialog(
        show = addActionOpen,
        summary = actionDialogSummary,
        onConfirm = { action ->
            if (pendingIndex >= 0) {
                updateMapping(draft, pendingIndex) { it.copy(action = action) }
            } else {
                state = state.copy(
                    mappings = state.mappings + KeyMapping(
                        key = baseMapping?.key ?: KeyType.VOLUME_UP,
                        press = baseMapping?.press ?: PressType.SHORT,
                        action = action,
                    )
                )
            }
            addActionOpen = false
        },
        onDismiss = { addActionOpen = false },
    )

    SkTimeModeDialog(
        show = timeDialogOpen,
        mode = state.timeMode,
        startMinute = state.timeStartMinute,
        endMinute = state.timeEndMinute,
        onApply = { mode, start, end ->
            state = state.copy(timeMode = mode, timeStartMinute = start, timeEndMinute = end)
            timeDialogOpen = false
        },
        onDismiss = { timeDialogOpen = false },
    )
}

private fun updateMapping(
    draft: MutableState<Rule>,
    index: Int,
    transform: (KeyMapping) -> KeyMapping,
) {
    if (index < 0) return
    val state = draft.value
    if (state.mappings.getOrNull(index) == null) return
    draft.value = state.copy(
        mappings = state.mappings.mapIndexed { i, m -> if (i == index) transform(m) else m }
    )
}
