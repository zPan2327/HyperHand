package io.github.zpan2327.hyperhand

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameMillis
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * 「关于」页 —— 复刻 `AboutPage.java` 的三层结构：
 *
 * ```
 * ① 全屏流动渐变背景（最底）
 * ② 滚动内容：hero 占位 → 开发者卡 → 项目卡 → foot → 补白
 * ③ 固定 hero（logo + 字标 + 版本号，随滚动淡出）
 * ```
 *
 * ## 与旧实现的差异（两处，已确认）
 *
 * 1. **背景走的是 `MiuixBg` 的 fallback 算法**，不是它的 AGSL 主路径。
 *    原版 API 33+ 用 `RuntimeShader`（噪声 + 去饱和），低版本才退回「4 层径向渐变」。
 *    这里用 Compose 的 `Brush.radialGradient` 复刻 fallback —— 色点、色组、周期、
 *    漂移量全部照抄（`POINTS` / `LIGHT_C*` / `period=5s` / `pointOffset=0.2`），
 *    观感接近，但缺少 AGSL 那层颗粒与去饱和。
 * 2. **hero 没有玻璃透色**：原版 logo 与字标用 `RenderNode` + `RenderEffect` 逐帧把
 *    背后的渐变录进来做模糊调色（`GlassNode`），所以颜色会跟着背景流动。这里是纯色。
 *
 * 两处都记在 docs/UI_AUDIT.md 的待补清单里。
 */
@Composable
fun AboutScreen(
    statusInsetPx: Int,
    bottomInsetPx: Int,
    onOpenCredits: () -> Unit,
) {
    val colors = hyperColors
    val context = LocalContext.current
    val density = LocalDensity.current
    val scroll = rememberScrollState()

    val statusInset = with(density) { statusInsetPx.toDp() }
    // 顶距照抄旧 applyHeroTop()：padding(top = statusInset + 144dp)。
    // 144 = 状态栏 52 + HERO_EXTRA_TOP 40 + 留白 52（SonyPods 的式子），
    // 少算这一段 hero 会整体上移、整页观感都会偏。
    val heroTop = statusInset + 144.dp
    val heroContent = heroTop + 88.dp + 12.dp + 52.dp + 5.dp + 22.dp
    // 占位高度 = hero 高度 + 126dp 余量（旧 computeBudget 的 budget 定义：
    // heroLayer.bottom - colTop + 126dp）。滚满这段，背景与 hero 正好全部淡出。
    val heroBudget = heroContent + 126.dp
    val heroBudgetPx = with(density) { heroBudget.toPx() }
    val progress by remember {
        derivedStateOf { (scroll.value / heroBudgetPx).coerceIn(0f, 1f) }
    }

    val collapse by remember {
        derivedStateOf {
            val headerPx = with(density) { HyperDimens.headerBlock.toPx() }
            (scroll.value / headerPx).coerceIn(0f, 1f)
        }
    }

    val bottomPad = with(density) { bottomInsetPx.toDp() } + 106.dp
    // 组合期取一次：onClick 是普通 lambda，里面不能调 @Composable。
    val usageUrl = usageUrl()

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        // ① 流动渐变（随滚动一起淡出，淡完露出下面的页面底色 —— 底栏采样要有颜色）。
        MiuixWashBackground(
            night = colors.night,
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = (1f - progress * 1.15f).coerceIn(0f, 1f) },
        )

        // ② 滚动内容
        HyperPage(
            scrollState = scroll,
            background = Color.Transparent,
            contentPadding = PaddingValues(bottom = bottomPad),
        ) {
            Spacer(Modifier.height(heroBudget))

            // ---------------------------------------------------------- 开发者
            HyperSectionTitle(stringResource(R.string.about_001))
            HyperCard(glass = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .hyperPressable(onClick = {
                            openUrl(context, AboutLinks.AUTHOR)
                        })
                        .padding(horizontal = HyperDimens.rowPadH, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    AppIconImage(56.dp)
                    Column(Modifier.padding(start = 14.dp).weight(1f)) {
                        HyperTextLabel(
                            text = stringResource(R.string.about_002),
                            color = colors.title,
                            size = HyperText.hero,
                            weight = HyperWeight.medium,
                            lineHeight = 26.sp,
                        )
                        HyperTextLabel(
                            text = "@zPan2327",
                            color = colors.summary,
                            size = HyperText.sum,
                            lineHeight = 19.sp,
                            modifier = Modifier.padding(top = 1.dp),
                        )
                    }
                    // SonyPods DeveloperCard 用的是 32sp 的「›」，不是小箭头图标。
                    HyperTextLabel(
                        text = "›",
                        color = colors.chevron,
                        size = 32.sp,
                        lineHeight = 36.sp,
                    )
                }
            }

            HyperCardGap()

            // ---------------------------------------------------------- 项目
            HyperCard(glass = true) {
                HyperNavRow(
                    title = stringResource(R.string.about_003),
                    summary = stringResource(R.string.about_004),
                    endText = "GitHub",
                    onClick = { openUrl(context, AboutLinks.REPO) },
                )
                HyperNavRow(
                    title = stringResource(R.string.about_005),
                    summary = stringResource(R.string.about_006),
                    onClick = onOpenCredits,
                )
                HyperNavRow(
                    title = stringResource(R.string.about_008),
                    summary = stringResource(R.string.about_009),
                    endText = "GitHub",
                    onClick = { openUrl(context, usageUrl) },
                )
                HyperNavRow(
                    title = stringResource(R.string.about_011),
                    summary = stringResource(R.string.about_license_link),
                    endText = "GitHub",
                    onClick = { openUrl(context, AboutLinks.LICENSE) },
                )
            }

            HyperTextLabel(
                text = "HyperHand · MIT License",
                color = colors.section,
                size = HyperText.cap,
                lineHeight = 17.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 24.dp),
            )

            // 尾部补白：让可滚动距离至少等于 hero 预算，否则滚到底背景也淡不干净。
            Spacer(Modifier.height(200.dp))
        }

        // ③ 固定 hero（盖在内容上，随滚动整体淡出）
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = heroTop)
                .graphicsLayer { alpha = (1f - progress * 1.6f).coerceIn(0f, 1f) },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            AppIconImage(88.dp)
            HyperTextLabel(
                text = "HyperHand",
                color = colors.title,
                size = 40.sp,
                weight = HyperWeight.extraBold,
                lineHeight = 48.sp,
                modifier = Modifier.padding(top = 12.dp),
            )
            HyperTextLabel(
                text = versionLabel(context),
                color = colors.summary,
                size = HyperText.sum,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 5.dp),
            )
        }

        CollapsingTopBar(
            title = stringResource(R.string.main_003),
            subtitle = "",
            collapse = collapse,
            statusInsetPx = statusInsetPx,
            // 关于页自带整屏渐变：顶栏不吃 8% 的快速斜坡，滚到底才化底色，
            // 否则那条实色会把渐变切出一条硬边（旧 TopBar 的 plain 语义）。
            showLarge = false,
            plain = true,
        )
    }
}

