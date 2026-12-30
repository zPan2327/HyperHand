package io.github.zpan2327.hyperhand

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.hapticfeedback.HapticFeedback
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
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
import io.github.zpan2327.hyperhand.theme.ThemePrefs
import io.github.zpan2327.hyperhand.theme.drawHyperAurora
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
fun hyperColors(
    context: Context,
    night: Boolean = Theme.isNight(context),
    pureBlack: Boolean = false,
): HyperColors {
    val p = Theme.colors(context, night)
    val pure = night && pureBlack
    return HyperColors(
        night = p.night,
        bg = if (pure) Color(0xFF000000) else Color(p.bg),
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
        barBg = if (pure) Color(0xE6000000) else Color(p.barBg),
        barLine = Color(p.barLine),
    )
}

val LocalHyperColors = staticCompositionLocalOf<HyperColors> {
    error("HyperColors 未提供：界面需要包在 HyperTheme { } 里")
}

/** 当前页面的 LayerBackdrop：给 GlassTopAppBar / GlassDialog / GlassDropdown 等 OS4 Glass 组件采样。 */
val LocalHyperBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** 当前主题状态：颜色模式（[ThemePrefs.COLOR_*]）、导航样式、预测性返回与横移返回开关。 */
data class HyperThemeState(
    val colorMode: Int = ThemePrefs.COLOR_SYSTEM,
    val navStyle: Int = ThemePrefs.NAV_DEFAULT,
    val predictiveBack: Boolean = true,
    val swipeBack: Boolean = true,
    val pureBlack: Boolean = false,
)

/** 主题切换回调：写入 [ThemePrefs] 并立即驱动整个界面重组。 */
data class HyperThemeCallbacks(
    val setColorMode: (Int) -> Unit,
    val setNavStyle: (Int) -> Unit,
    val setPredictiveBack: (Boolean) -> Unit,
    val setSwipeBack: (Boolean) -> Unit,
    val setPureBlack: (Boolean) -> Unit = {},
)

/**
 * 把 Compose / miuix 组件内部的触感反馈（如 [top.yukonga.miuix.kmp.basic.NumberPicker] 的
 * 逐项滚动、下拉展开）统一映射到澎湃 OS 触感引擎，替代系统默认的 `View.performHapticFeedback`。
 */
private class HyperHapticFeedback(private val haptics: Haptics) : HapticFeedback {
    override fun performHapticFeedback(hapticFeedbackType: HapticFeedbackType) {
        when (hapticFeedbackType) {
            HapticFeedbackType.LongPress -> haptics.click()
            HapticFeedbackType.TextHandleMove -> haptics.step()
            else -> haptics.tick()
        }
    }
}

/**
 * 危险操作文字色（恢复默认参数等）—— 取 SonyPods 的警示红 `Color(0xFFFF5A52)`，
 * 与概览页「未启用」状态同色，在浅色 / 深色背景上都清晰可读。
 */
val HyperDanger: Color = Color(0xFFFF5A52)

val LocalHyperThemeState = staticCompositionLocalOf { HyperThemeState() }

val LocalHyperThemeCallbacks = staticCompositionLocalOf<HyperThemeCallbacks> {
    error("HyperThemeCallbacks 未提供：界面需要包在 HyperTheme { } 里")
}

/** 取当前主题色，写法同 MiuixTheme.colorScheme。 */
val hyperColors: HyperColors
    @Composable @ReadOnlyComposable
    get() = LocalHyperColors.current

/**
 * 页面环境背景：
 * - 「流光溢彩」模式铺彩色纵向渐变 + 几团低饱和径向色晕（3.5.2 的彩色玻璃背景）；
 * - 浅色 / 深色 / 跟随系统模式统一使用 [HyperColors.bg] 纯色。
 */
@Composable
fun Modifier.hyperGlassBackground(): Modifier {
    val colors = hyperColors
    if (LocalHyperThemeState.current.colorMode != ThemePrefs.COLOR_AURORA) {
        return background(colors.bg)
    }
    val night = colors.night
    return drawBehind { drawHyperAurora(night) }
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
 * - 提供 [HyperColors]、[HyperThemeState]（颜色模式 / 导航样式）与 [HyperThemeCallbacks]；
 * - 浅色 / 深色模式覆盖系统 uiMode，跟随系统与流光溢彩跟随系统；
 * - 再套一层 [MiuixTheme]：miuix 的 Glass 组件与弹窗需要它提供 colorScheme 与 textStyles，
 *   这里按同一个 night 驱动 ThemeController，保证两套主题始终同步。
 */
@Composable
fun HyperTheme(
    withMiuix: Boolean = true,
    content: @Composable () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    var colorMode by remember { mutableIntStateOf(ThemePrefs.colorMode(context)) }
    var navStyle by remember { mutableIntStateOf(ThemePrefs.navStyle(context)) }
    var predictiveBack by remember { mutableStateOf(ThemePrefs.predictiveBack(context)) }
    var swipeBack by remember { mutableStateOf(ThemePrefs.swipeBack(context)) }
    var pureBlack by remember { mutableStateOf(ThemePrefs.pureBlack(context)) }
    val night = remember(configuration.uiMode, colorMode) {
        ThemePrefs.isNight(context, colorMode)
    }
    val colors = remember(night, pureBlack) { hyperColors(context, night, pureBlack) }
    val hapticFeedback = remember(context) { HyperHapticFeedback(Haptics.get(context)) }
    val callbacks = remember(context) {
        HyperThemeCallbacks(
            setColorMode = { mode ->
                HyperLog.i("Theme", "setColorMode($colorMode -> $mode)")
                ThemePrefs.setColorMode(context, mode)
                colorMode = mode
            },
            setNavStyle = { style ->
                HyperLog.i("Theme", "setNavStyle($navStyle -> $style)")
                ThemePrefs.setNavStyle(context, style)
                navStyle = style
            },
            setPredictiveBack = { enabled ->
                ThemePrefs.setPredictiveBack(context, enabled)
                predictiveBack = enabled
            },
            setSwipeBack = { enabled ->
                ThemePrefs.setSwipeBack(context, enabled)
                swipeBack = enabled
            },
            setPureBlack = { enabled ->
                HyperLog.i("Theme", "setPureBlack($pureBlack -> $enabled)")
                ThemePrefs.setPureBlack(context, enabled)
                pureBlack = enabled
            },
        )
    }

    val body: @Composable () -> Unit = {
        CompositionLocalProvider(
            LocalHyperColors provides colors,
            LocalHyperThemeState provides HyperThemeState(colorMode, navStyle, predictiveBack, swipeBack, pureBlack),
            io.github.zpan2327.hyperhand.theme.LocalPureBlack provides pureBlack,
            LocalHyperThemeCallbacks provides callbacks,
            LocalHapticFeedback provides hapticFeedback,
            // :glass 模块的按键映射 / 引用页读取同一份颜色模式来绘制纯色 / 流光溢彩背景。
            io.github.zpan2327.hyperhand.theme.LocalSkColorMode provides colorMode,
            content = content,
        )
    }

    if (withMiuix) {
        // 0.9.5 起用 ThemeController 驱动 MiuixTheme，Glass 组件的深浅色/材质才能同步。
        val controller = remember(night) {
            ThemeController(if (night) ColorSchemeMode.Dark else ColorSchemeMode.Light)
        }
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
