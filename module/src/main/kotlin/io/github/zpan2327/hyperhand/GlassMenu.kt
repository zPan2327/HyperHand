package io.github.zpan2327.hyperhand

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassPopupItem
import top.yukonga.miuix.kmp.glass.GlassTopAppBarDefaults
import top.yukonga.miuix.kmp.glass.GlassTransformPopup
import top.yukonga.miuix.kmp.glass.glassPopupAnchor
import top.yukonga.miuix.kmp.glass.glassPopupAnchorContent
import top.yukonga.miuix.kmp.glass.rememberGlassPopupAnchor
import top.yukonga.miuix.kmp.theme.MiuixTheme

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
                        .zIndex(if (host.latest === entry.menu) 1f else 0f),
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
        Box(content = content)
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
 * 顶栏玻璃图标按钮 + 锚定下拉菜单（miuix `GlassTransformPopup`）。
 *
 * 直接使用 miuix 的 [GlassIconButton]：它继承 `GlassTopAppBar` 的按钮进度 —— 页面静止时
 * 只显示裸图标、不画圆形轮廓，页面滚动后才随顶栏材质淡入圆形玻璃底，与引用页 / 按键映射页
 * 左上角返回按钮完全一致。之前这里手绘的常显圆形玻璃面已移除。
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
    val haptics = rememberHyperHaptics()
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
    GlassIconButton(
        onClick = {
            haptics.click()
            if (menu.isOpen) menu.dismiss() else menu.open()
        },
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

/** 标准玻璃菜单项（与 KernelSU 重启菜单同款：默认内边距 / 高度 / 字号）。 */
@Composable
fun HyperGlassMenuItem(text: String, onClick: () -> Unit) {
    val haptics = rememberHyperHaptics()
    GlassPopupItem(
        text = text,
        onClick = {
            haptics.tick()
            onClick()
        },
    )
}
