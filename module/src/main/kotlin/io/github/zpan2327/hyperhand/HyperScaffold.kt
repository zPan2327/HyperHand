package io.github.zpan2327.hyperhand

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * OS4 Glass 页面骨架 —— 顶栏统一使用 miuix-glass 的 [GlassTopAppBar]。
 *
 * - 折叠大标题 + 副标题内置于 GlassTopAppBar，随 ScrollBehavior 联动；
 * - 传入内容侧的 `backdrop` 时开启渐进模糊 + 玻璃材质（OS4 顶栏质感）；
 * - [plain] 关于页仍保持小标题形态（`expandable = false`），由 `collapse` 驱动标题淡入/条体着色；
 * - 顶栏操作按钮使用 [GlassIconButton]。
 */
@Composable
fun HyperScaffold(
    title: String,
    collapse: Float = 0f,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    actionIcon: Int = -1,
    onAction: (() -> Unit)? = null,
    plain: Boolean = false,
    titleAlwaysVisible: Boolean = false,
    backdrop: Backdrop? = null,
    containerColor: Color? = null,
    scrollBehavior: ScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState()),
    content: @Composable (PaddingValues) -> Unit,
) {
    val barBackdrop = backdrop ?: LocalHyperBackdrop.current
    val t = collapse.coerceIn(0f, 1f)
    // plain（关于页）：整屏渐变自带颜色，条体要等滚到底才化开，否则会切出一条硬边。
    val solid = if (plain) ((t - 0.86f) / 0.14f).coerceIn(0f, 1f) else 1f
    val titleAlpha = if (titleAlwaysVisible) 1f else ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)

    val actions: @Composable RowScope.() -> Unit = {
        if (actionIcon >= 0 && onAction != null) {
            GlassIconButton(
                onClick = onAction,
                modifier = Modifier.padding(end = 4.dp),
            ) {
                HyperIcon(
                    kind = actionIcon,
                    size = 20.dp,
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }

    CompositionLocalProvider(LocalHyperBackdrop provides barBackdrop) {
        Scaffold(
            modifier = modifier.fillMaxSize(),
            containerColor = containerColor ?: Color.Transparent,
            topBar = {
                if (plain) {
                    GlassTopAppBar(
                        title = title,
                        largeTitle = "",
                        expandable = false,
                        progressiveBlur = barBackdrop != null,
                        backdrop = barBackdrop,
                        scrollBehavior = scrollBehavior,
                        titleAlpha = { titleAlpha },
                        backgroundAlpha = { solid },
                        actions = actions,
                    )
                } else {
                    GlassTopAppBar(
                        title = title,
                        largeTitle = title,
                        subtitle = subtitle,
                        progressiveBlur = barBackdrop != null,
                        backdrop = barBackdrop,
                        scrollBehavior = scrollBehavior,
                        titleAlpha = { 1f },
                        backgroundAlpha = { 1f },
                        actions = actions,
                    )
                }
            },
            content = content,
        )
    }
}

/**
 * 展开态的大标题（保留给非 Glass 场景/兼容旧调用）。
 */
@Composable
fun HyperLargeTitle(
    title: String,
    subtitle: String,
    collapse: Float,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = hyperColors
    val t = collapse.coerceIn(0f, 1f)
    if (title.isEmpty() || t >= 0.99f) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topPadding)
            .offset(y = -(t * HyperDimens.headerBlock.value * 0.35f).dp)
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

/**
 * 页面内容里的**大标题**（32sp 左对齐 + 副标题）。
 */
@Composable
fun HyperPageHeading(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    startInset: Dp = 14.dp,
    collapse: Float = 0f,
) {
    val colors = hyperColors
    val t = collapse.coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = (1f - t * 4f).coerceIn(0f, 1f) }
            .padding(start = startInset, top = 10.dp, bottom = 16.dp),
    ) {
        Text(
            text = title,
            color = colors.title,
            fontSize = 32.sp,
            fontWeight = FontWeight.Normal,
            lineHeight = 40.sp,
        )
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                color = colors.summary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
