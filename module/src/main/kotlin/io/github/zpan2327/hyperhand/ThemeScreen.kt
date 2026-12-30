package io.github.zpan2327.hyperhand

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.zpan2327.hyperhand.theme.ThemePrefs
import top.yukonga.miuix.kmp.utils.scrollEndHaptic
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.squircle.squircleBorder
import top.yukonga.miuix.kmp.squircle.squircleClip
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 主题页滚动位置跨 Activity 重建记忆：
 * 切换「预测性返回」需要重建 Activity（隐藏开关只对新 Activity 生效），
 * 若不记住滚动位置，重建后页面会瞬间跳回顶部，观感就是“抖一下”。
 */
private object ThemeScrollMemory {
    var index: Int = 0
    var offset: Int = 0
    var heightOffsetLimit: Float = -Float.MAX_VALUE
    var heightOffset: Float = 0f
    var contentOffset: Float = 0f
}

/**
 * 「主题」二级页面：按样板补全为
 *
 * 1. 浅色 / 深色预览卡片 + 跟随系统开关（流光溢彩作为既有模式保留为同一卡片内的一行开关）；
 * 2. 导航 → 悬浮底栏（IOS / 默认 下拉选择）；
 * 3. 返回手势 → 预测性返回手势 / 横移返回手势。
 *
 * 颜色模式即时写入 [ThemePrefs]，由 [HyperTheme] 重组整套界面与底栏。
 */
