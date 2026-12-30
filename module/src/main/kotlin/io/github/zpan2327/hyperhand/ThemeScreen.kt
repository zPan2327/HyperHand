package io.github.zpan2327.hyperhand

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.zpan2327.hyperhand.theme.ThemePrefs
import io.github.zpan2327.hyperhand.theme.rememberScrollEdgeHaptic
import kotlinx.coroutines.flow.distinctUntilChanged
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * 主题页滚动位置跨 Activity 重建记忆：
 * 切换「预测性返回」需要重建 Activity（隐藏开关只对新 Activity 生效），
 * 若不记住滚动位置，重建后页面会瞬间跳回顶部，观感就是“抖一下”。
 */
private object ThemeScrollMemory {
    var index: Int = 0
    var offset: Int = 0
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
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())
    val barBackdrop = rememberLayerBackdrop(backgroundColor = colors.bg)
    val edgeHaptic = rememberScrollEdgeHaptic()

    // 滚动位置持久化，重建后回到同一位置。
    LaunchedEffect(scroll) {
        snapshotFlow { scroll.firstVisibleItemIndex to scroll.firstVisibleItemScrollOffset }
            .distinctUntilChanged()
            .collect { (index, offset) ->
                ThemeScrollMemory.index = index
                ThemeScrollMemory.offset = offset
            }
    }

    // 预测性返回开关：ApplicationInfo 隐藏开关只在新 Activity 读取，必须重建；
    // 等 Switch 自身动画播完再零转场原地重建，同时保留滚动位置。
    val recreateHandler = remember { Handler(Looper.getMainLooper()) }
    val applyAndRecreate = remember(activity, context, scroll) {
        Runnable {
            ThemeScrollMemory.index = scroll.firstVisibleItemIndex
            ThemeScrollMemory.offset = scroll.firstVisibleItemScrollOffset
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
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(barBackdrop)
                .hyperGlassBackground()
                .nestedScroll(behavior.nestedScrollConnection)
                .then(edgeHaptic),
            contentPadding = PaddingValues(
                start = hyperPagePadding(),
                end = hyperPagePadding(),
                top = inner.calculateTopPadding() + 4.dp,
                bottom = inner.calculateBottomPadding() + 106.dp,
            ),
        ) {
            // ------------------------------------------------ 颜色模式（样板红框 1）
            item {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ThemePreviewCard(
                            title = stringResource(R.string.theme_preview_light),
                            darkPreview = false,
                            selected = !night,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                // 点卡片即切到对应手动模式（关闭跟随系统 / 流光溢彩）。
                                callbacks.setColorMode(ThemePrefs.COLOR_LIGHT)
                            },
                        )
                        ThemePreviewCard(
                            title = stringResource(R.string.theme_preview_dark),
                            darkPreview = true,
                            selected = night,
                            modifier = Modifier.weight(1f),
                            onClick = {
                                callbacks.setColorMode(ThemePrefs.COLOR_DARK)
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    HyperCard {
                        HyperSwitchRow(
                            title = stringResource(R.string.row_follow_system),
                            summary = null,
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

/** 浅色 / 深色主题预览卡片（样板红框 1 的两张卡片）。 */
@Composable
private fun ThemePreviewCard(
    title: String,
    darkPreview: Boolean,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val colors = hyperColors
    val shape = RoundedCornerShape(22.dp)
    val gradient = if (darkPreview) {
        Brush.verticalGradient(listOf(Color(0xFF2B4A9C), Color(0xFF4C86E8)))
    } else {
        Brush.verticalGradient(listOf(Color(0xFF6CA8F8), Color(0xFF9DC9FF)))
    }
    val innerCard = if (darkPreview) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.30f)
    val lineStrong = if (darkPreview) Color(0xFF90B8F7) else Color(0xFF5E93E8)
    val lineSoft = if (darkPreview) Color.White.copy(alpha = 0.45f) else Color(0xFF4F82DA)

    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(142.dp)
                .clip(shape)
                .background(gradient)
                .border(
                    width = if (selected) 3.dp else 1.dp,
                    color = if (selected) colors.primary else Color.White.copy(alpha = 0.35f),
                    shape = shape,
                )
                .hyperPressable(onClick = onClick, pressScale = 0.97f, shape = shape),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                repeat(2) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .clip(RoundedCornerShape(14.dp))
                            .background(innerCard)
                            .padding(horizontal = 12.dp),
                        contentAlignment = Alignment.CenterStart,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Box(
                                Modifier
                                    .fillMaxWidth(0.55f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(lineStrong),
                            )
                            Box(
                                Modifier
                                    .fillMaxWidth(0.82f)
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(lineSoft),
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = title,
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) colors.primary else colors.summary,
        )
    }
}