// ---------------------------------------------------------------- 背景

/** 与 `AboutPage` 里的常量同源。 */
private object AboutLinks {
    const val REPO = "https://github.com/zPan2327/HyperHand"
    const val USAGE_ZH = "$REPO/blob/main/docs/USAGE.md"
    const val USAGE_EN = "$REPO/blob/main/docs/USAGE_EN.md"
    const val LICENSE = "$REPO/blob/main/LICENSE"
    const val AUTHOR = "https://github.com/zPan2327"
}

@Composable
private fun usageUrl(): String {
    val context = LocalContext.current
    // 繁體也用中文版（简体标题读得懂），与旧 usageUrl() 的判断一致。
    return if (Lang.currentIndex(context) == 2) AboutLinks.USAGE_EN else AboutLinks.USAGE_ZH
}

private fun openUrl(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (t: Throwable) {
        // 没有浏览器时静默失败（旧实现同样只 catch）。
    }
}

private fun versionLabel(context: android.content.Context): String = try {
    val pkg = context.packageManager.getPackageInfo(context.packageName, 0)
    "${pkg.versionName}(${pkg.longVersionCode})"
} catch (t: Throwable) {
    "3.0.0(30000)"
}

/**
 * OS3 流动背景 —— `MiuixBg.drawFallback()` 的 Compose 版：4 层径向渐变，
 * 色组每 5 秒（深色 8 秒）在 `c1 → c2 → c3 → c1` 之间插值，色点做 sin/cos 漂移。
 *
 * 色值全部来自 `MiuixBg` 的 `LIGHT_C*` / `DARK_C*`（每个含 4 个 RGBA），未做改动。
 */
