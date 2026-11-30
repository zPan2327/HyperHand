package io.github.zpan2327.hyperhand.glass

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.zpan2327.liquidglass.IosLiquidGlassNavigationBar
import top.yukonga.miuix.kmp.basic.NavigationItem
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.Home
import top.yukonga.miuix.kmp.icon.extended.Info
import top.yukonga.miuix.kmp.icon.extended.Settings
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme

/**
 * 液态玻璃底栏的 **Composable 形态** —— `HyperGlassBarView`（`AbstractComposeView` 桥）的替代。
 *
 * 桥那层做的事只有三件：套 `MiuixTheme`、把 7 个 setter 变成状态、给顶部留 14dp 溢出余量。
 * 这三件在 Composable 里都是参数，所以这里没有状态、没有 View 生命周期、没有
 * `ViewCompositionStrategy`，也没有「强制重画」的必要：
 *
 * - 桥里的 `onContentScrolled()` 是为了解决「宿主 invalidate() 只会让父 View 的 RenderNode
 *   变脏，Compose 那张 AndroidComposeView 仍是干净的，玻璃僵在上一帧」。全 Compose 之后
 *   底栏与内容在同一棵树上，内容变化自然会走到 draw 阶段，这个信号可以彻底删掉。
 * - 桥里的 `redrawSignal` 仍然保留成参数：`IosLiquidGlassNavigationBar` 内部还在读它，
 *   全 Compose 场景传 0 即可（默认值）。
 *
 * 玻璃渲染本体的 `IosLiquidGlassNavigationBar`、`Lens`、`Vibrancy`、`InnerShadow`、
 * `InteractiveHighlight`、`DampedDragAnimation` **一行未改**。
 *
 * @param backdrop 内容采样器。全 Compose 时传 `rememberLayerBackdrop()`，
 *   并给被采样的内容挂 `Modifier.layerBackdrop(backdrop)`；传 null 时退化为纯 tinted 胶囊。
 * @param position 横滑过程中的连续位置（0..tabsCount-1），指示器直接跟手。
 *   代码切页时传 null，让指示器走自己的弹簧（避免「飞一帧、卡三帧、再跳一下」）。
 * @param bottomPadding 胶囊底边以下的预留（dp）。为 null 时由组件按系统导航栏 inset 自行计算；
 *   宿主已经用 margin 让开系统栏时应显式给出，否则会重复叠加一遍 inset。
 * @param accent 选中态强调色（对应桥的 `setAccentColor`）。null 用 `#3482FF`。
 */
@Composable
fun HyperGlassNavBar(
    items: List<NavigationItem>,
    selectedIndex: Int,
    onItemClick: (Int) -> Unit,
    backdrop: Backdrop?,
    modifier: Modifier = Modifier,
    position: Float? = null,
    bottomPadding: Dp? = null,
    accent: Color? = null,
    isDark: Boolean = isNight(),
    redrawSignal: Int = 0,
) {
    // miuix 默认主题色与本项目的设计 token 同源（primary #3482FF、surfaceContainer #FFFFFF），
    // 所以只用宿主的强调色覆盖 primary，其余取默认值 —— 与桥里的做法完全一致。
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
            position = position,
            bottomPadding = bottomPadding,
            // 胶囊在这个 Composable 里是顶格画的，按下时容器整体放大 + 10dp 投影。
            // 没有余量时胶囊顶边会被宿主边界削平成一条直线（桥的注释里记过这个坑）。
            modifier = modifier.padding(top = OverhangRoom),
            redrawSignal = redrawSignal,
        )
    }
}

/**
 * 三个 tab 的默认条目（概览 / 设置 / 关于），文案取自本模块 strings（与桥完全同源）。
 * 放在这里是为了让 `:module` 不必依赖 `miuix-icons`（它在 `:glass` 里是 `implementation`）。
 */
@Composable
fun rememberHyperNavItems(): List<NavigationItem> = listOf(
    NavigationItem(label = stringResource(R.string.tab_overview), icon = MiuixIcons.Home),
    NavigationItem(label = stringResource(R.string.tab_settings), icon = MiuixIcons.Settings),
    NavigationItem(label = stringResource(R.string.tab_about), icon = MiuixIcons.Info),
)

@Composable
private fun isNight(): Boolean {
    val uiMode = LocalConfiguration.current.uiMode
    return (uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
        android.content.res.Configuration.UI_MODE_NIGHT_YES
}

/** 按下放大 + 投影需要的溢出余量（只加在顶部，胶囊视觉位置不变）。 */
private val OverhangRoom = 14.dp
