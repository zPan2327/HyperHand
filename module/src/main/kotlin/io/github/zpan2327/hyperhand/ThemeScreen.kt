package io.github.zpan2327.hyperhand

import android.os.Handler
import android.os.Looper
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.MiuixScrollBehavior
import top.yukonga.miuix.kmp.basic.rememberTopAppBarState
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * 「主题」二级页面：颜色模式 + 导航样式，均通过 miuix 下拉菜单选择。
 *
 * - 颜色模式：浅色模式 / 深色模式 / 跟随系统 / 流光溢彩（彩色渐变玻璃背景）；
 * - 导航样式：IOS（3.5.1 液态玻璃底栏）/ 默认（miuix OS4 Glass 底栏）。
 *
 * 选项改动即时生效并写入 [io.github.zpan2327.hyperhand.theme.ThemePrefs]，由 [HyperTheme]
 * 重组整套界面与底栏。
 */
@Composable
fun ThemeScreen(onBack: () -> Unit) {
    val themeState = LocalHyperThemeState.current
    val callbacks = LocalHyperThemeCallbacks.current
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scroll = rememberLazyListState()
    val behavior = MiuixScrollBehavior(rememberTopAppBarState())
    val barBackdrop = rememberLayerBackdrop(backgroundColor = hyperColors.bg)

    // 预测性返回开关的生效方式：ApplicationInfo 的隐藏开关只在新创建的 Activity 里读取，
    // 所以切换后必须重建当前 Activity。直接在点击回调里同步 recreate() 会打断 Switch
    // 自身的滑块动画并触发窗口转场，观感就是页面“抖一下”；这里等 Switch 动画播完（约 200ms）
    // 再零转场（HyperHandActivity 已关闭 Activity 转场动画）原地重建，页面内容原样恢复。
    val recreateHandler = remember { Handler(Looper.getMainLooper()) }
    val applyAndRecreate = remember(activity, context) {
        Runnable {
            PredictiveBack.sync(context)
            activity?.recreate()
        }
    }
    DisposableEffect(activity) {
        onDispose { recreateHandler.removeCallbacks(applyAndRecreate) }
    }

    // 下拉选项顺序与 ThemePrefs 常量一一对应。
    val colorOptions = listOf(
        stringResource(R.string.theme_color_light),
        stringResource(R.string.theme_color_dark),
        stringResource(R.string.theme_color_system),
        stringResource(R.string.theme_color_aurora),
    )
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
                .nestedScroll(behavior.nestedScrollConnection),
            contentPadding = PaddingValues(
                start = hyperPagePadding(),
                end = hyperPagePadding(),
                top = inner.calculateTopPadding() + 4.dp,
                bottom = inner.calculateBottomPadding() + 106.dp,
            ),
        ) {
            item {
                HyperSectionTitle(stringResource(R.string.section_color_mode))
                HyperCard {
                    HyperDropdownRow(
                        title = stringResource(R.string.row_color_mode),
                        summary = stringResource(R.string.row_color_mode_summary),
                        options = colorOptions,
                        selectedIndex = themeState.colorMode,
                        onSelect = { callbacks.setColorMode(it) },
                    )
                }
            }

            item {
                HyperSectionTitle(stringResource(R.string.section_nav_style))
                HyperCard {
                    HyperDropdownRow(
                        title = stringResource(R.string.row_nav_style),
                        summary = stringResource(R.string.row_nav_style_summary),
                        options = navOptions,
                        selectedIndex = themeState.navStyle,
                        onSelect = { callbacks.setNavStyle(it) },
                    )
                }
            }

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
                }
            }
        }
    }
}
