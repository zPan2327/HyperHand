package io.github.zpan2327.hyperhand

import android.content.Context
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController
import top.yukonga.miuix.kmp.theme.darkColorScheme
import top.yukonga.miuix.kmp.theme.lightColorScheme
import kotlin.math.max
import kotlin.math.min

/**
 * Compose 侧的视觉 token 层 —— 与 [Theme] 一一对应，**值全部从 [Theme.colors] 读取**，
 * 不在 Kotlin 里另抄一份色值。
 *
 * 这样做的目的很实际：迁移期两套界面并存，颜色只有一处真源；等 Java 侧删掉之后，
 * 把 [hyperColors] 里的取值改成常量即可，其余代码不用动。
 */
@Immutable
class HyperColors(
    val night: Boolean,
    // 基础层
    val bg: Color,
    val card: Color,
    val cardGlass: Color,
    val cardHigh: Color,
    val title: Color,
    val summary: Color,
    val section: Color,
    val divider: Color,
    val outline: Color,
    val chevron: Color,
    // 强调
    val primary: Color,
    val onPrimary: Color,
    val primarySoft: Color,
    val onPrimarySoft: Color,
    // 次级
    val fill: Color,
    val onFill: Color,
    val secondary: Color,
    // 状态
    val successBg: Color,
    val onSuccess: Color,
    val success: Color,
    val warnBg: Color,
    val onWarn: Color,
    // 玻璃
    val glassTint: Color,
    val glassPill: Color,
    val glassBorder: Color,
    val glassShadow: Color,
    // 顶栏
    val barBg: Color,
    val barLine: Color,
)

/**
 * 直接从 [Theme.colors] 换算，`Theme.Colors` 与 `Theme` 都是包内可见，
 * Kotlin 同包可直接读，不需要把 Java 侧的类改成 public。
 */
fun hyperColors(context: Context): HyperColors {
    val p = Theme.colors(context)
    return HyperColors(
        night = p.night,
        bg = Color(p.bg),
        card = Color(p.card),
        cardGlass = Color(p.cardGlass),
        cardHigh = Color(p.cardHigh),
        title = Color(p.title),
        summary = Color(p.summary),
        section = Color(p.section),
        divider = Color(p.divider),
        outline = Color(p.outline),
        chevron = Color(p.chevron),
        primary = Color(p.primary),
        onPrimary = Color(p.onPrimary),
        primarySoft = Color(p.primarySoft),
        onPrimarySoft = Color(p.onPrimarySoft),
        fill = Color(p.fill),
        onFill = Color(p.onFill),
        secondary = Color(p.secondary),
        successBg = Color(p.successBg),
        onSuccess = Color(p.onSuccess),
        success = Color(p.success),
        warnBg = Color(p.warnBg),
        onWarn = Color(p.onWarn),
        glassTint = Color(p.glassTint),
        glassPill = Color(p.glassPill),
        glassBorder = Color(p.glassBorder),
        glassShadow = Color(p.glassShadow),
        barBg = Color(p.barBg),
        barLine = Color(p.barLine),
    )
}

val LocalHyperColors = staticCompositionLocalOf<HyperColors> {
    error("HyperColors 未提供：界面需要包在 HyperTheme { } 里")
}

/** 当前页面的 LayerBackdrop：给 GlassTopAppBar / GlassDialog / GlassDropdown 等 OS4 Glass 组件采样。 */
val LocalHyperBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** 取当前主题色，写法同 MiuixTheme.colorScheme。 */
val hyperColors: HyperColors
    @Composable @ReadOnlyComposable
    get() = LocalHyperColors.current

/**
 * OS4 风格的环境背景：柔和的纵向渐变 + 几团低饱和径向色晕。
 * 平铺纯色无法体现玻璃材质的折射/模糊层次，这里给页面和 Glass 组件提供一点可采样的底色变化。
 */