@Composable
fun ThemeScreen(onBack: () -> Unit) {
    val colors = hyperColors
    val themeState = LocalHyperThemeState.current
    val callbacks = LocalHyperThemeCallbacks.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scroll = rememberLazyListState(
        initialFirstVisibleItemIndex = ThemeScrollMemory.index,
        initialFirstVisibleItemScrollOffset = ThemeScrollMemory.offset,
    )
    // 顶栏状态必须跟随恢复的滚动位置一起初始化：只恢复 LazyList 滚动位置而顶栏
    // heightOffset/contentOffset 归零时，大标题会展开着压在已滚上来的卡片上，且
    // collapsedFraction=0 让渐进模糊带完全透明（返回设置再进主题页时的顶栏异常）。
    val behavior = MiuixScrollBehavior(
        rememberTopAppBarState(
            initialHeightOffsetLimit = ThemeScrollMemory.heightOffsetLimit,
            initialHeightOffset = ThemeScrollMemory.heightOffset,
            initialContentOffset = ThemeScrollMemory.contentOffset,
        ),
    )
    val barBackdrop = rememberLayerBackdrop(backgroundColor = colors.bg)

    // 滚动位置与顶栏折叠状态一起持久化，重建或再次进入时顶栏和列表保持一致。
    LaunchedEffect(scroll, behavior) {
        snapshotFlow {
            listOf(
                scroll.firstVisibleItemIndex.toFloat(),
                scroll.firstVisibleItemScrollOffset.toFloat(),
                behavior.state.heightOffsetLimit,
                behavior.state.heightOffset,
                behavior.state.contentOffset,
            )
        }.distinctUntilChanged().collect { v ->
            ThemeScrollMemory.index = v[0].toInt()
            ThemeScrollMemory.offset = v[1].toInt()
            ThemeScrollMemory.heightOffsetLimit = v[2]
            ThemeScrollMemory.heightOffset = v[3]
            ThemeScrollMemory.contentOffset = v[4]
        }
    }
    // 兜底：顶栏实测 heightOffsetLimit 下发后，若列表已滚动但顶栏仍是展开态，立即对齐到折叠态。
    LaunchedEffect(scroll, behavior) {
        snapshotFlow { behavior.state.heightOffsetLimit }
            .distinctUntilChanged()
            .collect { limit ->
                if (limit < 0f && limit > -Float.MAX_VALUE / 2f) {
                    if ((scroll.firstVisibleItemIndex > 0 || scroll.firstVisibleItemScrollOffset > 0) &&
                        behavior.state.heightOffset > 0.5f
                    ) {
                        behavior.state.heightOffset = limit
                    }
                }
            }
    }

    // 预测性返回开关：ApplicationInfo 隐藏开关只在新 Activity 读取，必须重建；
    // 等 Switch 自身动画播完再零转场原地重建，同时保留滚动位置。
    val recreateHandler = remember { Handler(Looper.getMainLooper()) }
    val applyAndRecreate = remember(activity, context, scroll, behavior) {
        Runnable {
            ThemeScrollMemory.index = scroll.firstVisibleItemIndex
            ThemeScrollMemory.offset = scroll.firstVisibleItemScrollOffset
            ThemeScrollMemory.heightOffsetLimit = behavior.state.heightOffsetLimit
            ThemeScrollMemory.heightOffset = behavior.state.heightOffset
            ThemeScrollMemory.contentOffset = behavior.state.contentOffset
            PredictiveBack.sync(context)
            activity?.recreate()
        }
    }
    DisposableEffect(activity) {
        onDispose { recreateHandler.removeCallbacks(applyAndRecreate) }
    }

    val night = colors.night
    val colorMode = themeState.colorMode
    val followSystem = colorMode == ThemePrefs.COLOR_SYSTEM || colorMode == ThemePrefs.COLOR_AURORA
    val auroraOn = colorMode == ThemePrefs.COLOR_AURORA

    val navOptions = listOf(
        stringResource(R.string.theme_nav_ios),
        stringResource(R.string.theme_nav_default),
    )

    HyperScaffold(
        title = stringResource(R.string.theme_title),
        onBack = onBack,
        backdrop = barBackdrop,
        scrollBehavior = behavior,
    ) { inner ->
        LazyColumn(
            state = scroll,
            overscrollEffect = null,
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(barBackdrop)
                .hyperGlassBackground()
                .scrollEndHaptic()
                .overScrollTopAppBar(behavior)
                .nestedScroll(behavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = hyperPagePadding(),
                end = hyperPagePadding(),
                top = inner.calculateTopPadding() + 4.dp,
                // 底部留白比其它页略多：一是给底栏 / 手势条让位，二是让内容高度超过一屏，
                // LazyColumn 处于可滚动状态，Miuix 的弹性过滚（下拉回弹）才会生效 —— 与概览页一致。
                bottom = inner.calculateBottomPadding() + 140.dp,
            ),
        ) {
            // ------------------------------------------------ 颜色模式（样板红框 1）
            item {
                Column {
                    // 逐像素对照样本（KernelSU 主题页 ThemeModePreviews）：两张 1:1 示意卡 +
                    // 选中描边与强调色标题，卡片间距 4dp、整体上下左右留白与样本一致。
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp, bottom = 4.dp)
                            .selectableGroup(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        ThemeModePreview(
                            title = stringResource(R.string.theme_preview_light),
                            dark = false,
                            selected = !night,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                // 点卡片即切到对应手动模式（关闭跟随系统 / 流光溢彩）。
                                callbacks.setColorMode(ThemePrefs.COLOR_LIGHT)
                            },
                        )
                        ThemeModePreview(
                            title = stringResource(R.string.theme_preview_dark),
                            dark = true,
                            selected = night,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                callbacks.setColorMode(ThemePrefs.COLOR_DARK)
                            },
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    HyperCard {
                        HyperSwitchRow(
                            title = stringResource(R.string.row_follow_system),
                            summary = stringResource(R.string.theme_follow_system_summary),
                            checked = followSystem,
                            onCheckedChange = { enabled ->
                                callbacks.setColorMode(
                                    when {
                                        enabled -> ThemePrefs.COLOR_SYSTEM
                                        night -> ThemePrefs.COLOR_DARK
                                        else -> ThemePrefs.COLOR_LIGHT
                                    },
                                )
                            },
                        )
                        // 保留既有的「流光溢彩」模式（彩色渐变玻璃背景），与跟随系统相呼应。
                        HyperSwitchRow(
                            title = stringResource(R.string.theme_color_aurora),
                            summary = stringResource(R.string.theme_color_aurora_summary),
                            checked = auroraOn,
                            onCheckedChange = { enabled ->
                                callbacks.setColorMode(
                                    if (enabled) ThemePrefs.COLOR_AURORA else ThemePrefs.COLOR_SYSTEM,
                                )
                            },
                        )
                        HyperSwitchRow(
                            title = stringResource(R.string.theme_pure_black),
                            summary = stringResource(R.string.theme_pure_black_summary),
                            checked = themeState.pureBlack,
                            onCheckedChange = { callbacks.setPureBlack(it) },
                            // 流光溢彩开启时背景为彩色渐变，极黑模式不生效，开关置灰禁用（miuix 原生禁用态）。
                            enabled = !auroraOn,
                        )
                    }
                }
            }

            // ------------------------------------------------ 导航（样板红框 2）
            item {
                HyperSectionTitle(stringResource(R.string.section_nav))
                HyperCard {
                    HyperDropdownRow(
                        title = stringResource(R.string.row_floating_navbar),
                        summary = null,
                        options = navOptions,
                        selectedIndex = themeState.navStyle,
                        onSelect = { callbacks.setNavStyle(it) },
                    )
                }
            }

            // ------------------------------------------------ 返回手势（样板红框 3）
            item {
                HyperSectionTitle(stringResource(R.string.section_gesture))
                HyperCard {
                    HyperSwitchRow(
                        title = stringResource(R.string.row_predictive_back),
                        summary = stringResource(R.string.row_predictive_back_summary),
                        checked = themeState.predictiveBack,
                        onCheckedChange = { enabled ->
                            callbacks.setPredictiveBack(enabled)
                            recreateHandler.removeCallbacks(applyAndRecreate)
                            recreateHandler.postDelayed(applyAndRecreate, 220L)
                        },
                    )
                    HyperSwitchRow(
                        title = stringResource(R.string.row_swipe_back),
                        summary = stringResource(R.string.row_swipe_back_summary),
                        checked = themeState.swipeBack,
                        onCheckedChange = { enabled -> callbacks.setSwipeBack(enabled) },
                    )
                }
            }
        }
    }
}

