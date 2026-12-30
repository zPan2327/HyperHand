package io.github.zpan2327.hyperhand.theme

import android.content.Context
import android.content.res.Configuration
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.theme.ColorSchemeMode
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.ThemeController

/**
 * 主题偏好持久化：颜色模式 + 导航样式。
 *
 * 放在 `:glass` 模块，供 `:module`（主界面）与 `:glass`（引用页 / 按键映射各页）共同读取，
 * 保证所有页面看到的是同一套主题设置。
 *
 * 独立 SharedPreferences（不塞进 Cfg 的 Settings.Global）：这两项只影响本 App 界面，
 * 不需要跨进程同步给 SystemUI / 桌面模块，也不该被「恢复默认参数」清掉。
 */
object ThemePrefs {
    private const val NAME = "hyperhand_theme"
    private const val K_COLOR_MODE = "color_mode"
    private const val K_NAV_STYLE = "nav_style"
    private const val K_PREDICTIVE_BACK = "predictive_back"
    private const val K_SWIPE_BACK = "swipe_back"
    private const val K_PURE_BLACK = "pure_black"

    /** 浅色模式：强制浅色 + 纯色背景。 */
    const val COLOR_LIGHT = 0

    /** 深色模式：强制深色 + 纯色背景。 */
    const val COLOR_DARK = 1

    /** 跟随系统：深浅色跟随系统 + 纯色背景。 */
    const val COLOR_SYSTEM = 2

    /** 流光溢彩：深浅色跟随系统 + 彩色渐变玻璃背景（3.5.2 的彩色背景）。 */
    const val COLOR_AURORA = 3

    /** IOS 导航样式：3.5.1 线上液态玻璃底栏。 */
    const val NAV_IOS = 0

    /** 默认导航样式：miuix OS4 Glass 底栏。 */
    const val NAV_DEFAULT = 1

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun colorMode(context: Context): Int =
        prefs(context).getInt(K_COLOR_MODE, COLOR_SYSTEM).coerceIn(COLOR_LIGHT, COLOR_AURORA)

    fun navStyle(context: Context): Int =
        prefs(context).getInt(K_NAV_STYLE, NAV_DEFAULT).coerceIn(NAV_IOS, NAV_DEFAULT)

    fun setColorMode(context: Context, mode: Int) {
        prefs(context).edit().putInt(K_COLOR_MODE, mode.coerceIn(COLOR_LIGHT, COLOR_AURORA)).apply()
    }

    fun setNavStyle(context: Context, style: Int) {
        prefs(context).edit().putInt(K_NAV_STYLE, style.coerceIn(NAV_IOS, NAV_DEFAULT)).apply()
    }

    /**
     * 预测性返回手势（Android 13+）：开启后系统在返回手势进行中就回调进度，页面可跟手预览；
     * 关闭则恢复为普通返回（松手才执行）。默认开启（targetSdk 35+ 的平台默认行为）。
     *
     * 该值最终写入 [android.content.pm.ApplicationInfo] 的隐藏开关
     * `setEnableOnBackInvokedCallback`，新创建的 Activity 才会读取，因此切换后需重建页面。
     */
    fun predictiveBack(context: Context): Boolean =
        prefs(context).getBoolean(K_PREDICTIVE_BACK, true)

    fun setPredictiveBack(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(K_PREDICTIVE_BACK, enabled).apply()
    }

    /**
     * 横移返回手势（从屏幕边缘向内横滑返回上一页）：控制 NavDisplay 的
     * `swipeDismiss`。默认开启；关闭后二级页面不再响应应用内的边缘横移返回，
     * 系统返回键 / 预测性返回不受影响。
     */
    fun swipeBack(context: Context): Boolean =
        prefs(context).getBoolean(K_SWIPE_BACK, true)

    fun setSwipeBack(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(K_SWIPE_BACK, enabled).apply()
    }

    /** 极黑模式：深色下所有页面背景使用纯黑 #000000；默认关闭（统一 miuix 灰黑 #242424）。 */
    fun pureBlack(context: Context): Boolean =
        prefs(context).getBoolean(K_PURE_BLACK, false)

    fun setPureBlack(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(K_PURE_BLACK, enabled).apply()
    }

