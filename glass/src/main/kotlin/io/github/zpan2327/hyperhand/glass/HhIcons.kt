package io.github.zpan2327.hyperhand.glass

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.ImageVector.Builder
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/**
 * HyperHand 自绘的线性图标集（24dp 网格、2dp 描边、圆头圆角）。
 *
 * miuix 0.9.5-rc07 移除了 `MiuixIcons.Regular` / `MiuixIcons.Light`，
 * 而 `miuix-icons-android` 构件只发到 0.9.5-rc02，混用会在运行时抛
 * `NoClassDefFoundError: MiuixIcons$Regular`。rc07 的 `MiuixIcons.Symbol.*`
 * 是 VariableSymbol/Painter，无法直接填给 `GlassNavigationItem.icon: ImageVector`
 * 以及智能按键页各处的 `Icon(imageVector = ...)`，因此这里提供一套完全自包含的
 * ImageVector 图标（视觉上与 OS4 线性图标一致，不引入额外构件）。
 */
object HhIcons {

    private val stroke = SolidColor(Color.White)

    private fun icon(name: String, pathData: String): ImageVector = Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
        autoMirror = false,
    ).addPath(
        pathData = PathParser().parsePathString(pathData).toNodes(),
        fill = null,
        stroke = stroke,
        strokeLineWidth = 2f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()

    val Home = icon("HhHome", "M3 10.5 L12 3 L21 10.5 V20 A1 1 0 0 1 20 21 H4 A1 1 0 0 1 3 20 Z M9 21 V14 H15 V21")
    val Settings = icon(
        "HhSettings",
        "M12 15.5 A3.5 3.5 0 1 0 12 8.5 A3.5 3.5 0 1 0 12 15.5 " +
            "M19.4 15 A1.7 1.7 0 0 0 19.7 16.9 L19.8 17 A2 2 0 1 1 17 19.8 L16.9 19.7 " +
            "A1.7 1.7 0 0 0 15 19.4 A1.7 1.7 0 0 0 14 21 V21.3 A2 2 0 1 1 10 21.3 V21 " +
            "A1.7 1.7 0 0 0 9 19.4 A1.7 1.7 0 0 0 7.1 19.7 L7 19.8 A2 2 0 1 1 4.2 17 " +
            "L4.3 16.9 A1.7 1.7 0 0 0 4.6 15 A1.7 1.7 0 0 0 3 14 H2.7 A2 2 0 1 1 2.7 10 " +
            "H3 A1.7 1.7 0 0 0 4.6 9 A1.7 1.7 0 0 0 4.3 7.1 L4.2 7 A2 2 0 1 1 7 4.2 " +
            "L7.1 4.3 A1.7 1.7 0 0 0 9 4.6 A1.7 1.7 0 0 0 10 3 V2.7 A2 2 0 1 1 14 2.7 " +
            "V3 A1.7 1.7 0 0 0 15 4.6 A1.7 1.7 0 0 0 16.9 4.3 L17 4.2 A2 2 0 1 1 19.8 7 " +
            "L19.7 7.1 A1.7 1.7 0 0 0 19.4 9 A1.7 1.7 0 0 0 21 10 H21.3 A2 2 0 1 1 21.3 14 " +
            "H21 A1.7 1.7 0 0 0 19.4 15 Z",
    )
    val Info = icon("HhInfo", "M12 22 A10 10 0 1 0 12 2 A10 10 0 1 0 12 22 M12 11 V17 M12 7.5 V8")

    val Back = icon("HhBack", "M20 12 H4 M11 5 L4 12 L11 19")
    val ChevronBackward = icon("HhChevronBackward", "M15 5 L8 12 L15 19")
    val ChevronForward = icon("HhChevronForward", "M9 5 L16 12 L9 19")
    val Close = icon("HhClose", "M5 5 L19 19 M19 5 L5 19")
    val Add = icon("HhAdd", "M12 5 V19 M5 12 H19")
    val Remove = icon("HhRemove", "M5 12 H19")
    val Ok = icon("HhOk", "M4 12.5 L9.5 18 L20 6")

    val GridView = icon("HhGridView", "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z")
    val Hide = icon("HhHide", "M3 3 L21 21 M10.6 10.6 A2 2 0 0 0 13.4 13.4 M6.2 6.7 C4.3 8.1 3 10 3 12 C3 16 7 19.5 12 19.5 C13.8 19.5 15.4 19.1 16.8 18.4 M9.9 5 C10.6 4.8 11.3 4.8 12 4.8 C17 4.8 21 8.3 21 12 C21 13.4 20.5 14.7 19.7 15.8")
    val Show = icon("HhShow", "M2 12 C2 8 6 4.8 12 4.8 C18 4.8 22 8 22 12 C22 16 18 19.2 12 19.2 C6 19.2 2 16 2 12 Z M12 15 A3 3 0 1 0 12 9 A3 3 0 1 0 12 15 Z")
    val Lock = icon("HhLock", "M5 11 H19 V20 H5 Z M8 11 V7 A4 4 0 0 1 16 7 V11")
    val Unlock = icon("HhUnlock", "M5 11 H19 V20 H5 Z M8 11 V7 A4 4 0 0 1 16 7")
    val MicSlash = icon("HhMicSlash", "M3 3 L21 21 M9 9 V5 A3 3 0 0 1 15 5 V11 A3 3 0 0 1 14.8 12 M12 17 A5 5 0 0 0 17 12 M12 17 A5 5 0 0 1 7 12 M12 17 V21 M8 21 H16")
    val Music = icon("HhMusic", "M9 18 V5 L19 3 V16 M9 18 A3 3 0 1 1 3 18 A3 3 0 1 1 9 18 Z M19 16 A3 3 0 1 1 13 16 A3 3 0 1 1 19 16 Z")
    val Play = icon("HhPlay", "M7 4 L20 12 L7 20 Z")
    val Pause = icon("HhPause", "M6 4 V20 M18 4 V20")
    val Playlist = icon("HhPlaylist", "M4 6 H16 M4 11 H16 M4 16 H11 M19 12 L19 20 M19 20 L16 17 M19 20 L22 17")
    val Refresh = icon("HhRefresh", "M20 11 A8 8 0 1 0 18 16.5 M20 4 V11 H13")
    val VolumeUp = icon("HhVolumeUp", "M4 9 H8 L13 5 V19 L8 15 H4 Z M16.5 9 A4 4 0 0 1 16.5 15 M19 6.5 A7.5 7.5 0 0 1 19 17.5")
    val VolumeOff = icon("HhVolumeOff", "M4 9 H8 L13 5 V19 L8 15 H4 Z M16 9 L22 15 M22 9 L16 15")
}