@Composable
fun Modifier.hyperGlassBackground(): Modifier {
    val night = hyperColors.night
    val top = if (night) Color(0xFF0E1014) else Color(0xFFF7F8FC)
    val mid = if (night) Color(0xFF141923) else Color(0xFFEEF2F9)
    val bottom = if (night) Color(0xFF0B0D12) else Color(0xFFE7EDF7)
    val glowA = if (night) Color(0xFF27408B) else Color(0xFF9FC5FF)
    val glowB = if (night) Color(0xFF0F6B63) else Color(0xFFBFE9FF)
    val glowC = if (night) Color(0xFF3B2F7A) else Color(0xFFD9CCFF)
    return drawBehind {
        drawRect(Brush.verticalGradient(listOf(top, mid, bottom)))
        val w = size.width
        val h = size.height
        fun glow(center: Offset, radius: Float, color: Color, alpha: Float) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(color.copy(alpha = alpha), Color.Transparent),
                    center = center,
                    radius = radius,
                ),
                radius = radius,
                center = center,
            )
        }
        glow(Offset(w * 0.86f, h * 0.10f), w * 0.95f, glowA, if (night) 0.30f else 0.42f)
        glow(Offset(w * 0.08f, h * 0.72f), w * 1.05f, glowC, if (night) 0.22f else 0.40f)
        glow(Offset(w * 0.92f, h * 0.92f), w * 0.90f, glowB, if (night) 0.20f else 0.32f)
    }
}

/**
 * 尺寸 token。数值与 [Theme] 的常量逐条相同，改一处必须同改另一处（迁移期两边都要能跑）。
 */
object HyperDimens {
    /** 页边距（SonyPods LazyColumn contentPadding）。 */
    val page = 12.dp

    /** 卡片间距。 */
    val cardGap = 12.dp

    /** CardDefaults.CornerRadius。 */
    val cardRadius = 16.dp

    /** BasicComponent minHeight。 */
    val rowMinH = 56.dp

    /** BasicComponentDefaults.InsideMargin。 */
    val rowPadH = 16.dp

    /** 行内上下各 10dp（原 rowShell 的 vertical padding）。 */
    val rowPadV = 10.dp

    /** TopAppBarDefaults.TitlePadding。 */
    val titlePad = 26.dp

    /** TopAppBarDefaults.CollapsedHeight。 */
    val barH = 52.dp

    /** 折叠大标题块高度：大标题 32sp + 副标题 14sp + 底部留白。 */
    val headerBlock = 76.dp

    /** 宽屏限宽，超过 600dp 窗口时内容最多 560dp。 */
    val contentMaxWidth = 560.dp

    /** 行尾箭头 ArrowRight 的尺寸。 */
    val chevronSize = 14.dp

    /** MIUIX ArrowUpDown（选择类行）的尺寸，非正方形。 */
    val dropdownArrowW = 10.dp
    val dropdownArrowH = 16.dp
}

/**
 * 字号 token，逐条对应 miuix `TextStyles.kt`（与 [Theme] 的 `T_*` 同值）。
 */
object HyperText {
    /** title1：折叠大标题。 */
    val display = 32.sp

    /** title2。 */
    val title = 24.sp

    /** title3：折叠后的小标题（Medium）。 */
    val hero = 20.sp

    /** 概览数值大字。 */
    val stat = 24.sp

    /** headline1 / main：行标题（Medium）。 */
    val row = 17.sp

    /** body1。 */
    val body = 16.sp

    /** body2：摘要 / 行尾值。 */
    val sum = 14.sp

    /** subtitle：SmallTitle 分组标题（Bold）。 */
    val section = 14.sp

    /** footnote1。 */
    val cap = 13.sp

    /** footnote2：底栏 tab。 */
    val tab = 11.sp
}

/**
 * 行高 token。
 *
 * 原生侧是 `TextView` + `includeFontPadding=false`，摘要再叠加
 * `setLineSpacing(extra = 2dp, mult = 1f)`。Compose 的 `Text` 必须显式给 lineHeight，
 * 否则单行没问题、多行摘要会差 1~2dp（累积可见）。
 *
 * 取值 = 字号 × 1.17（Roboto / MiSans 的自然行高比）+ 额外行距。
 */
object HyperLineHeight {
    val text16 = 19.sp          // 16sp × 1.17
    val summary = 18.5.sp       // 14sp × 1.17 + 2dp 行距
    val summaryLoose = 20.5.sp  // Ui.block：14sp + 4dp 行距
    val row = 21.sp             // 17sp × 1.17
    val section = 18.sp         // 14sp × 1.17
}

/**
 * miuix squircle（连续曲率圆角）—— 逐行移植自 `Squircle.java`（其本身移植自
 * miuix `SquirclePath.kt`）。
 *
 * **不能用 `RoundedCornerShape` 代替**：后者角落是 1/4 圆弧（曲率突变），这里用两段三次
 * 贝塞尔拼超椭圆、曲率连续（G2）。16dp 以上的大圆角（卡片 / 对话框 / 按钮）肉眼可辨。
 */
