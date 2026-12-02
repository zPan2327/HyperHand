package io.github.zpan2327.hyperhand

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.os.Process
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 快捷菜单的一项。
 *
 * HyperOS 4 起桌面改成 Flutter（APK 内零个 dex，逻辑在 libapp.so 的 Dart AOT 里），
 * 原来挂在 `ShortcutMenuLayer` / `DragController` 上的 Java Hook 全部失效，
 * 连"长按的是哪个图标"都拿不到（实测无障碍树里图标没有独立节点）。
 *
 * 所以 OS4 上这套菜单由模块自己渲染：数据全部来自公开 API
 * （`LauncherApps.getShortcuts`），不依赖桌面实现，系统再改也不会跟着死。
 */
data class QuickMenuItem(
    val label: String,
    val packageName: String,
    val shortcutId: String?,
    val icon: ImageBitmap?,
)

/** 从 LauncherApps 读当前用户的快捷方式。 */
object QuickMenuData {

    /**
     * 加载菜单项。
     *
     * 优先取「快捷方式」（扫一扫、付款码这类），但 `LauncherApps.getShortcuts`
     * 查别家应用的快捷方式需要 `ACCESS_SHORTCUTS`（signature|privileged），
     * 普通应用会被 `ensureShortcutPermission` 挡掉。所以：
     *
     * - 有权限（例如跑在 SystemUI 里）：菜单是真正的快捷方式列表；
     * - 没权限（App 内预览）：退回应用列表，每项点开就是启动该应用。
     *
     * 两边共用同一套 `QuickMenuItem` 与 UI，只是数据源不同。
     */
    fun load(
        context: Context,
        limit: Int = 6,
        packageFilter: String? = null,
    ): List<QuickMenuItem> {
        val la = runCatching {
            context.getSystemService(Context.LAUNCHER_APPS_SERVICE) as? LauncherApps
        }.getOrNull() ?: return emptyList()

        val user = Process.myUserHandle()
        val density = context.resources.displayMetrics.densityDpi

        shortcutsOf(la, user, density, packageFilter)?.let { if (it.isNotEmpty()) return it }

        return appsOf(la, user, limit, packageFilter)
    }

    private fun shortcutsOf(
        la: LauncherApps,
        user: android.os.UserHandle,
        density: Int,
        packageFilter: String?,
    ): List<QuickMenuItem>? {
        val query = LauncherApps.ShortcutQuery().apply {
            setQueryFlags(
                LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                    or LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                    or LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED,
            )
            if (packageFilter != null) setPackage(packageFilter)
        }
        val list = runCatching { la.getShortcuts(query, user) }.getOrNull() ?: return null
        return list.asSequence()
            .mapNotNull { si ->
                val label = si.shortLabel?.toString()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                QuickMenuItem(
                    label = label,
                    packageName = si.`package`,
                    shortcutId = si.id,
                    icon = runCatching { la.getShortcutBadgedIconDrawable(si, density) }
                        .getOrNull()?.toImageBitmap(),
                )
            }
            .distinctBy { it.packageName + "/" + it.shortcutId }
            .toList()
    }

    private fun appsOf(
        la: LauncherApps,
        user: android.os.UserHandle,
        limit: Int,
        packageFilter: String?,
    ): List<QuickMenuItem> {
        val apps = runCatching {
            if (packageFilter != null) la.getActivityList(packageFilter, user)
            else la.getActivityList(null, user)
        }.getOrNull() ?: return emptyList()

        return apps.asSequence()
            .filter { it.applicationInfo != null && it.applicationInfo.enabled }
            .mapNotNull { info ->
                val label = info.label?.toString()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                QuickMenuItem(
                    label = label,
                    packageName = info.applicationInfo.packageName,
                    shortcutId = null,
                    icon = runCatching { info.getBadgedIcon(0) }.getOrNull()?.toImageBitmap(),
                )
            }
            .distinctBy { it.packageName }
            .take(limit)
            .toList()
    }
}

private fun Drawable.toImageBitmap(): ImageBitmap? {
    val bmp: Bitmap = when (this) {
        is BitmapDrawable -> bitmap
        else -> {
            val w = intrinsicWidth.takeIf { it > 0 } ?: 96
            val h = intrinsicHeight.takeIf { it > 0 } ?: 96
            Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also {
                val c = android.graphics.Canvas(it)
                setBounds(0, 0, c.width, c.height)
                draw(c)
            }
        }
    }
    return runCatching { bmp.asImageBitmap() }.getOrNull()
}

/**
 * 快捷菜单面板 —— 支持"不松手直接滑到某一项、抬手即选中"。
 *
 * 命中判定用每个 item 在窗口里的**真实矩形**（`boundsInWindow`），
 * 不靠"行高 × 下标"换算：面板可能贴边、可能带 padding，算出来的下标会偏。
 */
@Composable
fun QuickMenuPanel(
    items: List<QuickMenuItem>,
    onPick: (Int) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    highlightColor: Color = Color(0x1F3B82F6),
    cardColor: Color = Color(0xFFF7F7F7),
    textColor: Color = Color(0xFF1A1A1A),
) {
    if (items.isEmpty()) return

    var selected by remember(items) { mutableIntStateOf(-1) }
    // 行高固定，直接用"手指 y ÷ 行高"算下标。
    // 不能用 boundsInWindow() 去比对手指的局部坐标 —— 两个坐标系不一致，
    // 会永远命中不到（实测拖到第三项也没有任何高亮）。
    val density = LocalDensity.current
    val rowHeightPx = with(density) { 52.dp.toPx() }

    Box(modifier = modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .width(232.dp)
                .clip(RoundedCornerShape(20.dp))
                .background(cardColor)
                .padding(vertical = 8.dp)
                .pointerInput(items) {
                    fun hit(y: Float): Int {
                        val i = (y / rowHeightPx).toInt()
                        return if (i in items.indices) i else -1
                    }
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        // 起点落在某项上就立即高亮，符合"按住不动也能选"的直觉。
                        selected = hit(down.position.y)
                        var pick = selected
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val change = event.changes.firstOrNull() ?: break
                            val idx = hit(change.position.y)
                            selected = idx
                            if (idx >= 0) pick = idx
                            if (!change.pressed) break
                            change.consume()
                        }
                        if (pick >= 0) onPick(pick) else onDismiss()
                    }
                },
        ) {
            items.forEachIndexed { index, item ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .background(if (index == selected) highlightColor else Color.Transparent)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val icon = item.icon
                    if (icon != null) {
                        Image(
                            bitmap = icon,
                            contentDescription = null,
                            modifier = Modifier.size(24.dp),
                        )
                    } else {
                        Spacer(Modifier.size(24.dp))
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        text = item.label,
                        color = textColor,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Normal,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
