package io.github.zpan2327.hyperhand.smartkey.ui

import io.github.zpan2327.hyperhand.glass.HhIcons
import io.github.zpan2327.hyperhand.glass.R
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import io.github.zpan2327.hyperhand.smartkey.data.ActionType
import io.github.zpan2327.hyperhand.smartkey.data.AppCatalog
import io.github.zpan2327.hyperhand.smartkey.data.Condition
import io.github.zpan2327.hyperhand.smartkey.data.ConditionType
import io.github.zpan2327.hyperhand.smartkey.data.KeyMapping
import io.github.zpan2327.hyperhand.smartkey.data.KeyType
import io.github.zpan2327.hyperhand.smartkey.data.Logic
import io.github.zpan2327.hyperhand.smartkey.data.PressType
import io.github.zpan2327.hyperhand.smartkey.data.Rule
import io.github.zpan2327.hyperhand.smartkey.data.PriorityLevel
import io.github.zpan2327.hyperhand.smartkey.data.TimeMode
import io.github.zpan2327.hyperhand.theme.LocalSkBackdrop
import io.github.zpan2327.hyperhand.theme.hyperSkBackground
import io.github.zpan2327.hyperhand.theme.hyperSkBackgroundColor
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

// ---- 展示用标签 ----
// 这些属性被 Compose 页面和（少量）带 Context 的普通函数共用，所以统一改成
// `xxx(context)` 取值：非 composable 的地方没法用 stringResource。

fun ConditionType.label(c: Context): String = c.getString(
    when (this) {
        ConditionType.APP_PLAYING -> R.string.sk_cond_app_playing
        ConditionType.APP_RUNNING -> R.string.sk_cond_app_running
        ConditionType.APP_NOT_RUNNING -> R.string.sk_cond_app_not_running
        ConditionType.ANY_APP_PLAYING -> R.string.sk_cond_any_app_playing
        ConditionType.APP_FOREGROUND -> R.string.sk_cond_app_foreground
        ConditionType.APP_NOT_FOREGROUND -> R.string.sk_cond_app_not_foreground
        ConditionType.APP_PAUSED -> R.string.sk_cond_app_paused
        ConditionType.APP_NO_SESSION -> R.string.sk_cond_app_no_session
        ConditionType.SCREEN_ON -> R.string.sk_cond_screen_on
        ConditionType.SCREEN_OFF -> R.string.sk_cond_screen_off
        ConditionType.UNLOCKED -> R.string.sk_cond_unlocked
        ConditionType.LOCKED -> R.string.sk_cond_locked
        ConditionType.CHARGING -> R.string.sk_cond_charging
        ConditionType.NOT_CHARGING -> R.string.sk_cond_not_charging
        ConditionType.AUDIO_PLAYING -> R.string.sk_cond_audio_playing
        ConditionType.AUDIO_PAUSED -> R.string.sk_cond_audio_paused
        ConditionType.AUDIO_STOPPED -> R.string.sk_cond_audio_stopped
        ConditionType.NO_MEDIA_SESSION -> R.string.sk_cond_no_session
        ConditionType.MULTIPLE_SESSIONS -> R.string.sk_cond_multi_session
    }
)

fun KeyType.label(c: Context): String = c.getString(
    when (this) {
        KeyType.VOLUME_UP -> R.string.sk_key_up
        KeyType.VOLUME_DOWN -> R.string.sk_key_down
    }
)

fun PressType.label(c: Context): String = c.getString(
    when (this) {
        PressType.SHORT -> R.string.sk_press_short
        PressType.LONG -> R.string.sk_press_long
        PressType.DOUBLE -> R.string.sk_press_double
        PressType.REPEAT -> R.string.sk_press_repeat
    }
)

fun ActionType.label(c: Context): String = c.getString(
    when (this) {
        ActionType.PASS_THROUGH -> R.string.sk_action_pass
        ActionType.NEXT -> R.string.sk_action_next
        ActionType.PREVIOUS -> R.string.sk_action_previous
        ActionType.PLAY -> R.string.sk_action_play
        ActionType.PAUSE -> R.string.sk_action_pause
        ActionType.PLAY_PAUSE -> R.string.sk_action_play_pause
        ActionType.VOLUME_UP -> R.string.sk_action_volume_up
        ActionType.VOLUME_DOWN -> R.string.sk_action_volume_down
    }
)

fun PriorityLevel.label(c: Context): String = c.getString(
    when (this) {
        PriorityLevel.HIGH -> R.string.sk_prio_high
        PriorityLevel.MEDIUM -> R.string.sk_prio_mid
        PriorityLevel.LOW -> R.string.sk_prio_low
    }
)

