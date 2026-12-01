package io.github.zpan2327.hyperhand

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import io.github.zpan2327.hyperhand.glass.HyperGlassNavBar
import io.github.zpan2327.hyperhand.glass.rememberHyperNavItems
import kotlinx.coroutines.launch
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * **全 Compose 的新入口**（迁移期与旧的 [MainActivity] 并存，互不干扰）。
 *
 * ## 为什么必须并存而不是逐步替换
 *
 * 实测确认了一条硬约束（详见 docs/UI_AUDIT.md）：
 *
 * - 旧底栏 `ViewBackdrop` 用 `contentHost.draw(softwareCanvas)` 把整页画进**软件位图**采样。
 *   页面一旦是 Compose，软件画布上就会出现 Compose 的 `GraphicsLayer` 与 miuix 的
 *   RuntimeShader → `Software rendering doesn't support RuntimeShader` 直接崩溃。
 * - 新底栏 `LayerBackdrop` 用 `GraphicsLayer.record` 录**Compose 绘制内容**，
 *   实测**采不到 `AndroidView` 里的原生 View**（胶囊后面放一块粉色原生 TextView，
 *   玻璃里完全映不出粉色）。
 *
 * 也就是说「页面技术栈」和「底栏采样方式」必须配套：
 * View 页面 → `ViewBackdrop`；Compose 页面 → `LayerBackdrop`。**两者不能混用。**
 *
 * 所以迁移只能按「整套替换」推进：这个 Activity 内三页全部 Compose + 新底栏，
 * 旧 `MainActivity` 保持 View + 旧底栏，各自自洽、各自可跑，迁完再切启动入口。
 *
 * ## 当前进度
 *
 * - 概览：Compose（[OverviewPage]）
 * - 设置 / 关于：占位，仍在旧入口
 * - 折叠标题栏：[CollapsingTopBar]（未含条体底下那层 18dp 模糊）
 * - 底栏：[HyperGlassNavBar] + `rememberLayerBackdrop`，真实采样
 *
 * 启动：
 * ```
 * adb shell am start -n io.github.zpan2327.hyperhand/.HyperHandActivity
 * ```
 */
class HyperHandActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        DebugFlags.appContext = applicationContext
        enableEdgeToEdge()
        actionBar?.hide()
        val overviewVm = ViewModelProvider(this)[OverviewViewModel::class.java]
        val settingsVm = ViewModelProvider(this)[SettingsViewModel::class.java]

        pushState(overviewVm)
        // 开关在别处被改动时要跟上。盯 Settings.Global 的**真实写入**而不是保存广播：
        // 保存是异步广播，App 发完立刻读往往还是旧值。
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                pushState(overviewVm)
            }
        }
        for (key in arrayOf(Cfg.K_ENABLED, Cfg.K_SLIDE_ENABLED)) {
            contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        }

        setContent {
            HyperTheme {
                HyperHandApp(
                    overviewVm = overviewVm,
                    settingsVm = settingsVm,
                    startPage = intent?.getIntExtra("page", 0) ?: 0,
                    onOpenKeyMapping = {
                        startActivity(
                            android.content.Intent(this, io.github.zpan2327.hyperhand.smartkey.SmartKeyActivity::class.java),
                        )
                    },
                )
            }
        }
    }

    /**
     * 把「当前配置 + 注入状态」推给 ViewModel。
     *
     * 这里的判定是 `MainActivity.statusLevel()` 的无广播版本：总开关关 → 0；
     * 有心跳 → 2；否则 1。主动探测（往 SystemUI / 桌面发 `ACTION_SET/probe`）
     * 属于宿主业务，暂不搬过来 —— 所以本入口在「LSPosed 已禁用但旧心跳仍在」的
     * 边界情况下可能显示得比实际乐观，正式切换入口前要一并补上。
     */
    private fun pushState(vm: OverviewViewModel) {
        val cfg = Cfg.get(this)
        val alive = maxOf(
            Cfg.aliveTs(this, Cfg.K_ALIVE_SYSUI),
            Cfg.aliveTs(this, Cfg.K_ALIVE_LAUNCHER),
        )
        val status = when {
            !cfg.enabled -> 0
            alive > 0 -> 2
            else -> 1
        }
        vm.update(status, cfg.enabled, cfg.slideEnabled)
    }
}