@Composable
private fun MiuixWashBackground(night: Boolean, modifier: Modifier = Modifier) {
    val groups = if (night) DARK_GROUPS else LIGHT_GROUPS
    val period = if (night) 8f else 5f
    val pointOffset = if (night) 0.4f else 0.2f

    var time by remember { mutableStateOf(0f) }
    // 逐帧推进：与旧实现一样由背景动画驱动，不节流（120Hz 下就是 120fps）。
    androidx.compose.runtime.LaunchedEffect(Unit) {
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { now ->
                time = (now - start) / 1000f
            }
        }
    }

    Canvas(modifier) {
        val stage = (time / period) % 4f
        val base = stage.toInt()
        val frac = stage - base
        val from = groups[base % 4]
        val to = groups[(base + 1) % 4]
        val radius = max(size.width, size.height)

        for (i in 0 until 4) {
            val sx = POINTS[i * 2]
            val sy = POINTS[i * 2 + 1]
            val ax = sx + sin(time + sy) * pointOffset
            val ay = sy + cos(time + ax) * pointOffset

            val r = from[i * 4] + (to[i * 4] - from[i * 4]) * frac
            val g = from[i * 4 + 1] + (to[i * 4 + 1] - from[i * 4 + 1]) * frac
            val b = from[i * 4 + 2] + (to[i * 4 + 2] - from[i * 4 + 2]) * frac
            val a = from[i * 4 + 3] + (to[i * 4 + 3] - from[i * 4 + 3]) * frac
            val col = Color(r, g, b, a)

            drawRect(
                brush = Brush.radialGradient(
                    colors = listOf(col, col.copy(alpha = 0f)),
                    center = Offset(ax * size.width, ay * size.height),
                    radius = radius,
                ),
            )
        }
    }
}

/** 4 个色点的归一化位置（左上 / 右上 / 右下 / 左下）。 */
private val POINTS = floatArrayOf(0.8f, 0.2f, 0.8f, 0.9f, 0.2f, 0.9f, 0.2f, 0.2f)

private val LIGHT_GROUPS: List<FloatArray> = listOf(
    floatArrayOf(1.0f, 0.9f, 0.94f, 1f, 1.0f, 0.84f, 0.89f, 1f, 0.97f, 0.73f, 0.82f, 1f, 0.64f, 0.65f, 0.98f, 1f),
    floatArrayOf(0.58f, 0.74f, 1.0f, 1f, 1.0f, 0.9f, 0.93f, 1f, 0.74f, 0.76f, 1.0f, 1f, 0.97f, 0.77f, 0.84f, 1f),
    floatArrayOf(0.98f, 0.86f, 0.9f, 1f, 0.6f, 0.73f, 0.98f, 1f, 0.92f, 0.93f, 1.0f, 1f, 0.56f, 0.69f, 1.0f, 1f),
)

private val DARK_GROUPS: List<FloatArray> = listOf(
    floatArrayOf(0.2f, 0.06f, 0.88f, 0.4f, 0.3f, 0.14f, 0.55f, 0.5f, 0.0f, 0.64f, 0.96f, 0.5f, 0.11f, 0.16f, 0.83f, 0.4f),
    floatArrayOf(0.07f, 0.15f, 0.79f, 0.5f, 0.62f, 0.21f, 0.67f, 0.5f, 0.06f, 0.25f, 0.84f, 0.5f, 0.0f, 0.2f, 0.78f, 0.5f),
    floatArrayOf(0.58f, 0.3f, 0.74f, 0.4f, 0.27f, 0.18f, 0.6f, 0.5f, 0.66f, 0.26f, 0.62f, 0.5f, 0.12f, 0.16f, 0.7f, 0.6f),
)

/**
 * 应用图标。
 *
 * `painterResource` 不支持 adaptive icon（`mipmap-anydpi-v26/ic_launcher.xml`），
 * 会抛 `Only VectorDrawables and rasterized asset types are supported`。
 * 这里把 Drawable 直接画进 Bitmap —— 自适应图标的图层与前景都能正确合成。
 */
@Composable
private fun AppIconImage(size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val px = with(density) { size.roundToPx() }
    val bitmap = remember(px) {
        runCatching {
            val d = context.getDrawable(R.mipmap.ic_launcher) ?: return@runCatching null
            val bmp = android.graphics.Bitmap.createBitmap(
                px, px, android.graphics.Bitmap.Config.ARGB_8888,
            )
            val canvas = android.graphics.Canvas(bmp)
            d.setBounds(0, 0, px, px)
            d.draw(canvas)
            bmp
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = null,
            modifier = modifier.size(size),
        )
    }
}