fun TimeMode.label(c: Context): String = c.getString(
    when (this) {
        TimeMode.ALL -> R.string.sk_time_all
        TimeMode.DAY -> R.string.sk_time_day
        TimeMode.NIGHT -> R.string.sk_time_night
        TimeMode.CUSTOM -> R.string.sk_time_custom
    }
)

/** 分钟数 → HH:mm。 */
fun formatMinute(minute: Int): String {
    val m = ((minute % 1440) + 1440) % 1440
    return "%02d:%02d".format(m / 60, m % 60)
}

/** 时间段在列表里的完整描述（自定义区间跨零点时标出「次日」）。 */
fun TimeMode.detail(c: Context, startMinute: Int, endMinute: Int): String = when (this) {
    TimeMode.ALL -> c.getString(R.string.sk_time_all)
    TimeMode.DAY -> c.getString(R.string.sk_time_day_detail)
    TimeMode.NIGHT -> c.getString(R.string.sk_time_night_detail)
    TimeMode.CUSTOM -> if (startMinute <= endMinute) {
        c.getString(R.string.sk_time_custom_range, formatMinute(startMinute), formatMinute(endMinute))
    } else {
        c.getString(R.string.sk_time_custom_range_next, formatMinute(startMinute), formatMinute(endMinute))
    }
}

fun Logic.label(c: Context): String = c.getString(
    when (this) {
        Logic.AND -> R.string.sk_logic_and
        Logic.OR -> R.string.sk_logic_or
    }
)

// Compose 里直接用属性写法（`mapping.key.label`），省得每个调用点都取一次 Context。
// 与上面的 `label(c)` 是同一个映射，只是把 Context 换成 LocalContext。

val ConditionType.label: String
    @Composable get() = label(LocalContext.current)

val KeyType.label: String
    @Composable get() = label(LocalContext.current)

val PressType.label: String
    @Composable get() = label(LocalContext.current)

val ActionType.label: String
    @Composable get() = label(LocalContext.current)

val PriorityLevel.label: String
    @Composable get() = label(LocalContext.current)

val TimeMode.label: String
    @Composable get() = label(LocalContext.current)

val Logic.label: String
    @Composable get() = label(LocalContext.current)

/** 「且满足全部/任一状态」用短标签，完整说明见 [Logic.label]。 */
val Logic.shortLabel: String
    @Composable get() = shortLabel(LocalContext.current)

/** 需要选择具体应用的条件类型。 */
val appConditionTypes: Set<ConditionType> = setOf(
    ConditionType.APP_PLAYING,
    ConditionType.APP_RUNNING,
    ConditionType.APP_NOT_RUNNING,
    ConditionType.APP_FOREGROUND,
    ConditionType.APP_NOT_FOREGROUND,
    ConditionType.APP_PAUSED,
    ConditionType.APP_NO_SESSION,
)

/**
 * 已选应用的显示名。
 *
 * 规则里存的是包名（`com.netease.cloudmusic`），但界面上给用户看包名没有意义——
 * 这里统一换成应用名称，走 [AppCatalog] 的包名→名称索引（清单已加载时几乎零成本）。
 * 超过两个应用时收敛成「A、B 等 N 个应用」，避免副标题撑成好几行。
 */
fun Condition.appNames(context: Context): String {
    if (packages.isEmpty()) return ""
    val names = packages.map { AppCatalog.labelOf(context, it) }
    return if (names.size <= 2) {
        context.getString(R.string.sk_app_join, names.joinToString(context.getString(R.string.sk_list_sep)))
    } else {
        context.getString(
            R.string.sk_app_join_more,
            names.take(2).joinToString(context.getString(R.string.sk_list_sep)),
            names.size,
        )
    }
}

fun Condition.summary(context: Context): String =
    type.label(context) + if (packages.isEmpty()) "" else
        context.getString(R.string.sk_cond_with_apps, appNames(context))

/** 条件行副标题：应用类条件显示已选**应用名称**，其它类型没有副标题。 */
fun Condition.detail(context: Context): String? = when {
    packages.isNotEmpty() -> appNames(context)
    type in appConditionTypes -> context.getString(R.string.sk_no_app_selected)
    else -> null
}

/** 按压方式的说明（触发行的副标题），把该按压方式的可调参数一并写出来。 */
fun KeyMapping.pressDetail(c: Context): String = when (press) {
    PressType.SHORT -> c.getString(R.string.sk_press_short_detail)
    PressType.LONG -> c.getString(R.string.sk_press_long_detail, longPressMs)
    PressType.DOUBLE -> c.getString(R.string.sk_press_double_detail, doubleTapMs)
    PressType.REPEAT -> c.getString(R.string.sk_press_repeat_detail, repeatCount)
}