    /** 流光溢彩跟随系统深浅色；浅色 / 深色强制覆盖。 */
    fun isNight(context: Context, mode: Int = colorMode(context)): Boolean = when (mode) {
        COLOR_LIGHT -> false
        COLOR_DARK -> true
        else -> {
            val uiMode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            uiMode == Configuration.UI_MODE_NIGHT_YES
        }
    }
}

/** 当前颜色模式（[ThemePrefs.COLOR_*]），供 glass 模块页面绘制背景与同步组件主题。 */
val LocalSkColorMode = staticCompositionLocalOf { ThemePrefs.COLOR_SYSTEM }

/** 极黑模式开关状态（响应式），由模块 / glass 主题入口共同提供。 */
val LocalPureBlack = staticCompositionLocalOf { false }

/** 按键映射 / 引用页的页面内容背板，供 GlassDialog 等玻璃弹层采样。 */
val LocalSkBackdrop = staticCompositionLocalOf<LayerBackdrop?> { null }

/**
 * glass 模块独立窗口（按键映射各页、引用页）的统一主题入口。
 *
 * 与 `:module` 的 `HyperTheme` 读取同一份 [ThemePrefs]，按颜色模式驱动 MiuixTheme 的
 * 深浅色，保证从主界面进入这些页面时主题一致。
 */
@Composable
fun HyperGlassTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val mode = remember(configuration.uiMode) { ThemePrefs.colorMode(context) }
    val night = remember(configuration.uiMode, mode) { ThemePrefs.isNight(context, mode) }
    val controller = remember(night) {
        ThemeController(if (night) ColorSchemeMode.Dark else ColorSchemeMode.Light)
    }
    CompositionLocalProvider(LocalSkColorMode provides mode, LocalPureBlack provides ThemePrefs.pureBlack(context)) {
        MiuixTheme(controller = controller, content = content)
    }
}

/**
 * glass 模块页面的不透明底色：
 * - 浅色模式取与主界面一致的 `#F7F7F7`（主界面 `HyperColors.bg` 同值）。Miuix 浅色
 *   `colorScheme.background` 是纯白 `#FFFFFF`，而默认 `GlassCard` 也是近纯白，两者叠在
 *   一起卡片会完全消失在背景里；换成浅灰底后卡片层次与主界面设置页一致。
 * - 深色模式默认沿用 Miuix 的灰黑 background（#242424），开启「极黑模式」后统一为纯黑 #000000。
 */
@Composable
fun hyperSkBackgroundColor(): Color {
    val base = MiuixTheme.colorScheme.background
    if (LocalSkColorMode.current == ThemePrefs.COLOR_AURORA) return base
    if (base.luminance() >= 0.5f) return Color(0xFFF7F7F7)
    // 深色统一：默认 miuix 灰黑（#242424），开启极黑模式后纯黑（#000000），与主界面完全一致。
    return if (LocalPureBlack.current) Color(0xFF000000) else base
}

/**
 * 页面环境背景：
 * - 颜色模式为「流光溢彩」时铺彩色纵向渐变 + 三团低饱和径向色晕；
 * - 其余模式统一使用 [hyperSkBackgroundColor] 纯色。
 */
@Composable
fun Modifier.hyperSkBackground(): Modifier {
    val mode = LocalSkColorMode.current
    val bg = MiuixTheme.colorScheme.background
    if (mode != ThemePrefs.COLOR_AURORA) return background(hyperSkBackgroundColor())
    val night = bg.luminance() < 0.5f
    return drawBehind { drawHyperAurora(night) }
}

/** 流光溢彩背景绘制（`HyperTheme.kt` 与 glass 模块共用同一套色值与色晕位置）。 */
fun DrawScope.drawHyperAurora(night: Boolean) {
    val top = if (night) Color(0xFF0E1014) else Color(0xFFF7F8FC)
    val mid = if (night) Color(0xFF141923) else Color(0xFFEEF2F9)
    val bottom = if (night) Color(0xFF0B0D12) else Color(0xFFE7EDF7)
    val glowA = if (night) Color(0xFF27408B) else Color(0xFF9FC5FF)
    val glowB = if (night) Color(0xFF0F6B63) else Color(0xFFBFE9FF)
    val glowC = if (night) Color(0xFF3B2F7A) else Color(0xFFD9CCFF)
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

/** 纯色 / 流光溢彩两种背景的整屏包装，供独立窗口页面使用。 */
@Composable
fun HyperGlassBackground(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().hyperSkBackground()) {
        content()
    }
}