class SquircleShape(
    private val radius: Dp,
    /** 角块相对半径的倍率，miuix SquircleDefaults.Extension。 */
    private val extension: Float = 1.1f,
) : Shape {

    override fun createOutline(
        size: Size,
        layoutDirection: LayoutDirection,
        density: Density,
    ): Outline {
        val r = with(density) { radius.toPx() }
        if (size.width <= 0f || size.height <= 0f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        }
        val halfMin = min(size.width, size.height) * 0.5f
        val tile = min(max(0f, r) * extension, halfMin)
        if (tile <= 0f) {
            return Outline.Rectangle(androidx.compose.ui.geometry.Rect(Offset.Zero, size))
        }
        // SQUIRCLE_CONTROL = 0.643：贝塞尔控制柄比例。
        val handle = tile * (1f - 0.643f)
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(tile, 0f)
            lineTo(w - tile, 0f)
            cubicTo(w - handle, 0f, w, handle, w, tile)
            lineTo(w, h - tile)
            cubicTo(w, h - handle, w - handle, h, w - tile, h)
            lineTo(tile, h)
            cubicTo(handle, h, 0f, h - handle, 0f, h - tile)
            lineTo(0f, tile)
            cubicTo(0f, handle, handle, 0f, tile, 0f)
            close()
        }
        return Outline.Generic(path)
    }
}

/** 常用半径的 squircle，避免每帧重新分配 Shape。 */
object HyperShapes {
    val card: Shape by lazy { SquircleShape(HyperDimens.cardRadius) }
    val button: Shape by lazy { SquircleShape(16.dp) }
    val pill: Shape by lazy { SquircleShape(999.dp) }
}

/** 页面左右边距：12dp 起，宽屏（>600dp）时内容以 560dp 居中，与原 `Ui.pagePad` 一致。 */
@Composable
fun hyperPagePadding(): Dp {
    val widthDp = LocalConfiguration.current.screenWidthDp
    val extra = max(0f, (widthDp - 560) / 2f)
    return HyperDimens.page + extra.dp
}

/** 行尾值 / 选项文本的宽度上限：屏宽的 42%（原 `setMaxWidth(screenWidth * 0.42f)`）。 */
@Composable
fun hyperValueMaxWidth(): Dp {
    return (LocalConfiguration.current.screenWidthDp * 0.42f).dp
}

/**
 * 主题入口。
 *
 * - 提供 [HyperColors]（值来自 [Theme.colors]，浅/深色跟随系统）；
 * - 再套一层 [MiuixTheme]：后续设置页要用 miuix 的 `OverlayDropdownPopup` /
 *   `NumberPicker` / `OverlayDialog`，它们需要 MiuixTheme 提供 colorScheme 与 textStyles。
 *   这两套主题互不干扰：自绘组件只读 HyperColors，miuix 组件只读 MiuixTheme。
 */
@Composable
fun HyperTheme(
    withMiuix: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val colors = remember(configuration.uiMode) { hyperColors(context) }

    val body: @Composable () -> Unit = {
        CompositionLocalProvider(LocalHyperColors provides colors, content = content)
    }

    if (withMiuix) {
        // 0.9.5 起用 ThemeController 驱动 MiuixTheme，Glass 组件的深浅色/材质才能同步。
        val controller = remember { ThemeController(ColorSchemeMode.System) }
        MiuixTheme(
            controller = controller,
            content = body,
        )
    } else {
        body()
    }
}

/** 把 Compose 的 FontWeight 与原生侧的 Typeface 对应起来，方便逐条核对。 */
object HyperWeight {
    /** sans-serif。 */
    val regular = FontWeight.Normal

    /** sans-serif-medium（500）：行标题、小标题。 */
    val medium = FontWeight.Medium

    /** sans-serif:600：数值大字、状态卡标题。 */
    val semiBold = FontWeight.SemiBold

    /** sans-serif:700：SmallTitle 分组标题。 */
    val bold = FontWeight.Bold

    /** sans-serif:800：关于页 HyperHand 字标。 */
    val extraBold = FontWeight.ExtraBold
}

/** `Theme.alpha()` 的等价物：只改 alpha，不动 RGB。 */
fun Color.withAlpha(a: Float): Color = copy(alpha = (this.alpha * a).coerceIn(0f, 1f))

/** 供 `TextStyle` 里统一用的行高换算，避免各处手写 sp 字面量。 */
fun lineHeightOf(fontSize: TextUnit, extra: TextUnit = 0.sp): TextUnit =
    (fontSize.value * 1.17f + extra.value).sp