/** Compose 版本：不传 Context，其它逻辑与 [pressDetail] 相同。 */
@Composable
fun KeyMapping.pressDetail(): String = pressDetail(LocalContext.current)

/** 「且满足全部/任一状态」用短标签，完整说明见 [Logic.label]。 */
fun Logic.shortLabel(c: Context): String = c.getString(
    if (this == Logic.AND) R.string.sk_logic_short_and else R.string.sk_logic_short_or
)

/** 规则摘要（首页列表用）：条件带上应用名称。 */
fun Rule.conditionsDesc(context: Context): String =
    if (conditions.isEmpty()) context.getString(R.string.sk_no_condition)
    else conditions.joinToString(context.getString(R.string.sk_cond_sep)) { it.summary(context) }

/** 首页列表用的精简条件描述：只列条件类型（不带应用名，避免摘要撑成三四行）。 */
fun Rule.conditionsBrief(context: Context): String {
    val active = conditions.filter { it.enabled }
    if (active.isEmpty()) return context.getString(R.string.sk_no_condition)
    return active.joinToString(context.getString(R.string.sk_list_sep)) { it.type.label(context) }
}

fun Rule.mappingsDesc(c: Context): String =
    if (mappings.isEmpty()) c.getString(R.string.sk_no_mapping)
    else mappings.joinToString(c.getString(R.string.sk_mapping_sep)) {
        c.getString(R.string.sk_mapping_item, it.key.label(c), it.press.label(c), it.action.label(c))
    }

/** 正在编辑页展示的「当前生效时间段」。 */
fun Rule.timeDetail(c: Context): String = timeMode.detail(c, timeStartMinute, timeEndMinute)

/** 紧凑的生效时间段标签（首页摘要、设置行右侧）。 */
fun Rule.timeShort(c: Context): String = when (timeMode) {
    TimeMode.ALL -> timeMode.label(c)
    TimeMode.DAY -> timeMode.label(c)
    TimeMode.NIGHT -> timeMode.label(c)
    TimeMode.CUSTOM -> timeMode.detail(c, timeStartMinute, timeEndMinute)
}

/**
 * 智能按键映射页面统一骨架（OS4 Glass 版本）。
 *
 * - 顶栏使用 miuix-glass 的 [GlassTopAppBar]（渐进模糊 + 玻璃按钮），返回按钮为 [GlassIconButton]；
 * - 内容背板由 [SmartKeyScaffoldContent] 通过 `LocalSkBackdrop` 提供给顶栏与 GlassDialog 采样；
 * - 颜色模式 / 纯色或流光溢彩背景由主题层（`HyperGlassTheme`）统一决定。
 */
@Composable
fun SmartKeyScaffold(
    title: String,
    largeTitle: String? = null,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    content: @Composable (PaddingValues, ScrollBehavior) -> Unit,
) {
    val topAppBarState = rememberTopAppBarState()
    val scrollBehavior = MiuixScrollBehavior(topAppBarState)
    val haptics = rememberSkHaptics()
    val backdrop = rememberLayerBackdrop(backgroundColor = hyperSkBackgroundColor())

    val navigation: @Composable () -> Unit = {
        if (onBack != null) {
            GlassIconButton(
                onClick = { haptics.click(); onBack() },
                modifier = Modifier.padding(start = 4.dp),
            ) {
                Icon(
                    imageVector = HhIcons.Back,
                    contentDescription = stringResource(R.string.sk_back),
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }

    CompositionLocalProvider(LocalSkBackdrop provides backdrop) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = Color.Transparent,
            topBar = {
                GlassTopAppBar(
                    title = title,
                    modifier = Modifier.zIndex(1f),
                    largeTitle = largeTitle ?: title,
                    expandable = largeTitle != null,
                    subtitle = subtitle ?: "",
                    progressiveBlur = true,
                    backdrop = backdrop,
                    scrollBehavior = scrollBehavior,
                    navigationIcon = navigation,
                    actions = actions,
                )
            },
            bottomBar = bottomBar,
        ) { padding ->
            content(padding, scrollBehavior)
        }
    }
}

/**
 * 卡片之间的标准间距，取自 HyperHand UI 规范 §2.4「卡片：圆角 16dp，间距 12dp」。
 *
 * 关键：Miuix 的 [SmallTitle] 自带 `PaddingValues(28.dp, 8.dp)`，它已经提供了
 * 分组标题与卡片之间的呼吸感，因此标题与紧跟的卡片之间**不得**再插入间距，
 * 否则上下 padding 会与卡片间距叠加，出现「间距翻倍」的松垮排版。
 * 只有在两张卡片之间、或「卡片 → 下一组标题」之间才使用本间距。
 */
@Composable
internal fun CardGap() {
    Spacer(Modifier.height(12.dp))
}
