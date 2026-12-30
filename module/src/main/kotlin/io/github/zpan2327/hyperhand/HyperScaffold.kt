package io.github.zpan2327.hyperhand

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import io.github.zpan2327.hyperhand.glass.HhIcons
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassIconButton
import top.yukonga.miuix.kmp.glass.GlassTopAppBar
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 顶栏实测高度缓存（按页面标题区分）。
 *
 * Activity 刚创建（尤其是重建）时，首帧窗口 insets 还没下发，Scaffold 量到的顶栏高度
 * 会少一截状态栏高度（本机主题页 143dp → 106.33dp），内容整体跳一帧再归位，观感就是
 * "抖一下"。这里记住每个页面 insets 正常时的顶栏高度，在 Activity 预热窗口里顶住首帧。
 */
internal object HyperBarMetrics {
    private val cache = HashMap<String, Dp>()
    var activityStartedAt: Long = 0L

    /** Activity.onCreate 调用：标记窗口预热起点。 */
    fun markActivityCreated() {
        activityStartedAt = android.os.SystemClock.uptimeMillis()
    }

    fun inWarmup(): Boolean =
        android.os.SystemClock.uptimeMillis() - activityStartedAt < 350L

    fun cached(key: String): Dp? = cache[key]

    fun store(key: String, value: Dp) {
        cache[key] = value
    }
}

/**
 * OS4 Glass 页面骨架 —— 顶栏统一使用 miuix-glass 的 [GlassTopAppBar]。
 *
 * - 折叠大标题 + 副标题内置于 GlassTopAppBar，随 ScrollBehavior 联动；
 * - 传入内容侧的 `backdrop` 时开启渐进模糊 + 玻璃材质（OS4 顶栏质感）；
 * - [plain] 关于页仍保持小标题形态（`expandable = false`），由 `collapse` 驱动标题淡入/条体着色；
 * - 顶栏操作按钮使用 [GlassIconButton]。
 */
@Composable
fun HyperScaffold(
    title: String,
    collapse: Float = 0f,
    subtitle: String = "",
    modifier: Modifier = Modifier,
    actionIcon: Int = -1,
    onAction: (() -> Unit)? = null,
    actionModifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    customActions: (@Composable RowScope.() -> Unit)? = null,
    overlayAction: (@Composable () -> Unit)? = null,
    plain: Boolean = false,
    titleAlwaysVisible: Boolean = false,
    backdrop: Backdrop? = null,
    containerColor: Color? = null,
    scrollBehavior: ScrollBehavior = MiuixScrollBehavior(rememberTopAppBarState()),
    content: @Composable (PaddingValues) -> Unit,
) {
    val barBackdrop = backdrop ?: LocalHyperBackdrop.current
    val haptics = rememberHyperHaptics()
    val t = collapse.coerceIn(0f, 1f)
    // plain（关于页）：整屏渐变自带颜色，条体要等滚到底才化开，否则会切出一条硬边。
    val solid = if (plain) ((t - 0.86f) / 0.14f).coerceIn(0f, 1f) else 1f
    val titleAlpha = if (titleAlwaysVisible) 1f else ((t - 0.35f) / 0.65f).coerceIn(0f, 1f)

    val actions: @Composable RowScope.() -> Unit = {
        if (customActions != null) {
            customActions()
        } else if (actionIcon >= 0 && onAction != null) {
            GlassIconButton(
                onClick = {
                    haptics.click()
                    onAction()
                },
                modifier = actionModifier.padding(end = 4.dp),
            ) {
                HyperIcon(
                    kind = actionIcon,
                    size = 20.dp,
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }
    val navigationIcon: @Composable () -> Unit = {
        if (onBack != null) {
            GlassIconButton(
                onClick = {
                    haptics.click()
                    onBack()
                },
                modifier = Modifier.padding(start = 4.dp),
            ) {
                Icon(
                    imageVector = HhIcons.Back,
                    contentDescription = null,
                    tint = MiuixTheme.colorScheme.onSurface,
                )
            }
        }
    }

    Box(modifier.fillMaxSize()) {
    CompositionLocalProvider(LocalHyperBackdrop provides barBackdrop) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = containerColor ?: Color.Transparent,
            topBar = {
                // miuix Scaffold 的 MainContent 是最后放置的子节点、且占满整屏（内容靠
                // contentPadding 让位），默认 hit-test 会先命中页面 LazyColumn，顶栏里的
                // 按钮收不到点击。把顶栏抬到 zIndex(1f) 后，顶栏绘制与点击都在内容之上；
                // 同时页面内容节点从顶栏下方开始（见各页面 LazyColumn 的 padding），
                // 双重保证顶栏按钮可点。
                val barModifier = Modifier.zIndex(1f)
                if (plain) {
                    GlassTopAppBar(
                        title = title,
                        modifier = barModifier,
                        largeTitle = "",
                        expandable = false,
                        progressiveBlur = barBackdrop != null,
                        backdrop = barBackdrop,
                        scrollBehavior = scrollBehavior,
                        titleAlpha = { titleAlpha },
                        backgroundAlpha = { solid },
                        navigationIcon = navigationIcon,
                        actions = actions,
                    )
                } else {
                    GlassTopAppBar(
                        title = title,
                        modifier = barModifier,
                        largeTitle = title,
                        subtitle = subtitle,
                        progressiveBlur = barBackdrop != null,
                        backdrop = barBackdrop,
                        scrollBehavior = scrollBehavior,
                        titleAlpha = { 1f },
                        backgroundAlpha = { 1f },
                        navigationIcon = navigationIcon,
                        actions = actions,
                    )
                }
            },
            content = { inner ->
                val measuredTop = inner.calculateTopPadding()
                val key = (if (plain) "plain|" else "large|") + title
                val cached = HyperBarMetrics.cached(key)
                val warmup = HyperBarMetrics.inWarmup()
                // 预热窗口内首帧缺 insets 时沿用该页上次正确的高度；等 insets 到位后归实测并刷新缓存。
                val stableTop = if (warmup && cached != null && measuredTop < cached - 1.dp) {
                    cached
                } else {
                    measuredTop
                }
                if (!warmup || cached == null) {
                    HyperBarMetrics.store(key, measuredTop)
                }
                val direction = androidx.compose.ui.platform.LocalLayoutDirection.current
                val adjusted = if (stableTop == measuredTop) {
                    inner
                } else {
                    PaddingValues(
                        start = inner.calculateStartPadding(direction),
                        top = stableTop,
                        end = inner.calculateEndPadding(direction),
                        bottom = inner.calculateBottomPadding(),
                    )
                }
                content(adjusted)
            },
        )
    }
        if (overlayAction != null) {
            // 顶栏操作按钮浮在页面之上：miuix Scaffold 的 MainContent 最后放置，整屏
            // LazyColumn 会先收到点击；按钮放到最外层 Box 末尾可获得最高命中优先级，
            // 同时页面内容仍可滚到玻璃顶栏下方（顶栏模糊效果与设置页一致）。
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 2.dp, end = 14.dp),
            ) {
                overlayAction()
            }
        }
    }
}

/**
 * 展开态的大标题（保留给非 Glass 场景/兼容旧调用）。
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
