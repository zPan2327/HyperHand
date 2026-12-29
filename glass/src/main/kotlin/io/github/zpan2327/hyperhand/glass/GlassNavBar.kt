package io.github.zpan2327.hyperhand.glass

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import io.github.zpan2327.liquidglass.IosLiquidGlassNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassNavigationBar
import top.yukonga.miuix.kmp.glass.GlassNavigationItem
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * OS4 风格的悬浮玻璃底栏 —— 「默认」导航样式，直接使用 miuix-glass 的 `GlassNavigationBar`。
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

/**
 * 3.5.1 线上液态玻璃底栏 —— 「IOS」导航样式。
 *
 * 完整保留 3.5.1 的 `IosLiquidGlassNavigationBar`（透镜折射、按压放大、高光、阻尼拖拽），
 * 仅把图标换成自包含的 [HhIcons]，并把渲染层适配到 miuix 0.9.5-rc07 的 `drawBackdrop`。
 */
@Composable
fun HyperIosNavBar(
    items: List<NavigationItem>,
    selectedIndex: Int,
    onItemClick: (Int) -> Unit,
    backdrop: LayerBackdrop?,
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
        IosLiquidGlassNavigationBar(
            items = items,
            selectedIndex = selectedIndex,
            onItemClick = onItemClick,
            backdrop = backdrop,
            modifier = modifier,
            bottomPadding = bottomPadding,
        )
    }
}

/** 三个 tab 的默认条目（概览 / 设置 / 关于）—— 默认 miuix Glass 样式。 */
@Composable
fun rememberHyperNavItems(): List<GlassNavigationItem> = listOf(
    GlassNavigationItem(label = stringResource(R.string.tab_overview), icon = HhIcons.Home),
    GlassNavigationItem(label = stringResource(R.string.tab_settings), icon = HhIcons.Settings),
    GlassNavigationItem(label = stringResource(R.string.tab_about), icon = HhIcons.Info),
)

/** 三个 tab 的默认条目 —— IOS 液态底栏样式（miuix basic NavigationItem）。 */
@Composable
fun rememberHyperIosNavItems(): List<NavigationItem> = listOf(
    NavigationItem(label = stringResource(R.string.tab_overview), icon = HhIcons.Home),
    NavigationItem(label = stringResource(R.string.tab_settings), icon = HhIcons.Settings),
    NavigationItem(label = stringResource(R.string.tab_about), icon = HhIcons.Info),
)

@Composable
private fun isNight(): Boolean {
    val uiMode = LocalConfiguration.current.uiMode
    return (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
}