/** 浅色 / 深色主题预览卡片：沿用样本（KernelSU `ThemeModePreview`）的实现。 */
@Composable
private fun ThemeModePreview(
    title: String,
    dark: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val accent = MiuixTheme.colorScheme.primary
    val haptics = rememberHyperHaptics()
    Card(
        modifier = modifier.selectable(
            selected = selected,
            interactionSource = null,
            indication = null,
            role = Role.RadioButton,
            onClick = {
                haptics.click()
                onClick()
            },
        ),
        cornerRadius = 26.dp,
        insideMargin = PaddingValues(bottom = 6.dp),
        colors = CardDefaults.defaultColors(color = Color.Transparent),
    ) {
        ThemeModeIllustration(
            dark = dark,
            modifier = Modifier
                .fillMaxWidth()
                .squircleBorder(3.dp, if (selected) accent else Color.Transparent, 26.dp)
                .padding(6.dp),
        )
        Text(
            text = title,
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 8.dp),
            color = if (selected) accent else MiuixTheme.colorScheme.onSurfaceSecondary,
            style = MiuixTheme.textStyles.body2,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
        )
    }
}

/**
 * 预览示意图（KernelSU `ThemeModeIllustration` 的 1:1 对照移植）：
 * 蓝紫到天蓝的竖直渐变底 + 两块半透明面板 + 每组两条文字占位条。
 * 浅色 / 深色只体现在面板与文字条的叠色上（浅色：白色面板 + 深蓝字条；深色：黑色面板 + 白字条）。
 */
@Composable
private fun ThemeModeIllustration(dark: Boolean, modifier: Modifier = Modifier) {
    val gradient = remember { Brush.verticalGradient(listOf(Color(0xFF406EFF), Color(0xFF55B9FA))) }
    val panelColor = if (dark) Color.Black.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.2f)
    val lineColor = if (dark) Color.White.copy(alpha = 0.35f) else Color(0xFF285ABC).copy(alpha = 0.6f)
    Canvas(
        modifier = modifier
            .aspectRatio(1f)
            .squircleClip(20.dp),
    ) {
        drawRect(brush = gradient)
        val illustrationWidth = size.width
        val start = (size.width - illustrationWidth) / 2f
        val unitX = illustrationWidth / 680f
        val unitY = size.height / 680f
        val cornerUnit = minOf(unitX, unitY)
        repeat(2) { panel ->
            val top = 148f + 208f * panel
            drawRoundRect(
                color = panelColor,
                topLeft = Offset(start + 48f * unitX, top * unitY),
                size = Size(584f * unitX, 176f * unitY),
                cornerRadius = CornerRadius(44f * cornerUnit),
            )
            repeat(2) { line ->
                drawRoundRect(
                    color = lineColor,
                    topLeft = Offset(start + 112f * unitX, (top + 52f + 48f * line) * unitY),
                    size = Size((if (line == 0) 460f else 312f) * unitX, 24f * unitY),
                    cornerRadius = CornerRadius(12f * cornerUnit),
                )
            }
        }
    }
}