@Composable
private fun HyperHandApp(
    overviewVm: OverviewViewModel,
    settingsVm: SettingsViewModel,
    onOpenKeyMapping: () -> Unit,
    startPage: Int = 0,
) {
    val colors = hyperColors
    val density = LocalDensity.current
    val context = LocalContext.current
    // 与 SonyPods BarBlurHost 一致：录制层先铺底色再录内容。空白处是纯底色而不是透明，
    // 玻璃合成后与页面背景完全同色 —— 否则条体/胶囊静止时比背景深 1 级，交界出一道淡痕。
    val backdrop = rememberLayerBackdrop {
        drawRect(colors.bg)
        drawContent()
    }
    val pagerState = rememberPagerState(initialPage = startPage.coerceIn(0, 2), pageCount = { 3 })
    val scope = rememberCoroutineScope()
    val overview by overviewVm.state.collectAsState()
    val settings by settingsVm.values.collectAsState()
    // 底栏的选中态只跟 pagerState.currentPage 走；拖动/弹簧由底栏内部负责。
    // （上游 LiquidBottomTabs 也是这个契约：只有 selectedIndex，没有连续位置入口。）
    var confirmRestart by remember { mutableStateOf(false) }
    var restartStatus by remember { mutableStateOf("") }
    // 顶部只认状态栏（小米 14 上 mandatorySystemGestures.top 是 170px ≠ 状态栏 134px，
    // 取并集会让内容整体下移 12dp）；底部取 systemBars 与 systemGestures 的较大值
    // （Android 15+ 手势导航下 systemBars.bottom 可能返回 0）。
    val statusPx = with(density) { WindowInsets.statusBars.getTop(this) }
    val bottomPx = with(density) {
        maxOf(WindowInsets.systemBars.getBottom(this), WindowInsets.systemGestures.getBottom(this))
    }

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        HorizontalPager(
            state = pagerState,
            // SonyPods MainTabs.kt 同款：预加载左右相邻页。默认 0 时，首次横滑到设置页要
            // 即时组合几十个配置项 + 玻璃背板，输入到首帧绘制之间会卡一下 —— 主观就是
            // "左右滑动灵敏度低、发黏"。预加载后相邻页已就绪，滑动从第一帧就跟手。
            beyondViewportPageCount = 1,
            // 整块 pager 内容被录进 backdrop，玻璃从这里面取样。
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(backdrop),
        ) { page ->
            when (page) {
                0 -> OverviewPage(
                    state = overview,
                    statusInsetPx = statusPx,
                    bottomInsetPx = bottomPx,
                    onOpenSettings = {
                        scope.launch { pagerState.animateScrollToPage(1) }
                    },
                    onRestart = { confirmRestart = true },
                )

                1 -> SettingsScreen(
                    values = settings,
                    vm = settingsVm,
                    statusInsetPx = statusPx,
                    bottomInsetPx = bottomPx,
                    onOpenKeyMapping = onOpenKeyMapping,
                    onRequestRestart = { confirmRestart = true },
                )

                else -> AboutScreen(
                    statusInsetPx = statusPx,
                    bottomInsetPx = bottomPx,
                    onOpenCredits = {
                        context.startActivity(
                            android.content.Intent(context, io.github.zpan2327.hyperhand.credits.CreditsActivity::class.java),
                        )
                    },
                )
            }
        }

        if (DebugFlags.navBar) {
            HyperGlassNavBar(
                items = rememberHyperNavItems(),
                // selectedIndex 只负责选中态语义；指示器的连续运动由 position 逐帧跟随
                // pager 的连续位置（currentPage + offsetFraction 是连续量）。
                selectedIndex = pagerState.settledPage,
                onItemClick = { scope.launch { pagerState.animateScrollToPage(it) } },
                backdrop = backdrop,
                position = { pagerState.currentPage + pagerState.currentPageOffsetFraction },
                // 显式给出底部让位，避免组件内部在「insets 还没到」时走 36dp 兜底、
                // 之后又换成 8dp + inset 造成的整条底栏位移。
                bottomPadding = maxOf(with(density) { bottomPx.toDp() }, 28.dp) + 8.dp,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp),
                accent = colors.primary,
                isDark = colors.night,
            )
        }
    }

    if (confirmRestart) {
        RestartConfirmDialog(
            onDismiss = { confirmRestart = false },
            onConfirm = { picked ->
                confirmRestart = false
                scope.launch {
                    performScopeRestart(context, picked) { msg -> restartStatus = msg }
                }
            },
        )
    }
}

/**
 * 临时性能排查开关（`adb shell settings put global hh_debug_flags <bitmask>`）。
 *
 * 只在排查期使用，定位完各层玻璃的真实成本后删除。
 * - bit0 = 1：不渲染液态底栏
 * - bit1 = 2：顶栏不挂 textureBlur（纯色条体）
 */
internal object DebugFlags {
    private val flags: Int by lazy {
        runCatching {
            android.provider.Settings.Global.getInt(
                appContext.contentResolver,
                "hh_debug_flags",
                0,
            )
        }.getOrDefault(0)
    }

    val navBar: Boolean get() = flags and 1 == 0
    val topBarBlur: Boolean get() = flags and 2 == 0

    /** Settings.Global 需要在没有 Context 的地方拿到 resolver；Application 由宿主注入。 */
    lateinit var appContext: android.content.Context
}
