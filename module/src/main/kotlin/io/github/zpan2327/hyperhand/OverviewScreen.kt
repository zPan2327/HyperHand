package io.github.zpan2327.hyperhand

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/**
 * 「概览」页 —— **1:1 复刻 SonyPods 的 `HomePage.kt`**
 * （Mercury000/SonyPods，`app/src/main/java/dev/sonypods/ui/pages/HomePage.kt`）。
 *
 * 结构与它逐行对应：
 *
 * ```
 * LazyColumn(contentPadding = 12dp, verticalArrangement = spacedBy(12dp))
 *   ├─ item  StatusGrid   —— 窄屏：左 1:1 状态卡 + 右列 2 张统计卡（各 weight 1）
 *   │              宽屏（≥600dp）：三张卡横排，高 112dp
 *   └─ item  InfoCard(systemInfo)   —— 无分组标题，卡片间距统一 spacedBy(12dp)
 *
 * 大标题“概览”由 TopAppBar(largeTitle) 钉在条体内（SonyPods 同款）：上滑不随
 * 内容位移，折叠成条体居中标题。
 * ```
 *
 * 组件全部是 miuix 原生：`Card` / `CardDefaults.defaultColors` / `PressFeedbackType.Tilt`
 * / `Text` / `MiuixTheme.textStyles`。页面里没有手绘控件。
 */
@Composable
fun OverviewPage(
    state: OverviewUiState,
    statusInsetPx: Int,
    bottomInsetPx: Int,
    onOpenSettings: (SettingsSection) -> Unit,
    onRestartScopes: ((Set<String>) -> Unit)? = null,
) {
    val scroll = rememberLazyListState()
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())
    // 顶栏的模糊背板：先铺底色再录内容（同 SonyPods BarBlurHost），静止时玻璃与背景同色无痕。
    val barBg = hyperColors.bg
    val barBackdrop = rememberLayerBackdrop(backgroundColor = barBg)

    HyperScaffold(
        title = stringResource(R.string.main_001),
        backdrop = barBackdrop,
        scrollBehavior = behavior,
        customActions = if (onRestartScopes != null) {
            {
                // KernelSU 同款：顶栏 actions 里的圆角玻璃按钮 + miuix 玻璃菜单。
                // 按钮放进 GlassTopAppBar 的 actions 才能继承顶栏 GlassHeaderContext，
                // 静止时也有完整圆形玻璃底；菜单项用标准 GlassPopupItem，排版与尺寸由 miuix 默认值决定。
                HyperGlassMenuButton(
                    icon = Icons.RESTART,
                    contentDescription = stringResource(R.string.restart_all),
                    modifier = Modifier.padding(end = 4.dp),
                ) { dismiss ->
                    HyperGlassMenuItem(
                        text = stringResource(R.string.restart_scope_home),
                        onClick = {
                            dismiss()
                            onRestartScopes(setOf("com.miui.home"))
                        },
                    )
                    HyperGlassMenuItem(
                        text = stringResource(R.string.main_006),
                        onClick = {
                            dismiss()
                            onRestartScopes(setOf("com.android.systemui"))
                        },
                    )
                    HyperGlassMenuItem(
                        text = stringResource(R.string.main_005),
                        onClick = {
                            dismiss()
                            onRestartScopes(setOf("system"))
                        },
                    )
                    HyperGlassMenuItem(
                        text = stringResource(R.string.restart_all),
                        onClick = {
                            dismiss()
                            onRestartScopes(setOf("system", "com.android.systemui", "com.miui.home"))
                        },
                    )
                }
            }
        } else {
            null
        },
    ) { inner ->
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
                start = 12.dp,
                // SonyPods: contentPadding.calculateTopPadding() + 12.dp
                top = inner.calculateTopPadding() + 12.dp,
                end = 12.dp,
                bottom = inner.calculateBottomPadding() + 28.dp + 96.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 大标题由 TopAppBar(largeTitle) 钉在条体内（上滑不随内容位移，SonyPods 同款），
            // 内容 = StatusGrid + InfoCard（SonyPods HomePage 1:1）。
            item { StatusGrid(state = state, onOpenSettings = onOpenSettings) }

            item { InfoCard(state = state) }
        }
    }
}

