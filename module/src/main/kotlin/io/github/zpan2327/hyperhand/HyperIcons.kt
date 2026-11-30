package io.github.zpan2327.hyperhand

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp

/**
 * 图标桥：把 [Icons] 里那批 960 viewBox 的 Material Symbols 路径直接转成 Compose 的
 * [ImageVector]，**不重抄一份 path 数据**（`Icons.PATHS` 已改成包内可见就是为这个）。
 *
 * 视口与缩放规则与原生 `Icons.draw()` 一致：`canvas.scale(size / 960f)`，图形本身在
 * 80..880 之间留 8.3% 的内边距 —— 所以 24dp 的图标看起来只有 20dp 大，两边保持一致。
 */
object HyperIcons {

    private val cache = HashMap<Int, ImageVector>()

    /** 按 [Icons] 里的 kind 取图标（HOME / GEAR / INFO / …）。 */
    fun icon(kind: Int): ImageVector = cache.getOrPut(kind) {
        check(kind in Icons.PATHS.indices) { "未知图标 kind=$kind" }
        ImageVector.Builder(
            name = "HyperHand.$kind",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = VIEWPORT,
            viewportHeight = VIEWPORT,
        ).addPath(
            pathData = addPathNodes(Icons.PATHS[kind]),
            fill = SolidColor(Color.Black),
        ).build()
    }

    /**
     * MIUIX `ArrowUpDown`（选择类设置行右侧的上下双箭头）。
     *
     * 非正方形：视口 10 × 16，调用方给 `Modifier.size(10.dp, 16.dp)`。
     */
    val ArrowUpDown: ImageVector by lazy {
        ImageVector.Builder(
            name = "HyperHand.ArrowUpDown",
            defaultWidth = 10.dp,
            defaultHeight = 16.dp,
            viewportWidth = 10f,
            viewportHeight = 16f,
        ).addPath(
            pathData = addPathNodes(Icons.PATH_UP_DOWN),
            fill = SolidColor(Color.Black),
        ).build()
    }

    private const val VIEWPORT = 960f
}

/** 语法糖：`HyperIcon(Icons.GEAR, 22.dp, colors.title)`。 */
@Composable
fun HyperIcon(
    kind: Int,
    size: androidx.compose.ui.unit.Dp,
    tint: Color,
    modifier: Modifier = Modifier,
) {
    Image(
        painter = rememberVectorPainter(HyperIcons.icon(kind)),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = modifier.size(size),
    )
}

/** 上下双箭头（选择类行），尺寸固定 10 × 16dp。 */
@Composable
fun HyperArrowUpDown(tint: Color, modifier: Modifier = Modifier) {
    Image(
        painter = rememberVectorPainter(HyperIcons.ArrowUpDown),
        contentDescription = null,
        colorFilter = ColorFilter.tint(tint),
        modifier = modifier.size(10.dp, 16.dp),
    )
}
