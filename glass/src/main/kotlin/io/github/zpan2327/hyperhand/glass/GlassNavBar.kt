package io.github.zpan2327.hyperhand.glass

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * OS4 风格的悬浮玻璃底栏 —— 直接使用 miuix-glass 的 `GlassNavigationBar`。
 *
 * - 玻璃材质、边缘高光、胶囊指示器与位移动画由 miuix 的 OS4 Glass Component 统一渲染；
 * - 传入 `backdrop`（内容侧的 LayerBackdrop）即可真实采样/折射页面内容；
 * - 底部导航栏 inset 由组件内部通过 `defaultWindowInsetsPadding` 自动让位。
 *
 * @param backdrop 内容采样器，通常来自 `rememberLayerBackdrop(backgroundColor = ...)`。
 * @param bottomPadding 兼容旧调用保留；底部安全区由 miuix 处理。
 * @param accent 选中态强调色，null 用默认 primary。
 */
@Composable
fun HyperGlassNavBar(
    items: List<GlassNavigationItem>,
    selectedIndex: Int,
    onItemClick: (Int) -> Unit,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    bottomPadding: Dp? = null,
    accent: Color? = null,
    isDark: Boolean = isNight(),
) {
    val primary = accent ?: Color(0xFF3482FF)
    val colors = if (isDark) {
        darkColorScheme(primary = primary)
    } else {
        lightColorScheme(primary = primary)
    }
    MiuixTheme(colors = colors) {
        GlassNavigationBar(
            items = items,
            selectedIndex = selectedIndex,
            onSelect = onItemClick,
            backdrop = backdrop,
            modifier = modifier,
            defaultWindowInsetsPadding = true,
            selectedColor = primary,
        )
    }
}

/** 三个 tab 的默认条目（概览 / 设置 / 关于）。 */
@Composable
fun rememberHyperNavItems(): List<GlassNavigationItem> = listOf(
    GlassNavigationItem(label = stringResource(R.string.tab_overview), icon = HhIcons.Home),
    GlassNavigationItem(label = stringResource(R.string.tab_settings), icon = HhIcons.Settings),
    GlassNavigationItem(label = stringResource(R.string.tab_about), icon = HhIcons.Info),
)

@Composable
private fun isNight(): Boolean {
    val uiMode = LocalConfiguration.current.uiMode
    return (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
}
