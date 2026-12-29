package io.github.zpan2327.hyperhand

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.indication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glass
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.glassShadow
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.material.GlassDefaults
import top.yukonga.miuix.kmp.material.GlassShadow
import top.yukonga.miuix.kmp.material.GlassShadows
import top.yukonga.miuix.kmp.material.GlassShape
import top.yukonga.miuix.kmp.squircle.rememberSquircleShape
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.MiuixIndication

/**
 * 顶栏玻璃菜单（对齐 KernelSU 的 `GlassMenuHost` / `GlassMenuButton`）。
 *
 * miuix 的 `GlassTransformPopup` 必须由锚点按钮所在的根 `Box` 承载；把它抬到整个主界面
 * 的最外层宿主里，菜单不会被页面 / 底栏裁切，且可通过 `zIndex` 压住所有页面层。
 * 同一时间只保留一个打开的菜单（打开新的会先关闭旧的）。
 */
private val LocalGlassMenus = staticCompositionLocalOf<GlassMenuHostState?> { null }

private class GlassMenuEntry(
    val menu: GlassMenuState,
    val content: @Composable BoxScope.() -> Unit,
)

private class GlassMenuHostState {
    val entries = mutableStateListOf<GlassMenuEntry>()
    var latest by mutableStateOf<GlassMenuState?>(null)
        private set

    fun open(menu: GlassMenuState) {
        if (latest === menu) return
        latest?.dismiss()
        latest = menu
    }

    fun remove(entry: GlassMenuEntry) {
        entries.remove(entry)
        if (latest === entry.menu) latest = null
    }
}

internal class GlassMenuState(private val onOpen: (GlassMenuState) -> Unit) {
    var isOpen by mutableStateOf(false)
        private set

    fun open() {
        onOpen(this)
        isOpen = true
    }

    fun dismiss() {
        isOpen = false
    }
}

@Composable
internal fun rememberGlassMenuState(): GlassMenuState {
    val host = LocalGlassMenus.current
    return remember(host) { GlassMenuState { host?.open(it) } }
}

/** 菜单宿主：包住主界面，把各页面 `HyperGlassMenuButton` 的弹层渲染在最上层。 */
@Composable
fun HyperGlassMenuHost(content: @Composable () -> Unit) {
    val host = remember { GlassMenuHostState() }
    Box(Modifier.fillMaxSize()) {
        CompositionLocalProvider(LocalGlassMenus provides host, content = content)
        host.entries.forEach { entry ->
            key(entry) {
                Box(
                    modifier = Modifier
                        .zIndex(if (host.latest === entry.menu) 1f else 0f)
                        .focusProperties { if (!entry.menu.isOpen) canFocus = false },
                    content = entry.content,
                )
            }
        }
    }
}

@Composable
private fun GlassMenuLayer(menu: GlassMenuState, content: @Composable BoxScope.() -> Unit) {
    val host = LocalGlassMenus.current
    if (host == null) {
        Box(Modifier.focusProperties { if (!menu.isOpen) canFocus = false }, content = content)
        return
    }
    val currentContent by rememberUpdatedState(content)
    val entry = remember(menu) { GlassMenuEntry(menu) { currentContent() } }
    DisposableEffect(host, entry) {
        host.entries.add(entry)
        onDispose { host.remove(entry) }
    }
}

/**
 * 顶栏圆角玻璃图标按钮 + 锚定下拉菜单（miuix `GlassTransformPopup`）。
 *
 * 按钮必须放在 `GlassTopAppBar` 的 `actions` 里，继承顶栏的 `GlassHeaderContext`：
 * 静止时也有完整的圆形玻璃材质（此前放在顶栏外的独立浮层里，未滚动时圆底不显示）。
 * 图标带 `glassPopupAnchorContent`，菜单展开/收起时由锚点接管图标过渡，不会抖动或重影。
 */
@Composable
fun HyperGlassMenuButton(
    icon: Int,
    contentDescription: String,
    modifier: Modifier = Modifier,
    tint: Color = MiuixTheme.colorScheme.onSurface,
    content: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    val anchor = rememberGlassPopupAnchor()
    val menu = rememberGlassMenuState()
    val dismiss = remember(menu) { menu::dismiss }
    val backdrop = LocalHyperBackdrop.current
    GlassMenuLayer(menu) {
        GlassTransformPopup(
            show = menu.isOpen,
            onDismissRequest = dismiss,
            anchor = anchor,
            backdrop = backdrop,
            anchorContent = {
                HyperIcon(kind = icon, size = 24.dp, tint = tint)
            },
        ) { content(dismiss) }
    }
    RoundGlassActionButton(
        onClick = { if (menu.isOpen) menu.dismiss() else menu.open() },
        modifier = modifier.glassPopupAnchor(
            anchor = anchor,
            cornerRadius = GlassTopAppBarDefaults.ButtonSize / 2,
            floating = true,
        ),
    ) {
        HyperIcon(
            kind = icon,
            size = 24.dp,
            tint = tint,
            modifier = Modifier.glassPopupAnchorContent(anchor),
        )
    }
}

/**
 * 常显圆形玻璃按钮。
 *
 * 顶栏自带的 `GlassIconButton` 会跟随顶栏滚动进度淡入（`materialProgress` 在未滚动时为 0），
 * 静止时只剩一个裸图标、看不到圆形底。这里直接用 miuix 公开的 `Modifier.glass` 按顶栏按钮
 * 同一套材质（`buttonMaterial / buttonStroke / buttonFill / GlassShadows.Regular`）画一个
 * 恒显的 44dp 圆形玻璃面，放在 `GlassTopAppBar` 的 `actions` 槽位里保持排版一致。
 */
@Composable
private fun RoundGlassActionButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val backdrop = LocalHyperBackdrop.current
    val shape = rememberSquircleShape(GlassShape(GlassTopAppBarDefaults.ButtonSize / 2))
    val interaction = remember { MutableInteractionSource() }
    val pressedOverlay = GlassTopAppBarDefaults.buttonPressedOverlay()
    val indication = remember(pressedOverlay) {
        MiuixIndication(
            color = pressedOverlay.copy(alpha = 1f),
            pressAlpha = pressedOverlay.alpha,
            hoverAlpha = 0f,
        )
    }
    val material = GlassTopAppBarDefaults.buttonMaterial()
    val stroke = GlassTopAppBarDefaults.buttonStroke()
    val fill = GlassTopAppBarDefaults.buttonFill()
    Box(
        modifier = modifier
            .size(GlassTopAppBarDefaults.ButtonSize)
            .glassShadow(shape, GlassShadows.Regular)
            .clickable(
                interactionSource = interaction,
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .then(
                    if (backdrop != null) {
                        Modifier.glass(
                            backdrop = backdrop,
                            shape = shape,
                            style = GlassDefaults.Style,
                            material = material,
                            stroke = stroke,
                            shading = false,
                        )
                    } else {
                        Modifier.background(fill)
                    },
                ),
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .clip(shape)
                .indication(interaction, indication),
        )
        content()
    }
}

/** 标准玻璃菜单项（与 KernelSU 重启菜单同款：默认内边距 / 高度 / 字号）。 */
@Composable
fun HyperGlassMenuItem(text: String, onClick: () -> Unit) {
    GlassPopupItem(text = text, onClick = onClick)
}
