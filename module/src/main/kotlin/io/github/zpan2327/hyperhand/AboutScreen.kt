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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.size
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.runtime.Composable
import kotlinx.coroutines.delay
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurBlendMode
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.material.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.blur.textureBlur
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import top.yukonga.miuix.kmp.preference.ArrowPreference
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
    active: Boolean = true,
) {
    val colors = hyperColors
    val context = LocalContext.current
    val density = LocalDensity.current

    // 背景动画的时间源：只在 draw 阶段读，不触发重组（每帧写 state 的是同一个值）。
    // 只在「关于」页实际可见时逐帧推进；Pager 预加载相邻页时若也空转，会让整个 App
    // 静止时仍 120Hz 持续渲染（CPU 烧满、掉帧）。
    val washTime = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        val start = withFrameMillis { it }
        while (true) {
            withFrameMillis { washTime.floatValue = (it - start) / 1000f }
        }
    }

    // hero 的玻璃与顶栏模糊共用同一张背板：把「底色 + 流动渐变 + 滚动内容」一起录进来。
    // - hero 的 logo / 字标用 textureBlur + BlendMode.DstIn 采样这张背板（页面顶部该处只有渐变）；
    // - 滚动后玻璃顶栏采样同一张背板，模糊带上既有渐变也有从下面滑过的卡片内容。
    // 注意不能把背板单独铺在 LazyColumn 上并底色不透明，否则会把最底下的流动渐变整块盖住。
    val surface = colors.bg
    val barBackdrop = rememberLayerBackdrop(backgroundColor = surface)
    val heroCanSample = isRuntimeShaderSupported()
    val blendColors = remember(colors.night) { aboutBlendColors(colors.night) }
    val haptics = rememberHyperHaptics()


    // ---------------------------------------------------------------- SonyPods 的滚动模型
    val listState = rememberLazyListState()
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())
    var heroHeightDp by remember { mutableStateOf(280.dp) }

    // 0 = 顶部，1 = hero 完全滚走。SonyPods 用「占位 item 的滚出比例」当驱动量。
    val scrollProgress by remember {
        derivedStateOf {
            when {
                listState.firstVisibleItemIndex > 0 -> 1f
                else -> {
                    val spacer = listState.layoutInfo.visibleItemsInfo
                        .firstOrNull { it.key == LOGO_SPACER_KEY }
                    if (spacer != null && spacer.size > 0) {
                        (listState.firstVisibleItemScrollOffset.toFloat() / spacer.size)
                            .coerceIn(0f, 1f)
                    } else {
                        0f
                    }
                }
            }
        }
    }
    val collapsed = scrollProgress >= 1f

    // hero 三个元素分别淡出（区间与 miuix example 一致：版本 0.05 / 字标 0.20 / 图标 0.35）。
    val pVersion = ((scrollProgress - 0.05f) / 0.15f).coerceIn(0f, 1f)
    val pWord = ((scrollProgress - 0.20f) / 0.15f).coerceIn(0f, 1f)
    val pIcon = ((scrollProgress - 0.35f) / 0.15f).coerceIn(0f, 1f)

    // 组合期取一次：onClick 是普通 lambda，里面不能调 @Composable。
    val usageUrl = usageUrl()

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        HyperScaffold(
            title = stringResource(R.string.main_003),
            // SonyPods: color = if (collapsed) surface else Color.Transparent
            collapse = if (collapsed) 1f else 0f,
            plain = true,
            containerColor = Color.Transparent,
            backdrop = barBackdrop,
            scrollBehavior = behavior,
        ) { inner ->
            val contentTop = inner.calculateTopPadding()
            Box(Modifier.fillMaxSize()) {

                // ① + ② 录制层：底色 + 全屏流动渐变（alpha = 1 - scrollProgress）+ 滚动内容。
                // 渐变与内容录在同一张背板里，绘制时原样叠回去，所以渐变不会被背板底色盖住；
                // 顶栏玻璃采样这张背板时，模糊带上也同时有渐变与滚过的卡片。
                Box(
                    Modifier
                        .fillMaxSize()
                        .layerBackdrop(barBackdrop),
                ) {
                    MiuixWashBackground(
                        time = { washTime.floatValue },
                        night = colors.night,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = (1f - scrollProgress).coerceIn(0f, 1f) },
                    )

                    // ② 滚动内容：占位 + 锚定首屏底部的卡片（SonyPods 的 item 结构）
                    LazyColumn(
                        state = listState,
                        modifier = Modifier
                            .fillMaxSize()
                            .scrollEndHaptic()
                            .overScrollTopAppBar(behavior)
                            .nestedScroll(behavior.nestedScrollConnection),
                        overscrollEffect = null,
                        contentPadding = PaddingValues(top = contentTop, start = 16.dp, end = 16.dp),
                    ) {
                    item(key = LOGO_SPACER_KEY) {
                        // hero 高度 + 52 + 40 + 126：滚完这段，背景与 hero 正好全部淡出。
                        Spacer(Modifier.height(heroHeightDp + 52.dp + HERO_EXTRA_TOP + 126.dp))
                    }
                    item(key = "about") {
                        Box {
                            // 卡片一开始贴在首屏底部，一滚整块上移 —— SonyPods 的做法。
                            Spacer(Modifier.fillParentMaxHeight())
                            Column(
                                modifier = Modifier.padding(
                                    bottom = inner.calculateBottomPadding() + 28.dp,
                                ),
                            ) {
                                SmallTitle(
                                    text = stringResource(R.string.about_001),
                                    modifier = Modifier.fillMaxWidth(),
                                    insideMargin = PaddingValues(
                                        start = 14.dp, top = 14.dp, end = 28.dp, bottom = 6.dp,
                                    ),
                                )

                                DeveloperCard(
                                    onClick = {
                                        haptics.tick()
                                        openUrl(context, AboutLinks.AUTHOR)
                                    },
                                )

                                Spacer(Modifier.height(12.dp))

                                GlassCard(modifier = Modifier.fillMaxWidth()) {
                                    ArrowPreference(
                                        title = stringResource(R.string.about_003),
                                        summary = stringResource(R.string.about_004),
                                        endActions = { EndText("GitHub") },
                                        onClick = {
                                            haptics.tick()
                                            openUrl(context, AboutLinks.REPO)
                                        },
                                    )
                                    ArrowPreference(
                                        title = stringResource(R.string.about_005),
                                        summary = stringResource(R.string.about_006),
                                        onClick = {
                                            haptics.tick()
                                            onOpenCredits()
                                        },
                                    )
                                    ArrowPreference(
                                        title = stringResource(R.string.about_008),
                                        summary = stringResource(R.string.about_009),
                                        endActions = { EndText("GitHub") },
                                        onClick = {
                                            haptics.tick()
                                            openUrl(context, usageUrl)
                                        },
                                    )
                                    ArrowPreference(
                                        title = stringResource(R.string.about_011),
                                        summary = stringResource(R.string.about_license_link),
                                        endActions = { EndText("GitHub") },
                                        onClick = {
                                            haptics.tick()
                                            openUrl(context, AboutLinks.LICENSE)
                                        },
                                    )
                                }

                                Spacer(Modifier.height(12.dp))

                                Text(
                                    text = "HyperHand · MIT License",
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp),
                                    fontSize = MiuixTheme.textStyles.footnote1.fontSize,
                                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                    }
                }

                // ③ 固定 hero（盖在列表上，逐元素淡出）
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        // SonyPods: contentTopPadding + HERO_EXTRA_TOP + 52.dp
                        .padding(top = contentTop + HERO_EXTRA_TOP + 52.dp)
                        .onSizeChanged { size ->
                            with(density) { heroHeightDp = size.height.toDp() }
                        },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    HeroLogo(
                        size = 88.dp,
                        modifier = Modifier
                            .then(
                                if (heroCanSample) {
                                    Modifier.textureBlur(
                                        backdrop = barBackdrop,
                                        shape = RectangleShape,
                                        blurRadius = 200f,
                                        noiseCoefficient = 0f,
                                        colors = BlurDefaults.blurColors(blendColors = blendColors),
                                        contentBlendMode = BlendMode.DstIn,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .graphicsLayer {
                                alpha = 1f - pIcon
                                scaleX = 1f - pIcon * 0.05f
                                scaleY = 1f - pIcon * 0.05f
                            },
                    )
                    HyperTextLabel(
                        text = "HyperHand",
                        color = colors.title,
                        size = 40.sp,
                        weight = HyperWeight.extraBold,
                        lineHeight = 48.sp,
                        modifier = Modifier
                            .padding(top = 12.dp)
                            .then(
                                if (heroCanSample) {
                                    Modifier.textureBlur(
                                        backdrop = barBackdrop,
                                        shape = RectangleShape,
                                        blurRadius = 150f,
                                        noiseCoefficient = 0f,
                                        colors = BlurDefaults.blurColors(blendColors = blendColors),
                                        contentBlendMode = BlendMode.DstIn,
                                    )
                                } else {
                                    Modifier
                                },
                            )
                            .graphicsLayer {
                                alpha = 1f - pWord
                                scaleX = 1f - pWord * 0.05f
                                scaleY = 1f - pWord * 0.05f
                            },
                    )
                    HyperTextLabel(
                        text = versionLabel(context),
                        color = colors.summary,
                        size = HyperText.sum,
                        lineHeight = 19.sp,
                        modifier = Modifier
                            .padding(top = 5.dp)
                            .graphicsLayer {
                                alpha = 1f - pVersion
                                scaleX = 1f - pVersion * 0.05f
                                scaleY = 1f - pVersion * 0.05f
                            },
                    )
                }
            }
        }
    }
}

/** SonyPods 的 `HERO_EXTRA_TOP`。 */
private val HERO_EXTRA_TOP = 40.dp

/** SonyPods 的 `LOGO_SPACER_KEY`。 */
private const val LOGO_SPACER_KEY = "logoSpacer"

/** 卡片右侧的灰色文字（SonyPods 的 `onSurfaceVariantActions` + body2）。 */
@Composable
private fun EndText(text: String) {
    Text(
        text = text,
        fontSize = MiuixTheme.textStyles.body2.fontSize,
        color = MiuixTheme.colorScheme.onSurfaceVariantActions,
    )
}

/**
 * 开发者卡 —— SonyPods `DeveloperCard` 的逐行移植：
 * 头像 56dp（圆形裁剪 + 2dp 白色 0.68 描边）、名称 19sp SemiBold、@id 14sp、
 * 右侧 32sp 的「›」、整卡可点。
 */
@Composable
private fun DeveloperCard(onClick: () -> Unit) {
    GlassCard(
        modifier = Modifier.fillMaxWidth(),
        onClick = onClick,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            DeveloperAvatar(56.dp)
            Column(Modifier.padding(start = 14.dp)) {
                Text(
                    text = stringResource(R.string.about_002),
                    fontSize = 19.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = MiuixTheme.colorScheme.onSurface,
                )
                Text(
                    text = "@zPan2327",
                    modifier = Modifier.padding(top = 1.dp),
                    fontSize = 14.sp,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
            Spacer(Modifier.weight(1f))
            Text(
                text = "›",
                fontSize = 32.sp,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
        }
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
private fun MiuixWashBackground(
    time: () -> Float,
    night: Boolean,
    modifier: Modifier = Modifier,
) {
    val groups = if (night) DARK_GROUPS else LIGHT_GROUPS
    val period = if (night) 8f else 5f
    val pointOffset = if (night) 0.4f else 0.2f
    val saturate = if (night) 0.17f else 0.2f
    val light = if (night) 0f else 0.1f

    val paint = remember { android.graphics.Paint() }
    // OS3 的 AGSL：噪声去饱和 + 4 点径向混合 + 抖动。API 33+ 才有 RuntimeShader（minSdk 33）。
    val shader = remember(night) { runCatching { android.graphics.RuntimeShader(OS3_FRAG) }.getOrNull() }

    Canvas(modifier) {
        // 在 draw 阶段读时间：只在绘制期订阅，不触发重组。
        val t = time()
        val stage = (t / period) % 4f
        val base = stage.toInt()
        val frac = stage - base
        val from = cycle(groups, base)
        val to = cycle(groups, base + 1)

        val pts = FloatArray(8)
        val cols = FloatArray(16)
        for (i in 0 until 4) {
            val sx = POINTS[i * 2]
            val sy = POINTS[i * 2 + 1]
            val ax = sx + sin(t + sy) * pointOffset
            val ay = sy + cos(t + ax) * pointOffset
            pts[i * 2] = ax
            pts[i * 2 + 1] = ay
            for (c in 0 until 4) {
                cols[i * 4 + c] = from[i * 4 + c] + (to[i * 4 + c] - from[i * 4 + c]) * frac
            }
        }

        if (shader != null) {
            shader.setFloatUniform("uResolution", size.width, size.height)
            shader.setFloatUniform("uAnimTime", t)
            shader.setFloatUniform("uRadius", 1f)
            shader.setFloatUniform("uNoiseScale", 1.5f)
            shader.setFloatUniform("uSaturateOffset", saturate)
            shader.setFloatUniform("uLightOffset", light)
            for (i in 0 until 4) {
                shader.setFloatUniform("uP$i", pts[i * 2], pts[i * 2 + 1])
                shader.setFloatUniform(
                    "uC$i", cols[i * 4], cols[i * 4 + 1], cols[i * 4 + 2], cols[i * 4 + 3],
                )
            }
            paint.shader = shader
            drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint) }
        } else {
            // 兜底：与原 drawFallback() 相同的 4 层径向渐变。
            val radius = max(size.width, size.height)
            for (i in 0 until 4) {
                val col = Color(
                    cols[i * 4], cols[i * 4 + 1], cols[i * 4 + 2], cols[i * 4 + 3],
                )
                drawRect(
                    brush = Brush.radialGradient(
                        colors = listOf(col, col.copy(alpha = 0f)),
                        center = Offset(pts[i * 2] * size.width, pts[i * 2 + 1] * size.height),
                        radius = radius,
                    ),
                )
            }
        }
    }
}

/**
 * 与 shader 同一套颜色的 CPU 近似：给 hero 取「它背后那块背景」的色调。
 *
 * 原版 hero 是把背景**录下来模糊**再当纹理用（`GlassNode`），所以颜色是背景的局部值。
 * 这里退一步，用 4 点径向混合在 CPU 上算同一点的颜色 —— 色调一致、但不含噪声与模糊纹理。
 */
private fun washTintAt(uvX: Float, uvY: Float, time: Float, night: Boolean): Color {
    val groups = if (night) DARK_GROUPS else LIGHT_GROUPS
    val period = if (night) 8f else 5f
    val pointOffset = if (night) 0.4f else 0.2f
    val stage = (time / period) % 4f
    val base = stage.toInt()
    val frac = stage - base
    val from = cycle(groups, base)
    val to = cycle(groups, base + 1)

    var r = 0f
    var g = 0f
    var b = 0f
    var a = 0f
    for (i in 0 until 4) {
        val sx = POINTS[i * 2]
        val sy = POINTS[i * 2 + 1]
        val ax = sx + sin(time + sy) * pointOffset
        val ay = sy + cos(time + ax) * pointOffset
        val dx = uvX - ax
        val dy = uvY - ay
        val d = kotlin.math.sqrt(dx * dx + dy * dy)
        val tt = (1f - d).coerceIn(0f, 1f)
        val pct = tt * tt * (3f - 2f * tt)

        val ca = from[i * 4 + 3] + (to[i * 4 + 3] - from[i * 4 + 3]) * frac
        val cr = from[i * 4] + (to[i * 4] - from[i * 4]) * frac
        val cg = from[i * 4 + 1] + (to[i * 4 + 1] - from[i * 4 + 1]) * frac
        val cb = from[i * 4 + 2] + (to[i * 4 + 2] - from[i * 4 + 2]) * frac

        r += (cr * ca - r) * pct
        g += (cg * ca - g) * pct
        b += (cb * ca - b) * pct
        a += (ca - a) * pct
    }
    val inv = 1f / max(a, 0.0001f)
    return Color(
        (r * inv).coerceIn(0f, 1f),
        (g * inv).coerceIn(0f, 1f),
        (b * inv).coerceIn(0f, 1f),
        1f,
    )
}

/** `MiuixBg.cycle()`：4 步循环 c1 → c2 → c3 → c2（索引 1 取 c1、3 取 c3，其余 c2）。 */
private fun cycle(groups: List<FloatArray>, index: Int): FloatArray =
    when (((index % 4) + 4) % 4) {
        1 -> groups[0]
        3 -> groups[2]
        else -> groups[1]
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
private fun AppIconImage(size: Dp, modifier: Modifier = Modifier, tint: Color? = null) {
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
            // 上色策略（两次实测后才定）：
            //  · 默认 SRC_IN —— 所有不透明像素压成同一色，手形图案消失（变成纯色方块）；
            //  · Multiply   —— 图案回来了，但整体压成深蓝紫，比原版暗太多；
            //  · SrcAtop + 60% 不透明 —— 保留 40% 原色，图案与明暗都在，色调向 hero 色靠。
            colorFilter = tint?.let {
                ColorFilter.tint(it.copy(alpha = 0.6f), BlendMode.SrcAtop)
            },
            modifier = modifier.size(size),
        )
    }
}

/**
 * OS3 氛围背景的 AGSL —— 逐字取自 `MiuixBg.FRAG`（Miuix 的 `OS3_BG_FRAG`）。
 *
 * 与 `drawFallback()` 的 4 层径向渐变相比，这里多了两样东西：
 * - `perlin()` 噪声驱动的**去饱和**（`hsv.y` 向 0 靠）与**提亮**（`uLightOffset`）；
 * - 每个像素 ±5/255 的**抖动**，用来消除大面积渐变的色带。
 *
 * 这是「整屏背景的质感」真正的来源，fallback 只是低版本近似。
 */
private const val OS3_FRAG = """
uniform float2 uResolution;
uniform float uAnimTime;
uniform float2 uP0;
uniform float2 uP1;
uniform float2 uP2;
uniform float2 uP3;
uniform float uRadius;
uniform float uNoiseScale;
uniform float uSaturateOffset;
uniform float uLightOffset;
uniform float4 uC0;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;

float3 rgb2hsv(float3 c) {
  float4 K = float4(0.0, -1.0 / 3.0, 2.0 / 3.0, -1.0);
  float4 p = mix(float4(c.bg, K.wz), float4(c.gb, K.xy), step(c.b, c.g));
  float4 q = mix(float4(p.xyw, c.r), float4(c.r, p.yzx), step(p.x, c.r));
  float d = q.x - min(q.w, q.y);
  float e = 1.0e-10;
  return float3(abs(q.z + (q.w - q.y) / (6.0 * d + e)), d / (q.x + e), q.x);
}

float3 hsv2rgb(float3 c) {
  float4 K = float4(1.0, 2.0 / 3.0, 1.0 / 3.0, 3.0);
  float3 p = abs(fract(c.xxx + K.xyz) * 6.0 - K.www);
  return c.z * mix(K.xxx, clamp(p - K.xxx, 0.0, 1.0), c.y);
}

float hash21(float2 p) {
  float3 p3 = fract(float3(p.xyx) * 0.13);
  p3 += dot(p3, p3.yzx + 3.333);
  return fract((p3.x + p3.y) * p3.z);
}

float perlin(float2 x) {
  float2 i = floor(x);
  float2 f = fract(x);
  float a = hash21(i);
  float b = hash21(i + float2(1.0, 0.0));
  float c = hash21(i + float2(0.0, 1.0));
  float d = hash21(i + float2(1.0, 1.0));
  float2 u = f * f * (3.0 - 2.0 * f);
  return mix(a, b, u.x) + (c - a) * u.y * (1.0 - u.x) + (d - b) * u.x * u.y;
}

float gradientNoise(float2 uv) {
  return fract(52.9829189 * fract(dot(uv, float2(0.06711056, 0.00583715))));
}

float4 addPoint(float4 col, float2 uv, float2 pt, float4 pc) {
  float4 c = pc;
  c.rgb *= c.a;
  float pct = smoothstep(uRadius, 0.0, distance(uv, pt));
  col.rgb = mix(col.rgb, c.rgb, pct);
  col.a = mix(col.a, c.a, pct);
  return col;
}

vec4 main(vec2 fragCoord) {
  float2 vUv = fragCoord / uResolution;
  vUv.y = 1.0 - vUv.y;
  float noiseValue = perlin(vUv * uNoiseScale + float2(-uAnimTime, -uAnimTime));
  float4 color = float4(0.0);
  color = addPoint(color, vUv, uP0, uC0);
  color = addPoint(color, vUv, uP1, uC1);
  color = addPoint(color, vUv, uP2, uC2);
  color = addPoint(color, vUv, uP3, uC3);
  float opp = smoothstep(0.0, 1.0, noiseValue);
  color.rgb /= max(color.a, 0.0001);
  float3 hsv = rgb2hsv(color.rgb);
  hsv.y = mix(hsv.y, 0.0, opp * uSaturateOffset);
  color.rgb = hsv2rgb(hsv);
  color.rgb += opp * uLightOffset;
  color.a = clamp(color.a, 0.0, 1.0);
  color += (10.0 / 255.0) * gradientNoise(fragCoord) - (5.0 / 255.0);
  return vec4(color.rgb * color.a, color.a);
}
"""

/**
 * hero 玻璃的三个调色档，**逐值取自 SonyPods 的 `aboutArtworkBlendColors`**
 * （它又抄自 miuix example 的 AboutPage）。
 *
 * 浅色：ColorBurn(#CC4A4A4A) → LinearLight(#4F4F4F) → Lab(#1AF200)。
 * 这就是旧版字标呈紫色的原因 —— 不是"把背景色染上去"，而是这套混合模式的结果。
 */
private fun aboutBlendColors(dark: Boolean): List<BlendColorEntry> = if (dark) {
    listOf(
        BlendColorEntry(Color(0xE6A1A1A1), BlurBlendMode.ColorDodge),
        BlendColorEntry(Color(0x4DE6E6E6), BlurBlendMode.LinearLight),
        BlendColorEntry(Color(0xFF1AF500), BlurBlendMode.Lab),
    )
} else {
    listOf(
        BlendColorEntry(Color(0xCC4A4A4A), BlurBlendMode.ColorBurn),
        BlendColorEntry(Color(0xFF4F4F4F), BlurBlendMode.LinearLight),
        BlendColorEntry(Color(0xFF1AF200), BlurBlendMode.Lab),
    )
}

/**
 * 关于页的 logo —— **直接引用旧实现的绘制源码**，不是重画：
 *
 * `AboutPage.AppIcon.onDraw()` 的做法是「G2 连续曲率圆角方块 **减去** 手掌轮廓」，
 * 用 `Path.Op.DIFFERENCE` 挖出一个镂空洞，玻璃只填在方块上、手掌处透出背景。
 *
 * 这里调用的两个工具都是项目里现成的：
 * - [G2RoundedRect.addToPath] —— 原版 AppIcon 用的同一套 G2 圆角（不是 addRoundRect）；
 * - [Icons.glyph] —— 把 `Icons.PATHS[HAND]` 变换到目标矩形，与 `Icons.draw` 同一套坐标。
 *
 * 圆角半径 r = s × 0.27、手掌内缩 inset = s × 0.22，与原版逐值一致。
 */
@Composable
private fun HeroLogo(
    size: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = hyperColors
    Canvas(modifier.size(size)) {
        val s = this.size.width
        if (s <= 0f) return@Canvas
        val shape = android.graphics.Path()
        G2RoundedRect.addToPath(shape, s, s, s * 0.27f)
        val inset = s * 0.22f
        val hand = Icons.glyph(Icons.HAND, inset, inset, s - inset * 2f)
        // 方块减手掌 = 镂空。原版注释：图形是"洞"，透出下层背景，不是叠一层白色描边。
        shape.op(hand, android.graphics.Path.Op.DIFFERENCE)
        drawPath(shape.asComposePath(), colors.primary)
    }
}

/**
 * 开发者头像 —— 与旧 `AboutPage.avatar()` 同参数：圆形裁剪、centerCrop 等比铺满、
 * 2dp 白色描边（0.85 不透明度）、无图时用强调色 12%/24% 兜底。
 *
 * 图源是 `R.drawable.avatar`（旧实现用的就是这张，不是应用图标）。
 * 解码沿用旧 `loadAvatar()` 的三个参数：ARGB_8888、`inScaled = false`（避免 aapt2 按密度放大再缩回）、
 * `inSampleSize = 2`（源图 940×940，56dp 显示足够）。
 */
@Composable
private fun DeveloperAvatar(size: Dp, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val colors = hyperColors
    val bitmap = remember {
        runCatching {
            val o = android.graphics.BitmapFactory.Options().apply {
                inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888
                inScaled = false
                inSampleSize = 2
            }
            android.graphics.BitmapFactory.decodeResource(context.resources, R.drawable.avatar, o)
        }.getOrNull()
    }

    Canvas(modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val r = minOf(w, h) / 2f
        val inset = 1.dp.toPx()
        val circle = androidx.compose.ui.graphics.Path().apply {
            addOval(
                Rect(
                    left = w / 2f - (r - inset),
                    top = h / 2f - (r - inset),
                    right = w / 2f + (r - inset),
                    bottom = h / 2f + (r - inset),
                ),
            )
        }
        clipPath(circle) {
            if (bitmap != null && !bitmap.isRecycled) {
                val scale = maxOf(w / bitmap.width, h / bitmap.height)
                val dw = bitmap.width * scale
                val dh = bitmap.height * scale
                drawImage(
                    image = bitmap.asImageBitmap(),
                    dstOffset = androidx.compose.ui.unit.IntOffset(
                        ((w - dw) / 2f).toInt(),
                        ((h - dh) / 2f).toInt(),
                    ),
                    dstSize = androidx.compose.ui.unit.IntSize(dw.toInt(), dh.toInt()),
                )
            } else {
                drawCircle(
                    color = colors.primary.copy(alpha = if (colors.night) 0.24f else 0.12f),
                    radius = r - inset,
                )
            }
        }
        drawCircle(
            color = Color.White.copy(alpha = 0.85f),
            radius = r - inset,
            style = Stroke(width = 2.dp.toPx()),
        )
    }
}
