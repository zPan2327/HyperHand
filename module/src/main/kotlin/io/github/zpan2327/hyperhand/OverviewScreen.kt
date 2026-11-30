package io.github.zpan2327.hyperhand

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.utils.PressFeedbackType

/**
 * 「概览」页 —— 版式逐条复刻 `OverviewPage.java`：
 *
 * ```
 * 状态网格（高 = 可用宽 / 2）
 *   ├─ 状态卡 weight 1（MIUIX Card + Tilt，右下角压着 96dp 图标）
 *   └─ Column(12dp)：两张 StatCard 各 weight 1
 * 系统信息：分组标题 + 一张卡（7 条 InfoText）
 * foot：13sp 居中、section 色
 * ```
 *
 * 与旧实现的差异只有一处：状态不再由页面自己去 `MainActivity` 现算，而是
 * [OverviewViewModel] 的 `StateFlow` 推过来 —— 页面不持有任何可变字段。
 *
 * 顶栏是**页面的一部分**（叠在内容之上、随页平移），与旧版 `PageHost` 的结构一致：
 * 横滑时两页各自带着自己的顶栏一起滑过去，不会出现「一条顶栏按浮点页位画两页标题」的中间态。
 */
@Composable
fun OverviewPage(
    state: OverviewUiState,
    statusInsetPx: Int,
    bottomInsetPx: Int,
    onOpenSettings: () -> Unit,
    onRestart: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val scroll = rememberScrollState()

    // 折叠进度：滚过 76dp 就完全折叠（原 TopBar.headerBlockHeight() 用的就是这个值，
    // 不是「52 标题条 + 76 大标题块」的 128dp）。
    val headerPx = with(density) { HyperDimens.headerBlock.toPx() }
    val collapse by remember {
        derivedStateOf { (scroll.value / headerPx).coerceIn(0f, 1f) }
    }

    // MIUIX 的折叠行为：页面把手势接到顶栏的 nestedScrollConnection 上。
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())

    HyperScaffold(
        title = stringResource(R.string.main_001),
        collapse = collapse,
        actionIcon = if (onRestart != null) Icons.RESTART else -1,
        onAction = onRestart,
        scrollBehavior = behavior,
    ) { inner ->
        Box(Modifier.fillMaxSize()) {
            OverviewContent(
                state = state,
                scrollState = scroll,
                scrollBehavior = behavior,
                contentPadding = PaddingValues(
                    // 大标题现在是内容的一部分（见 HyperLargeTitle 的注释），
                    // 所以顶部预留 = 顶栏高度 + 大标题块高度。
                    top = inner.calculateTopPadding() + HyperDimens.headerBlock,
                    bottom = inner.calculateBottomPadding() + 106.dp,
                ),
                onOpenSettings = onOpenSettings,
            )
            HyperLargeTitle(
                title = stringResource(R.string.main_001),
                subtitle = "",
                collapse = collapse,
                topPadding = inner.calculateTopPadding(),
            )
        }
    }
}

@Composable
private fun OverviewContent(
    state: OverviewUiState,
    scrollState: ScrollState,
    scrollBehavior: ScrollBehavior,
    contentPadding: PaddingValues,
    onOpenSettings: () -> Unit,
) {
    val colors = hyperColors

    HyperPage(
        scrollState = scrollState,
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        contentPadding = contentPadding,
    ) {
        StatusGrid(state = state, colors = colors, onOpenSettings = onOpenSettings)

        HyperSectionTitle(stringResource(R.string.ov_005))

        HyperCard {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
            ) {
                HyperInfoText(stringResource(R.string.ov_006), state.device.model)
                HyperInfoText(stringResource(R.string.ov_007), state.device.os)
                HyperInfoText(stringResource(R.string.ov_008), state.device.build)
                HyperInfoText(stringResource(R.string.ov_009), state.device.screen)
                HyperInfoText(stringResource(R.string.ov_010), state.device.moduleVersion)
                HyperInfoText(stringResource(R.string.ov_011), stringResource(R.string.ov_012))
                HyperInfoText(
                    label = stringResource(R.string.ov_013),
                    value = state.device.installTime,
                    gapAfter = false,
                )
            }
        }

        HyperTextLabel(
            text = stringResource(R.string.ov_014),
            color = colors.section,
            size = HyperText.cap,
            lineHeight = 17.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 20.dp, bottom = 8.dp),
        )
    }
}

/**
 * 状态网格：左状态卡（正方形）+ 右侧两张统计卡。
 *
 * 方块边长 = (可用宽 - 12dp) / 2，与旧实现 `(screenWidth - pad*2 - CARD_GAP) / 2`
 * 是同一个式子（`BoxWithConstraints` 的 maxWidth 已减去页面左右边距）。
 */
