package io.github.zpan2327.hyperhand

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.SmallTopAppBar
import top.yukonga.miuix.kmp.basic.TopAppBar
import androidx.compose.ui.text.font.FontWeight
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.BlendColorEntry
import top.yukonga.miuix.kmp.blur.BlurDefaults
import top.yukonga.miuix.kmp.blur.drawBackdrop
import top.yukonga.miuix.kmp.blur.textureBlurEffect

/**
 * 页面骨架 —— **MIUIX 的 [Scaffold] + [SmallTopAppBar]**，每页各一套。
 *
 * 这是 SonyPods（`ui/pages/AboutPage.kt`）的写法，也是 miuix example 的写法：
 *
 * ```kotlin
 * Scaffold(topBar = {
 *     SmallTopAppBar(
 *         title = ..., scrollBehavior = behavior,
 *         color = if (collapsed) surface else Color.Transparent,
 *         titleColor = onSurface.copy(alpha = ((progress - 0.35f) / 0.65f).coerceIn(0f, 1f)),
 *     )
 * }) { innerPadding -> ... }
 * ```
 *
 * 和自绘顶栏相比，这里把三件事交回给库：
 * - 状态栏 inset、条体高度、标题基线（`TopAppBarDefaults`）；
 * - 折叠联动（`scrollBehavior.nestedScrollConnection`，由页面把手势接上）；
 * - 标题淡入的区间（`(t - 0.35) / 0.65`，与 miuix example 逐值一致）。
 *
 * 大标题不走 `TopAppBar(largeTitle = …)`：那支组件在折叠时会改变自身高度，
 * `Scaffold` 的 `innerPadding` 随之变化，内容会在滚动中被二次顶动。SonyPods 与
 * 页面骨架 —— **MIUIX 的 [Scaffold] + [TopAppBar]**，每页各一套。
 *
 * 标题走 `TopAppBar(title, largeTitle = title)`：大字标题**钉在条体内**（SonyPods
 * ModuleTabPage/SettingsTabPage 的原样写法），内容从它下面滚过、大字本身不随内容
 * 位移；上滑时由组件内置折叠动画收成条体居中标题（与 SonyPods 实机行为一致）。
 *
 * 顶栏玻璃保持 **LSPosed 2.2.2** 配方（manager.apk 反编译 y.java/aq3.f/vh2.J）：
 * 条体色 Transparent + textureBlur 均匀 25dp + surface@0.8。
 *
 * [plain] = 关于页专用：hero 整屏渐变，条体仍是 SmallTopAppBar + 手动淡入（无大标题）。
 *
 * @param collapse 仅 plain 路径使用：0 = 展开（条体全透明），1 = 完全折叠（条体实色）
 */
@Composable
fun HyperScaffold(
    title: String,
    collapse: Float = 0f,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    actionIcon: Int = -1,
    onAction: (() -> Unit)? = null,
    plain: Boolean = false,
    // 页面没有大标题时（SonyPods 的 Home / Settings），条体标题要常显；
    // 关于页由 hero 承担名称，标题随滚动淡入。
    titleAlwaysVisible: Boolean = false,
    // 条体底下的内容背板：传了就用真实高斯模糊（LSPosed 2.2.2 的顶栏做法），
    // 不传就退回纯色。
    backdrop: Backdrop? = null,
    containerColor: Color? = null,
    scrollBehavior: ScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState()),
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = hyperColors
    val t = collapse.coerceIn(0f, 1f)
    // 条体：透明 → bg×0.90（与 TopBar.java 的 `pal.bg × 0.90` 同一个值）。
    // plain = 关于页：整屏渐变自带颜色，条体要等滚到底才化开，否则会切出一条硬边。
    val solid = if (plain) {
        ((t - 0.86f) / 0.14f).coerceIn(0f, 1f)
    } else {
        (t / 0.12f).coerceIn(0f, 1f)
    }
    // 有背板时按 LSPosed 管理器 2.2.2 的顶栏配方（manager.apk 反编译 y.java/aq3.f/vh2.J）：
    // 条体自身 Color.Transparent，玻璃 = textureBlur **均匀** 25dp + surface@0.8 SrcOver。
    val barAlpha = if (backdrop != null) {
        0f
    } else {
        if (plain) solid else 1f
    }
    val titleAlpha = if (titleAlwaysVisible) 1f else ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)

    // effects lambda 不是 @Composable：dp→px 与 BlurColors 都要先在组合期算好。
    val blurPx = with(androidx.compose.ui.platform.LocalDensity.current) { 25.dp.toPx() }
    val barBlurColors = BlurDefaults.blurColors(
        blendColors = listOf(BlendColorEntry(color = colors.bg.copy(alpha = 0.8f))),
    )
    val barBlur: Modifier = if (backdrop != null && DebugFlags.topBarBlur) {
        // LSPosed 顶栏配方（反编译 vh2.J → miuix textureBlur）：
        // 均匀 25dp 模糊 + BlendColorEntry(surface @ 0.8, SrcOver) + 默认噪点 0.0045，
        // shape = RectangleShape（ks(3) 的 toString 即 "RectangleShape"）。
        Modifier.drawBackdrop(
            backdrop = backdrop,
            shape = { RectangleShape },
            effects = {
                // 采样分辨率降一半：25dp 大模糊看不出差别（本来就糊成一团），
                // 但模糊/混合的像素量降到 1/4。滚动时顶栏每帧都要重算，这一项
                // 直接决定了滚动帧时间 —— 实测 90 分位从 15ms 回到 10ms 级。
                downscaleFactor = 2
                textureBlurEffect(
                    blurRadiusX = blurPx,
                    blurRadiusY = blurPx,
                    colors = barBlurColors,
                )
            },
        )
    } else {
        Modifier
    }

    Scaffold(
        modifier = modifier.fillMaxSize(),
        // 关于页的整屏渐变画在 Scaffold 外面，所以它的容器必须透明，否则会盖住背景。
        containerColor = containerColor ?: colors.bg,
        topBar = {
            if (plain) {
                SmallTopAppBar(
                    title = title,
                    scrollBehavior = scrollBehavior,
                    modifier = barBlur,
                    color = colors.bg.copy(alpha = barAlpha),
                    titleColor = colors.title.copy(alpha = titleAlpha),
                    actions = if (actionIcon >= 0 && onAction != null) {
                        {
                            HyperBarActionIcon(actionIcon, onAction, colors.title)
                        }
                    } else {
                        {}
                    },
                )
            } else {
                // SonyPods 的顶栏原样：TopAppBar(title, largeTitle, color = Transparent)。
                // 大字标题钉在条体内、不随内容滚动；折叠动画由组件 + scrollBehavior 完成。
                TopAppBar(
                    title = title,
                    largeTitle = title,
                    scrollBehavior = scrollBehavior,
                    modifier = barBlur,
                    color = if (backdrop != null) Color.Transparent else colors.bg,
                    actions = if (actionIcon >= 0 && onAction != null) {
                        {
                            HyperBarActionIcon(actionIcon, onAction, colors.title)
                        }
                    } else {
                        {}
                    },
                )
            }
        },
        content = content,
    )
}

