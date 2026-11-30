package io.github.zpan2327.hyperhand

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 折叠式大标题栏（Compose 版）—— 逐条对齐 `TopBar.java`：
 *
 * | 状态 | 大标题 | 折叠标题 |
 * |---|---|---|
 * | 展开 | title1 **32sp / Normal**，左边距 26dp，下面 14sp 副标题 | — |
 * | 折叠 | 上移 + 淡出 | title3 **20sp / Medium**，**水平居中** |
 *
 * 条体：展开态完全透明；滚起来后快速升到 1（`collapse / 0.12`），底色取 `bg × 0.90`
 * —— 几乎不透光，背后内容只剩一点点色晕。
 *
 * **本版未做的部分**：条体底下那层 18dp 高斯模糊（原 `TopBar` 用
 * `RenderNode` + `RenderEffect` 录本页内容实现）。因为底色已经是 90% 不透明，
 * 那层模糊只贡献「很淡的质感」，肉眼差异极小；等页面全部迁完再用
 * `Modifier.blur` / `drawBackdrop` 补上（见 docs/UI_AUDIT.md §4.2）。
 *
 * `plain = true`（关于页）时不走 8% 的快速斜坡，而是 `(collapse - 0.86) / 0.14`，
 * 滚到底才化成底色 —— 关于页自带整屏渐变，顶栏太早压成实色会把渐变切出一条边。
 */
@Composable
fun CollapsingTopBar(
    title: String,
    subtitle: String,
    collapse: Float,
    statusInsetPx: Int,
    modifier: Modifier = Modifier,
    showLarge: Boolean = true,
    plain: Boolean = false,
    actionIcon: Int = -1,
    onAction: (() -> Unit)? = null,
) {
    val colors = hyperColors
    val density = LocalDensity.current
    val statusInset = with(density) { statusInsetPx.toDp() }

    val barH = HyperDimens.barH
    // 不随「本页有没有大标题」变化，否则切页时内容会整体跳一下（原 TopBar 注释）。
    val headerBlock = if (showLarge) HyperDimens.headerBlock else 120.dp
    val totalH = statusInset + barH + headerBlock

    val t = collapse.coerceIn(0f, 1f)
    val solid = if (plain) {
        ((t - 0.86f) / 0.14f).coerceIn(0f, 1f)
    } else {
        (t / 0.12f).coerceIn(0f, 1f)
    }
    val barAlpha = if (plain) solid else solid * 0.90f

    Box(modifier.fillMaxWidth().height(totalH)) {
        // ---------------------------------------------------------- 条体
        if (barAlpha > 0.003f) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(statusInset + barH)
                    .background(colors.bg.copy(alpha = barAlpha)),
            )
        }

        // ---------------------------------------------------------- 展开态大标题
        if (showLarge && t < 0.99f && title.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .offset(
                        x = 0.dp,
                        y = statusInset + barH - (t * headerBlock.value * 0.35f).dp,
                    )
                    .padding(start = HyperDimens.titlePad)
                    .graphicsLayer { alpha = 1f - t },
            ) {
                HyperTextLabel(
                    text = title,
                    color = colors.title,
                    size = HyperText.display,
                    weight = HyperWeight.regular,
                    lineHeight = 40.sp,
                )
                if (subtitle.isNotEmpty()) {
                    HyperTextLabel(
                        text = subtitle,
                        color = colors.summary,
                        size = HyperText.sum,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
            }
        }

        // ---------------------------------------------------------- 折叠态小标题（居中）
        val smallAlpha = ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)
        if (smallAlpha > 0.01f && title.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(statusInset + barH),
                contentAlignment = Alignment.Center,
            ) {
                HyperTextLabel(
                    text = title,
                    color = colors.title,
                    size = HyperText.hero,
                    weight = HyperWeight.medium,
                    lineHeight = 26.sp,
                    modifier = Modifier.graphicsLayer { alpha = smallAlpha },
                )
            }
        }

        // ---------------------------------------------------------- 右上角动作（常显）
        if (actionIcon >= 0 && onAction != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(y = statusInset + (barH - 40.dp) / 2)
                    .padding(end = 8.dp)
                    .size(40.dp)
                    .hyperPressable(onClick = onAction, light = false),
                contentAlignment = Alignment.Center,
            ) {
                HyperIcon(kind = actionIcon, size = 22.dp, tint = colors.title)
            }
        }
    }
}

/** 页面级「一行说明都没有」的占位页 —— 迁移期用，提示该页尚未迁到 Compose。 */
@Composable
fun PlaceholderPage(
    title: String,
    statusInsetPx: Int,
    note: String,
) {
    val colors = hyperColors
    val density = LocalDensity.current
    Box(
        Modifier
            .fillMaxWidth()
            .height(with(density) { (statusInsetPx + 240).toDp() }),
    ) {
        Column(
            modifier = Modifier
                .padding(
                    start = HyperDimens.titlePad,
                    top = with(density) { statusInsetPx.toDp() } + HyperDimens.barH,
                ),
        ) {
            HyperTextLabel(
                text = title,
                color = colors.title,
                size = HyperText.display,
                lineHeight = 40.sp,
            )
            HyperTextLabel(
                text = note,
                color = colors.summary,
                size = HyperText.sum,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 10.dp),
            )
        }
    }
}