/**
 * 状态网格 —— 与 SonyPods 的 `StatusGrid` 一致：
 * `maxWidth >= 600.dp` 时三卡横排（高 112dp），否则左 1:1 状态卡 + 右列两张。
 */
@Composable
private fun StatusGrid(
    state: OverviewUiState,
    onOpenSettings: (SettingsSection) -> Unit,
) {
    val haptics = rememberHyperHaptics()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth >= 600.dp) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusCard(status = state.status, modifier = Modifier.weight(1f).height(112.dp))
                StatCard(
                    title = stringResource(R.string.ov_001),
                    value = stringResource(if (state.enabled) R.string.ov_003 else R.string.ov_004),
                    enabled = state.status == OverviewViewModel.STATUS_ACTIVE,
                    modifier = Modifier.weight(1f).height(112.dp),
                    onClick = {
                        haptics.tick()
                        onOpenSettings(SettingsSection.HAND)
                    },
                )
                StatCard(
                    title = stringResource(R.string.ov_002),
                    value = stringResource(if (state.slideEnabled) R.string.ov_003 else R.string.ov_004),
                    modifier = Modifier.weight(1f).height(112.dp),
                    onClick = {
                        haptics.tick()
                        onOpenSettings(SettingsSection.SLIDE)
                    },
                )
            }
        } else {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusCard(status = state.status, modifier = Modifier.weight(1f).aspectRatio(1f))
                Column(
                    modifier = Modifier.weight(1f).aspectRatio(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    StatCard(
                        title = stringResource(R.string.ov_001),
                        value = stringResource(if (state.enabled) R.string.ov_003 else R.string.ov_004),
                        enabled = state.status == OverviewViewModel.STATUS_ACTIVE,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            onOpenSettings(SettingsSection.HAND)
                        },
                    )
                    StatCard(
                        title = stringResource(R.string.ov_002),
                        value = stringResource(if (state.slideEnabled) R.string.ov_003 else R.string.ov_004),
                        enabled = state.status == OverviewViewModel.STATUS_ACTIVE,
                        modifier = Modifier.weight(1f),
                        onClick = {
                            haptics.tick()
                            onOpenSettings(SettingsSection.SLIDE)
                        },
                    )
                }
            }
        }
    }
}

/** 三种状态配色 —— 逐值取自 SonyPods 的 `StatusCard`（active / timeout / inactive）。 */
private class StatusLook(
    val bg: Color,
    val accent: Color,
    val title: Int,
    val summaryText: Int,
    val summaryColor: Color,
)

private fun statusLook(status: Int): StatusLook = when (status) {
    2 -> StatusLook(
        bg = Color(0xFFDFFAE4),
        accent = Color(0xFF36D167),
        title = R.string.ov_016,
        summaryText = R.string.ov_017,
        summaryColor = Color(0xFF2F3A32).copy(alpha = 0.78f),
    )
    OverviewViewModel.STATUS_UNSUPPORTED -> StatusLook(
        bg = Color(0xFFFFE5E3),
        accent = Color(0xFFFF5A52),
        title = R.string.ov_unsupported,
        summaryText = R.string.ov_unsupported_summary,
        summaryColor = Color(0xFFFF5A52),
    )
    1 -> StatusLook(
        bg = Color(0xFFFFF0D7),
        accent = Color(0xFFFF9F0A),
        title = R.string.ov_018,
        summaryText = R.string.ov_020,
        summaryColor = Color(0xFFFF9F0A),
    )
    else -> StatusLook(
        bg = Color(0xFFFFE5E3),
        accent = Color(0xFFFF5A52),
        title = R.string.ov_018,
        summaryText = R.string.ov_019,
        summaryColor = Color(0xFFFF5A52),
    )
}