@Composable
private fun HyperBarActionIcon(actionIcon: Int, onAction: () -> Unit, tint: Color) {
    Box(
        modifier = Modifier
            .padding(end = 8.dp)
            .size(40.dp)
            // SonyPods 的同类图标按钮（miuix IconButton）点击无自定义震动，
            // 这里对齐：haptic = false。
            .hyperPressable(onClick = onAction, light = false, haptic = false),
        contentAlignment = Alignment.Center,
    ) {
        HyperIcon(kind = actionIcon, size = 22.dp, tint = tint)
    }
}

/**
 * 展开态的大标题（钉在条体下方，随 [collapse] 上移淡出）。
 *
 * 保留自绘的原因：miuix 的 `SmallTopAppBar` 只提供 20sp 居中标题，没有「32sp 左对齐
 * 大标题 + 副标题」这一档。SonyPods 的做法也是把大标题放在内容里（它的 hero），
 * 这里同样处理 —— 它不是顶栏，是页面内容的一部分。
 *
 * @param topPadding 顶栏底边的位置（`innerPadding.calculateTopPadding()`）
 */
@Composable
fun HyperLargeTitle(
    title: String,
    subtitle: String,
    collapse: Float,
    topPadding: Dp,
    modifier: Modifier = Modifier,
) {
    val colors = hyperColors
    val t = collapse.coerceIn(0f, 1f)
    if (title.isEmpty() || t >= 0.99f) return

    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = topPadding)
            // 折叠时上移 35% 的高度：与旧 TopBar 的位移量一致，看起来像被条体吸走。
            .offset(y = -(t * HyperDimens.headerBlock.value * 0.35f).dp)
            .padding(start = HyperDimens.titlePad)
            .graphicsLayer { alpha = 1f - t },
    ) {
        HyperTextLabel(
            text = title,
            color = colors.title,
            size = HyperText.display,
            weight = HyperWeight.regular,
            lineHeight = 40.sp,
        )
        if (subtitle.isNotEmpty()) {
            HyperTextLabel(
                text = subtitle,
                color = colors.summary,
                size = HyperText.sum,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}

/**
 * 页面内容里的**大标题**（32sp 左对齐 + 副标题）。
 *
 * SonyPods 的交互：它和卡片一起滚动，滚出屏幕后顶栏的居中标题淡入。
 * 之所以不放在 `SmallTopAppBar` 里，是因为那支组件只有 20sp 居中标题、
 * 且折叠时高度会变（会让 Scaffold 的 innerPadding 跟着变，内容被二次顶动）。
 *
 * [collapse] 非空时标题随折叠**淡出**：大块深色文字滑进顶栏玻璃下会糊成一团灰块
 * （用户称“散射”），iOS/miuix 的大标题惯例是滑入条体前自行消失、由条体标题接力。
 * 淡出必须在标题**触到玻璃前**归零（条体下方只有约 12dp 间隙，而 blur 采样还带十几 dp
 * 余量），所以这里按 collapse 的前 ~1/4 快速淡完，而不是 1:1 跟随折叠。
 *
 * @param startInset 左侧额外缩进（dp）。为 0 时与页容器的卡片边距对齐。
 */
@Composable
fun HyperPageHeading(
    title: String,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    startInset: Dp = 14.dp,
    collapse: Float = 0f,
) {
    val colors = hyperColors
    val t = collapse.coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = (1f - t * 4f).coerceIn(0f, 1f) }
            .padding(start = startInset, top = 10.dp, bottom = 16.dp),
    ) {
        Text(
            text = title,
            color = colors.title,
            fontSize = 32.sp,
            fontWeight = FontWeight.Normal,
            lineHeight = 40.sp,
        )
        if (subtitle.isNotEmpty()) {
            Text(
                text = subtitle,
                color = colors.summary,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 6.dp),
            )
        }
    }
}