@Composable
private fun StatusGrid(
    state: OverviewUiState,
    colors: HyperColors,
    onOpenSettings: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val side = (maxWidth - HyperDimens.cardGap) / 2
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(side),
        ) {
            HeroCard(
                status = state.status,
                colors = colors,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            )
            Spacer(Modifier.width(HyperDimens.cardGap))
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
            ) {
                StatCard(
                    label = stringResource(R.string.ov_001),
                    enabled = state.enabled,
                    colors = colors,
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
                Spacer(Modifier.height(HyperDimens.cardGap))
                StatCard(
                    label = stringResource(R.string.ov_002),
                    enabled = state.slideEnabled,
                    colors = colors,
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                )
            }
        }
    }
}

/** 状态卡的配色 / 文案（对应旧 `OverviewPage.applyHero()`，逐值一致）。 */
private class HeroLook(
    val bg: Color,
    val icon: Color,
    val summary: Color,
    val title: Int,
    val summaryText: Int,
)

private fun heroLook(status: Int, colors: HyperColors): HeroLook = if (status == 2) {
    HeroLook(
        bg = if (colors.night) Color(0xFF16301F) else Color(0xFFDFFAE4),
        icon = (if (colors.night) Color(0xFF5BD07E) else Color(0xFF36D167)).withAlpha(0.78f),
        summary = (if (colors.night) Color(0xFFB8E8C5) else Color(0xFF2F3A32)).withAlpha(0.78f),
        title = R.string.ov_016,
        summaryText = R.string.ov_017,
    )
} else {
    HeroLook(
        bg = if (colors.night) Color(0xFF3A201E) else Color(0xFFFFE5E3),
        icon = (if (colors.night) Color(0xFFFF8A82) else Color(0xFFFF5A52)).withAlpha(0.78f),
        summary = if (colors.night) Color(0xFFFF8A82) else Color(0xFFFF5A52),
        title = R.string.ov_018,
        summaryText = if (status == 0) R.string.ov_019 else R.string.ov_020,
    )
}

/**
 * 状态卡：真正的 MIUIX [Card]（`pressFeedbackType = Tilt`、`showIndication = true`），
 * 倾斜 / 高亮 / 回正全部由库实现 —— 与旧 `StatusCardHost` 是同一个组件、同一组参数，
 * 只是不再需要 `AbstractComposeView` 桥和 `AndroidView` 塞图标。
 *
 * 图标右下角溢出：96dp、`BottomEnd` 对齐、向右下各推 22 / 24dp（旧版用负 margin）。
 */
@Composable
private fun HeroCard(
    status: Int,
    colors: HyperColors,
    modifier: Modifier = Modifier,
) {
    val look = heroLook(status, colors)

    // 结构与 SonyPods 的 StatusCard 完全一致（`HomePage.kt`）：
    //
    //     Card { Box(fillMaxSize) {
    //         Box(fillMaxSize().offset(x, y), contentAlignment = BottomEnd) { Icon(96.dp) }
    //         Column { 标题 / 摘要 }
    //     } }
    //
    // 内层 Box **偏移后仍留在 Card 里**：图标按 22 / 24dp 向右下探出，被 Card 的圆角
    // 边界裁掉 —— 这就是参考实现的样子（图标是卡片的装饰，不是压在页面上的贴纸）。
    // 之前放到 Card 外面，图标会溢出到相邻卡片和页面底色上，且按压缩放时不跟着倾斜。
    Card(
        modifier = modifier,
        colors = CardDefaults.defaultColors(color = look.bg),
        pressFeedbackType = PressFeedbackType.Tilt,
        showIndication = true,
    ) {
        Box(Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .offset(x = 22.dp, y = 24.dp),
                contentAlignment = Alignment.BottomEnd,
            ) {
                HyperIcon(kind = Icons.HAND, size = 96.dp, tint = look.icon)
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
            ) {
                HyperTextLabel(
                    text = stringResource(look.title),
                    color = colors.title,
                    size = 20.sp,
                    weight = HyperWeight.bold,
                    lineHeight = 26.sp,
                )
                HyperTextLabel(
                    text = stringResource(look.summaryText),
                    color = look.summary,
                    size = HyperText.sum,
                    weight = HyperWeight.medium,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(top = 2.dp),
                    maxLines = 2,
                )
            }
        }
    }
}

/**
 * SonyPods StatCard：标签 13sp Medium + 数值 24sp Bold，内边距 14dp，可点 → 设置页。
 * 对应旧 `OverviewPage.statCard()` + `Ui.clickableCard`（按压缩到 0.965）。
 */
@Composable
private fun StatCard(
    label: String,
    enabled: Boolean,
    colors: HyperColors,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .hyperPressable(onClick = onClick, pressScale = 0.965f, shape = HyperShapes.card)
            .background(colors.card, HyperShapes.card),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(14.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            HyperTextLabel(
                text = label,
                color = colors.summary,
                size = 13.sp,
                weight = HyperWeight.medium,
                lineHeight = 17.sp,
            )
            HyperTextLabel(
                text = stringResource(if (enabled) R.string.ov_003 else R.string.ov_004),
                color = colors.title,
                size = HyperText.stat,
                weight = HyperWeight.bold,
                lineHeight = 30.sp,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
    }
}