/**
 * 状态卡 —— SonyPods `StatusCard` 的逐行移植：
 *
 * ```kotlin
 * Card(colors = CardDefaults.defaultColors(color = statusBackground),
 *      pressFeedbackType = PressFeedbackType.Tilt, showIndication = true) {
 *     Box(Modifier.fillMaxSize()) {
 *         Box(Modifier.fillMaxSize().offset(34.dp, 38.dp), Alignment.BottomEnd) {
 *             Icon(Modifier.size(136.dp), tint = statusColor.copy(alpha = 0.78f))
 *         }
 *         Column(Modifier.fillMaxSize().padding(16.dp)) { 20sp 标题; 14sp 摘要 }
 *     }
 * }
 * ```
 *
 * 图标 136dp、偏移 34 / 38dp 都是 SonyPods 的原值（不是之前那套 96 / 22 / 24）。
 */
@Composable
private fun StatusCard(
    status: Int,
    modifier: Modifier = Modifier,
) {
    val look = statusLook(status)
    GlassCard(
        modifier = modifier,
        cornerRadius = 20.dp,
        colors = GlassCardDefaults.colors(color = look.bg),
        pressFeedbackType = PressFeedbackType.Tilt,
        showIndication = true,
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(x = 34.dp, y = 38.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                HyperIcon(kind = Icons.HAND, size = 136.dp, tint = look.accent.copy(alpha = 0.78f))
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                Text(
                    text = stringResource(look.title),
                    fontSize = 20.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(0xFF101010),
                )
                Text(
                    text = stringResource(look.summaryText),
                    modifier = Modifier.padding(top = 2.dp),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = look.summaryColor,
                )
            }
        }
    }
}

/**
 * 统计卡 —— SonyPods `StatCard`：13sp / 24sp，内边距 14dp，整卡可点（`Card(onClick)`）。
 * 之前这里是 `Box + hyperPressable` 自造的按压缩放，现在换回 miuix 的 `Card` + Tilt。
 */
@Composable
private fun StatCard(
    title: String,
    value: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val body: @Composable ColumnScope.() -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.Center,
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            )
            Text(
                text = value,
                modifier = Modifier.padding(top = 2.dp),
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                color = MiuixTheme.colorScheme.onSurface,
            )
        }
    }
    if (enabled) {
        GlassCard(
            modifier = modifier,
            cornerRadius = 20.dp,
            pressFeedbackType = PressFeedbackType.Tilt,
            showIndication = true,
            onClick = onClick,
            content = body,
        )
    } else {
        // 模块未激活：卡片置灰且不可点击（用无点击态的 GlassCard，保留尺寸与布局不变）
        GlassCard(
            modifier = modifier.alpha(0.45f),
            cornerRadius = 20.dp,
            content = body,
        )
    }
}

/** 系统信息卡 —— SonyPods `InfoCard` + `InfoText` 的逐行移植。 */
@Composable
private fun InfoCard(state: OverviewUiState) {
    GlassCard(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            InfoText(stringResource(R.string.ov_006), state.device.model)
            InfoText(stringResource(R.string.ov_007), state.device.os)
            InfoText(stringResource(R.string.ov_008), state.device.build)
            InfoText(stringResource(R.string.ov_009), state.device.screen)
            InfoText(stringResource(R.string.ov_010), state.device.moduleVersion)
            InfoText(stringResource(R.string.ov_011), stringResource(R.string.ov_012))
            InfoText(
                title = stringResource(R.string.ov_013),
                content = state.device.buildTime,
                bottomPadding = 0.dp,
            )
        }
    }
}

@Composable
private fun InfoText(title: String, content: String, bottomPadding: Dp = 24.dp) {
    Text(
        text = title,
        fontSize = MiuixTheme.textStyles.headline1.fontSize,
        fontWeight = FontWeight.Medium,
        color = MiuixTheme.colorScheme.onSurface,
    )
    Text(
        text = content,
        modifier = Modifier.padding(top = 2.dp, bottom = bottomPadding),
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
    )
}
