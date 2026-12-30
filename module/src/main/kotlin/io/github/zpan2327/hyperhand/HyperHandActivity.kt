package io.github.zpan2327.hyperhand

import android.database.ContentObserver
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.util.fastFirstOrNull
import kotlin.math.abs
import kotlin.math.hypot
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import io.github.zpan2327.hyperhand.credits.CreditsScreen
import io.github.zpan2327.hyperhand.glass.HyperGlassNavBar
import io.github.zpan2327.hyperhand.glass.HyperIosNavBar
import io.github.zpan2327.hyperhand.glass.rememberHyperIosNavItems
import io.github.zpan2327.hyperhand.glass.rememberHyperNavItems
import io.github.zpan2327.hyperhand.smartkey.SkAppPickResult
import io.github.zpan2327.hyperhand.smartkey.SkAppPickerScreen
import io.github.zpan2327.hyperhand.smartkey.SkConditionPickerScreen
import io.github.zpan2327.hyperhand.smartkey.SkEditRuleScreen
import io.github.zpan2327.hyperhand.smartkey.SkHomeScreen
import io.github.zpan2327.hyperhand.smartkey.SkNavSession
import io.github.zpan2327.hyperhand.smartkey.SkStatusScreen
import io.github.zpan2327.hyperhand.smartkey.data.Condition
import io.github.zpan2327.hyperhand.smartkey.data.ConditionType
import io.github.zpan2327.hyperhand.theme.ThemePrefs
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import top.yukonga.miuix.kmp.basic.Scaffold
import top.yukonga.miuix.kmp.nav.core.NavDisplay
import top.yukonga.miuix.kmp.nav.core.NavDisplayEffects
import top.yukonga.miuix.kmp.nav.core.NavKey
import top.yukonga.miuix.kmp.nav.core.rememberNavSystemCornerRadius
import top.yukonga.miuix.kmp.nav.transition.NavSwipeDirection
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
/**
 * 页面吸附曲线：全局唯一。
 *
 * LSPosed 实测翻页用 15 帧（≈500ms）；Pager 默认 spring(stiffness 400) 只有 13 帧（433ms），
 * 主观"唰一下就过去"。stiffness 320 ≈ 500ms。
 *
 * 必须**手势和点击共用**：之前只给手势松手传了这条曲线，点底栏 tab 走默认值，
 * 于是"滑动速度刚好、点一下却嗖地过去"。
 */
private val PageSnapSpec = spring<Float>(dampingRatio = 1f, stiffness = 320f)

/**
 * 主导航路由：三页主界面与全部二级页面都挂在同一个 Miuix `NavDisplay` 栈里。
 *
 * 之前主题页走 NavDisplay、引用页与按键映射各页是独立 Activity（系统窗口转场），两套动画
 * 观感不一致；现在全部二级页面共用默认的 `NavTransitions.MiuixDefault` 转场与预测性返回。
 */
private data object RouteMain : NavKey

private data object RouteTheme : NavKey

private data object RouteCredits : NavKey

private data object RouteSkHome : NavKey

private data object RouteSkStatus : NavKey

private data class RouteSkEdit(val token: Long, val ruleId: String?) : NavKey

private data class RouteSkCondition(val editToken: Long) : NavKey

private data class RouteSkAppPicker(
    val conditionTypeId: String,
    val selected: List<String>,
    val pinSelected: Boolean,
    val editToken: Long,
    val appIndex: Int,
    val fromCondition: Boolean,
) : NavKey

private const val STATE_NAV_STACK = "hh_nav_stack"

/** 路由序列化：Activity 重建（配置变更 / 切换预测性返回）后恢复整条导航栈。 */
private fun encodeRoute(key: NavKey): String = when (key) {
    RouteMain -> "main"
    RouteTheme -> "theme"
    RouteCredits -> "credits"
    RouteSkHome -> "sk_home"
    RouteSkStatus -> "sk_status"
    is RouteSkEdit -> JSONObject().apply {
        put("t", "sk_edit"); put("token", key.token); put("ruleId", key.ruleId ?: JSONObject.NULL)
    }.toString()
    is RouteSkCondition -> JSONObject().apply {
        put("t", "sk_cond"); put("token", key.editToken)
    }.toString()
    is RouteSkAppPicker -> JSONObject().apply {
        put("t", "sk_app"); put("type", key.conditionTypeId); put("sel", JSONArray(key.selected))
        put("pin", key.pinSelected); put("token", key.editToken); put("idx", key.appIndex)
        put("fromCond", key.fromCondition)
    }.toString()
    else -> ""
}

private fun decodeRoute(raw: String): NavKey? {
    if (raw.isEmpty()) return null
    if (!raw.startsWith("{")) {
        return when (raw) {
            "main" -> RouteMain
            "theme" -> RouteTheme
            "credits" -> RouteCredits
            "sk_home" -> RouteSkHome
            "sk_status" -> RouteSkStatus
            else -> null
        }
    }
    return runCatching {
        val o = JSONObject(raw)
        when (o.getString("t")) {
            "sk_edit" -> RouteSkEdit(
                token = o.getLong("token"),
                ruleId = if (o.isNull("ruleId")) null else o.getString("ruleId"),
            )
            "sk_cond" -> RouteSkCondition(o.getLong("token"))
            "sk_app" -> {
                val arr = o.optJSONArray("sel")
                val selected = buildList { if (arr != null) for (i in 0 until arr.length()) add(arr.getString(i)) }
                RouteSkAppPicker(
                    conditionTypeId = o.getString("type"),
                    selected = selected,
                    pinSelected = o.optBoolean("pin", false),
                    editToken = o.getLong("token"),
                    appIndex = o.optInt("idx", -1),
                    fromCondition = o.optBoolean("fromCond", false),
                )
            }
            else -> null
        }
    }.getOrNull()
}

class HyperHandActivity : ComponentActivity() {

    /** 全局导航栈（主界面 + 所有二级页面），与 NavDisplay 共用同一实例；重建时从 saved state 恢复。 */
    private lateinit var backStack: SnapshotStateList<NavKey>

    override fun onCreate(savedInstanceState: Bundle?) {
        HyperBarMetrics.markActivityCreated()
        // 预测性返回开关只对新创建的 Activity 生效：要在 super.onCreate 之前同步给 ApplicationInfo。
        PredictiveBack.sync(application)
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        actionBar?.hide()
        // 窗口背景与当前主题底色保持一致：重建 Activity（如切换预测性返回）时首帧不闪白/闪黑。
        val bgNight = ThemePrefs.isNight(this)
        val bgColor = when {
            ThemePrefs.colorMode(this) == ThemePrefs.COLOR_AURORA ->
                if (bgNight) 0xFF0E1014.toInt() else 0xFFF7F8FC.toInt()
            bgNight -> if (ThemePrefs.pureBlack(this)) 0xFF000000.toInt() else 0xFF242424.toInt()
            else -> 0xFFF7F7F7.toInt()
        }
        HyperLog.init(applicationContext)
        val appVer = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrDefault("?")
        HyperLog.i("App", "Activity onCreate (cold=${savedInstanceState == null}, version=$appVer, model=${android.os.Build.MODEL}, sdk=${android.os.Build.VERSION.SDK_INT})")
        window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(bgColor))
        // 所有二级页面都走 Activity 内的 Miuix NavDisplay 转场，不再需要系统窗口动画；
        // 关掉 Activity 转场后，主题页切换预测性返回时的原地重建也不会出现窗口缩放/淡入的“抖动”。
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            overrideActivityTransition(OVERRIDE_TRANSITION_OPEN, 0, 0)
            overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
        }
        val overviewVm = ViewModelProvider(this)[OverviewViewModel::class.java]
        val settingsVm = ViewModelProvider(this)[SettingsViewModel::class.java]

        backStack = mutableStateListOf<NavKey>().apply {
            savedInstanceState?.getStringArrayList(STATE_NAV_STACK)
                ?.forEach { raw -> decodeRoute(raw)?.let(::add) }
            if (isEmpty()) {
                add(RouteMain)
                if (intent?.getBooleanExtra("theme", false) == true) add(RouteTheme)
            }
        }

        overviewVmRef = overviewVm
        ModuleStatusEvaluator.ensureRegistered(applicationContext)
        pushState(overviewVm)
        // 开关在别处被改动时要跟上。盯 Settings.Global 的**真实写入**而不是保存广播：
        // 保存是异步广播，App 发完立刻读往往还是旧值。
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                // Cfg.get() 有 800ms 缓存：不清掉的话观察者回调里读到的还是旧快照，
                // 表现就是"改了开关，概览页有时不刷新、有时慢一拍"。
                Cfg.invalidate()
                pushState(overviewVm)
            }
        }
        for (key in arrayOf(Cfg.K_ENABLED, Cfg.K_SLIDE_ENABLED)) {
            contentResolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        }

        setContent {
            io.github.zpan2327.hyperhand.smartkey.ui.ProvideSkHaptics {
                HyperTheme {
                    HyperHandApp(
                        backStack = backStack,
                        overviewVm = overviewVm,
                        settingsVm = settingsVm,
                        startPage = intent?.getIntExtra("page", 0) ?: 0,
                    )
                }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (::backStack.isInitialized) {
            outState.putStringArrayList(STATE_NAV_STACK, ArrayList(backStack.map(::encodeRoute)))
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
    private val statusMainHandler = Handler(Looper.getMainLooper())
    private val statusEvaluating = java.util.concurrent.atomic.AtomicBoolean(false)
    private var overviewVmRef: OverviewViewModel? = null
    @Volatile private var lastLoggedStatus = -99
    @Volatile private var lastLoggedStatusDetail = ""

    private val statusRefreshRunnable = object : Runnable {
        override fun run() {
            overviewVmRef?.let { pushState(it) }
            statusMainHandler.postDelayed(this, 5_000L)
        }
    }

    override fun onResume() {
        super.onResume()
        statusMainHandler.removeCallbacks(statusRefreshRunnable)
        statusMainHandler.postDelayed(statusRefreshRunnable, 5_000L)
        overviewVmRef?.let { pushState(it) }
    }

    override fun onPause() {
        super.onPause()
        statusMainHandler.removeCallbacks(statusRefreshRunnable)
    }

    /**
     * 刷新概览状态卡：四条件判定（HyperOS 3/4、LSPosed API 102、模块已启用、三作用域勾选生效）
     * 涉及 LSPosed 数据库读取与各进程广播往返，放到后台线程执行，避免阻塞主线程。
     */
    private fun pushState(vm: OverviewViewModel) {
        overviewVmRef = vm
        val cfg = Cfg.get(this)
        if (!statusEvaluating.compareAndSet(false, true)) return
        val app = applicationContext
        Thread {
            val (status, detail) = try {
                ModuleStatusEvaluator.evaluate(app)
            } catch (t: Throwable) {
                OverviewViewModel.STATUS_TIMEOUT to "evaluate error: $t"
            }
            statusMainHandler.post {
                statusEvaluating.set(false)
                if (status != lastLoggedStatus || detail != lastLoggedStatusDetail) {
                    lastLoggedStatus = status
                    lastLoggedStatusDetail = detail
                    HyperLog.i("Status", "overview status=$status ($detail)")
                }
                vm.update(status, cfg.enabled, cfg.slideEnabled)
            }
        }.start()
    }
}

@Composable
private fun HyperHandApp(
    backStack: SnapshotStateList<NavKey>,
    overviewVm: OverviewViewModel,
    settingsVm: SettingsViewModel,
    startPage: Int = 0,
) {
    val colors = hyperColors
    val themeState = LocalHyperThemeState.current
    val density = LocalDensity.current
    val context = LocalContext.current
    // 按键映射流程的页间结果/数据版本；只活在本次 Activity 生命周期内。
    val skSession = remember { SkNavSession() }
    // 编辑页路由的非零令牌：保证每次进入编辑页在 NavDisplay 里都是独立条目（含草稿保存态）。
    val editTokens = remember { longArrayOf(System.nanoTime()) }
    val nextEditToken: () -> Long = { ++editTokens[0] }
    // 与 SonyPods BarBlurHost 一致：录制层先铺底色再录内容。空白处是纯底色而不是透明，
    // 玻璃合成后与页面背景完全同色 —— 否则条体/胶囊静止时比背景深 1 级，交界出一道淡痕。
    val backdrop = rememberLayerBackdrop(backgroundColor = colors.bg)
    val pagerState = rememberPagerState(initialPage = startPage.coerceIn(0, 2), pageCount = { 3 })
    // 底栏选中态的唯一来源。
    //
    // 直接用 `pagerState.currentPage` 时，"概览 → 关于"这种跨页跳转会出问题：
    // 页面动画途中 currentPage 必然经过 1（设置），selectedIndex 于是连续变 0→1→2，
    // 底栏内部每次变化都 `animateToValue`，而 Animatable 的 MutatorMutex 会取消上一个
    // 动画 —— 指示器先朝"设置"走一截、被打断、再拐向"关于"，看起来就是抽搐。
    //
    // 拆成两条路径，保证"一次跳转只有一个目标值"：
    // - 点击底栏：直接写最终目标页，动画期间屏蔽 currentPage 的干扰；
    // - 手势拖动：仍按「过半即刷新」跟 currentPage（一次最多翻一页，不会跨页）。
    var navIndex by remember { mutableIntStateOf(pagerState.currentPage) }
    var clickTarget by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(pagerState.currentPage, clickTarget) {
        if (clickTarget == null && navIndex != pagerState.currentPage) {
            navIndex = pagerState.currentPage
        }
    }
    // 兜底：页面落到点击目标后就解除屏蔽（动画被打断时也能恢复）。
    LaunchedEffect(pagerState.settledPage) {
        if (clickTarget != null && pagerState.settledPage == clickTarget) clickTarget = null
    }
    val scope = rememberCoroutineScope()
    // 概览页统计卡 → 设置页对应分区锚点（消费后清空，允许再次点击同一张卡）。
    var settingsTarget by remember { mutableStateOf<SettingsSection?>(null) }
    // 主界面停在设置页 / 关于页时，系统返回先回到概览页，而不是直接退出桌面。
    // 二级页面（栈深 > 1）的返回由 NavDisplay 自己处理（含预测性返回手势）。
    BackHandler(enabled = backStack.size <= 1 && pagerState.currentPage != 0) {
        scope.launch { pagerState.animateScrollToPage(0, animationSpec = PageSnapSpec) }
    }
    val overview by overviewVm.state.collectAsState()
    val settings by settingsVm.values.collectAsState()
    // 重启作用域快捷操作：概览页下拉菜单使用。
    val restartScopes: (Set<String>) -> Unit = { picked ->
        scope.launch {
            performScopeRestart(context, picked) { }
        }
    }
    // 顶部只认状态栏（小米 14 上 mandatorySystemGestures.top 是 170px ≠ 状态栏 134px，
    // 取并集会让内容整体下移 12dp）；底部取 systemBars 与 systemGestures 的较大值
    // （Android 15+ 手势导航下 systemBars.bottom 可能返回 0）。
    val statusPx = with(density) { WindowInsets.statusBars.getTop(this) }
    val bottomPx = with(density) {
        maxOf(WindowInsets.systemBars.getBottom(this), WindowInsets.systemGestures.getBottom(this))
    }

    // 全局导航栈由 Activity 持有（重建时恢复）；这里只负责弹栈。
    // 所有二级页面（主题 / 引用 / 按键映射各页）都走 NavDisplay 默认的 MiuixDefault 转场 +
    // NavDisplayEffects 圆角裁切，进入、退出、预测性返回动画完全一致。
    val popRoute: () -> Unit = {
        if (backStack.size > 1) backStack.removeAt(backStack.lastIndex)
    }
    // 二级页面横移返回手势：按主题页「横移返回手势」开关决定是否启用 NavDisplay 的 swipe-dismiss。
    val swipeDismiss = if (themeState.swipeBack) {
        NavSwipeDirection.LeftToRight
    } else {
        NavSwipeDirection.None
    }

    // 外层透明 Scaffold：提供根级 MiuixPopupHost，页面里的 GlassDialog 渲染在悬浮底栏之上，
    // 不会再出现对话框被底栏盖住的问题（各页面内层 Scaffold 的弹层会汇入这个根宿主）。
    Scaffold(
        containerColor = Color.Transparent,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
    ) {
        HyperGlassMenuHost {
        NavDisplay(
            backStack = backStack,
            onBack = popRoute,
            effects = NavDisplayEffects(
                cornerClipRadius = rememberNavSystemCornerRadius(),
            ),
        ) {
            entry<RouteMain> {
                Box(Modifier.fillMaxSize().hyperGlassBackground()) {
                    HyperPager(
                        state = pagerState,
                        // 整块 pager 内容被录进 backdrop，玻璃从这里面取样。
                        modifier = Modifier
                            .fillMaxSize()
                            .layerBackdrop(backdrop),
                    ) { page ->
                        when (page) {
                            0 -> OverviewPage(
                                // 开关状态直接取设置页的 StateFlow：设置页写入是即时的，
                                // 不再依赖"广播 → SystemUI 模块写 Settings.Global → ContentObserver"
                                // 这条链路（模块没跑、广播丢了都会断，概览页就停在旧值）。
                                state = overview.copy(
                                    enabled = settings.enabled,
                                    slideEnabled = settings.slideEnabled,
                                ),
                                statusInsetPx = statusPx,
                                bottomInsetPx = bottomPx,
                                onOpenSettings = { target ->
                                    settingsTarget = target
                                    scope.launch { pagerState.animateScrollToPage(1, animationSpec = PageSnapSpec) }
                                },
                                onRestartScopes = restartScopes,
                            )

                            1 -> SettingsScreen(
                                values = settings,
                                vm = settingsVm,
                                statusInsetPx = statusPx,
                                bottomInsetPx = bottomPx,
                                onOpenKeyMapping = { backStack.add(RouteSkHome) },
                                onOpenTheme = { backStack.add(RouteTheme) },
                                scrollTarget = settingsTarget,
                                onScrollTargetConsumed = { settingsTarget = null },
                                // 锚点先切页、等切页停稳后再滚：滚动与切页动画错开，落点才准。
                                active = pagerState.currentPage == 1 && !pagerState.isScrollInProgress,
                                moduleActive = overview.status == OverviewViewModel.STATUS_ACTIVE,
                            )

                            else -> AboutScreen(
                                statusInsetPx = statusPx,
                                bottomInsetPx = bottomPx,
                                active = pagerState.currentPage == 2,
                                onOpenCredits = { backStack.add(RouteCredits) },
                            )
                        }
                    }

                    if (themeState.navStyle == ThemePrefs.NAV_IOS) {
                        // IOS 导航样式：3.5.1 / SonyPods 同款液态玻璃底栏（真实折射 + 镜面高光）。
                        HyperIosNavBar(
                            items = rememberHyperIosNavItems(),
                            selectedIndex = navIndex,
                            onItemClick = { target ->
                                clickTarget = target
                                navIndex = target
                                scope.launch {
                                    pagerState.animateScrollToPage(target, animationSpec = PageSnapSpec)
                                    clickTarget = null
                                }
                            },
                            backdrop = backdrop,
                            bottomPadding = maxOf(with(density) { bottomPx.toDp() }, 28.dp) + 8.dp,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth(),
                            accent = colors.primary,
                            isDark = colors.night,
                        )
                    } else {
                        // 默认导航样式：miuix OS4 Glass 底栏。
                        HyperGlassNavBar(
                            items = rememberHyperNavItems(),
                            selectedIndex = navIndex,
                            onItemClick = { target ->
                                // 先落选中态、再动页面：跨页跳转时指示器一步到位，不经过中间页。
                                clickTarget = target
                                navIndex = target
                                scope.launch {
                                    pagerState.animateScrollToPage(target, animationSpec = PageSnapSpec)
                                    clickTarget = null
                                }
                            },
                            backdrop = backdrop,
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
            }
            entry<RouteTheme>(swipeDismiss = swipeDismiss) {
                ThemeScreen(onBack = popRoute)
            }
            entry<RouteCredits>(swipeDismiss = swipeDismiss) {
                CreditsScreen(onBack = popRoute)
            }
            entry<RouteSkHome>(swipeDismiss = swipeDismiss) {
                SkHomeScreen(
                    session = skSession,
                    onBack = popRoute,
                    onOpenStatus = { backStack.add(RouteSkStatus) },
                    onOpenEdit = { ruleId -> backStack.add(RouteSkEdit(nextEditToken(), ruleId)) },
                )
            }
            entry<RouteSkStatus>(swipeDismiss = swipeDismiss) {
                SkStatusScreen(session = skSession, onBack = popRoute)
            }
            entry<RouteSkEdit>(swipeDismiss = swipeDismiss) { route ->
                SkEditRuleScreen(
                    session = skSession,
                    editToken = route.token,
                    ruleId = route.ruleId,
                    onBack = popRoute,
                    onSaved = {
                        skSession.notifyDataChanged()
                        popRoute()
                    },
                    onAddCondition = { backStack.add(RouteSkCondition(route.token)) },
                    onPickApps = { index, condition ->
                        // 「更换应用」：带上已选包名（可取消勾选）并置顶当前应用。
                        backStack.add(
                            RouteSkAppPicker(
                                conditionTypeId = condition.type.id,
                                selected = condition.packages,
                                pinSelected = true,
                                editToken = route.token,
                                appIndex = index,
                                fromCondition = false,
                            ),
                        )
                    },
                )
            }
            entry<RouteSkCondition>(swipeDismiss = swipeDismiss) { route ->
                SkConditionPickerScreen(
                    onBack = popRoute,
                    onPick = { type ->
                        skSession.pendingCondition = Condition(type)
                        popRoute()
                    },
                    onPickAppCondition = { type ->
                        backStack.add(
                            RouteSkAppPicker(
                                conditionTypeId = type.id,
                                selected = emptyList(),
                                pinSelected = false,
                                editToken = route.editToken,
                                appIndex = -1,
                                fromCondition = true,
                            ),
                        )
                    },
                )
            }
            entry<RouteSkAppPicker>(swipeDismiss = swipeDismiss) { route ->
                SkAppPickerScreen(
                    initialSelected = route.selected,
                    pinSelected = route.pinSelected,
                    onBack = popRoute,
                    onConfirm = { packages ->
                        if (route.fromCondition) {
                            val type = ConditionType.from(route.conditionTypeId)
                            if (type != null) {
                                skSession.pendingCondition = Condition(type, packages)
                            }
                            // 「编辑 → 添加条件 → 选应用」：选完直接回到编辑页。
                            popRoute()
                            popRoute()
                        } else {
                            skSession.pendingAppPick = SkAppPickResult(
                                editToken = route.editToken,
                                appIndex = route.appIndex,
                                packages = packages,
                            )
                            popRoute()
                        }
                    },
                )
            }
        }
        }
    }
}


/**
 * 横滑切页与页内垂直滚动的方向仲裁（对齐 LSPosed 2.2.2 的手感）。
 *
 * ## 为什么要自己写这一层
 *
 * Compose 的 `scrollable` 在**首次超过 touch slop 的方向**上锁定，之后不再改判。
 * 手指斜着滑（上下滚动时带一点横向抖动）时，谁先摸到 slop 谁赢 —— 于是出现
 * "想上下滚，页面却横移一下再弹回"或者"想切页，列表却先滚了一段"的打架感。
 *
 * LSPosed 管理器（manager.apk 反编译 `kd2`/`od2` 的 `PagerSwipeElement`）不是这样：
 * 它在每一帧重新比较 `abs(dx) > abs(dy)`，只有**水平严格占优**才接管并 consume，
 * 否则整只放手给页内列表。这里在 `PointerEventPass.Initial`（自上而下，先于页内
 * LazyColumn）复刻同一套判定：
 *
 * - 位移过半屏高度级别的 touch slop 后仍看不出水平占优 → 判定垂直，直接退出，
 *   pager 全程不动，列表正常滚；
 * - 判定水平 → 消费事件（页内列表收不到，不会跟着滚），用 `dispatchRawDelta`
 *   逐帧同步驱动 pager，松手交给 `PagerDefaults` 的 fling 做惯性 + 吸附。
 */
@Composable
private fun HyperPager(
    state: PagerState,
    modifier: Modifier = Modifier,
    content: @Composable (Int) -> Unit,
) {
    val scope = rememberCoroutineScope()
    HorizontalPager(
        state = state,
        // 关掉默认手势，全部由下面的仲裁器驱动；编程式滚动（点底栏）不受影响。
        userScrollEnabled = false,
        // SonyPods MainTabs.kt 同款：预加载左右相邻页，首次横滑不用即时组合整页。
        beyondViewportPageCount = 1,
        modifier = modifier.pointerInput(state) {
            val slop = viewConfiguration.touchSlop
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                // 手势起始页：快速轻扫最多翻一页（PagerSnapDistance.atMost(1) 同语义）。
                val startPage = state.currentPage
                val tracker = VelocityTracker()
                tracker.addPosition(down.uptimeMillis, down.position)
                var dx = 0f
                var dy = 0f
                // 0 = 还没定方向，1 = 水平（切页），2 = 垂直（放手给列表）
                var mode = 0
                // 水平锁定后，用一个真正的 scroll 会话承载逐帧位移 —— 直接 dispatchRawDelta
                // 不会建立会话，松手后 Pager 会按"没有进行中的滚动"重新 settle，把刚拖过的
                // 位移弹回去（实测拖 692px 仍停在原页）。
                var deltas: Channel<Float>? = null
                var dragJob: Job? = null
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.fastFirstOrNull { it.id == down.id } ?: break
                    if (change.changedToUpIgnoreConsumed()) break
                    val delta = change.positionChange()
                    tracker.addPosition(change.uptimeMillis, change.position)
                    dx += delta.x
                    dy += delta.y
                    if (mode == 0) {
                        if (hypot(dx, dy) >= slop) {
                            // 1.15 的余量：正 45° 时宁可不切页，也不要"擦一下就翻页"。
                            if (abs(dx) > abs(dy) * 1.15f) {
                                mode = 1
                                val channel = Channel<Float>(Channel.UNLIMITED)
                                deltas = channel
                                dragJob = scope.launch {
                                    state.scroll {
                                        for (d in channel) {
                                            scrollBy(d)
                                        }
                                    }
                                }
                            } else {
                                // 垂直占优：整只放手，pager 一动不动，列表照常滚。
                                mode = 2
                                break
                            }
                        }
                    }
                    if (mode == 1) {
                        deltas?.trySend(-delta.x)
                        change.consume()
                    }
                }
                if (mode == 1) {
                    deltas?.close()
                    val job = dragJob
                    val vx = tracker.calculateVelocity().x
                    val target = when {
                        // 快速轻扫：位移可能不到半页，但意图明确，按速度补一页。
                        vx < -900f -> startPage + 1
                        vx > 900f -> startPage - 1
                        // 慢速拖：currentPage 本来就是"离视口最近的一页"，直接吸它。
                        else -> state.currentPage
                    }.coerceIn(0, state.pageCount - 1)
                    // awaitEachGesture 是受限的 suspend scope，join/动画都要另起协程。
                    scope.launch {
                        // 等拖动会话结束再吸附，否则两次 scroll 会话互相取消。
                        job?.join()
                        // 吸附曲线比 Pager 默认（stiffness 400 ≈ 430ms）更柔一档：
                        // LSP 实测同手势翻页 15 帧（500ms），默认只有 13 帧，主观"唰一下就过去"。
                        state.animateScrollToPage(
                            target,
                            animationSpec = PageSnapSpec,
                        )
                    }
                }
            }
        },
    ) { page -> content(page) }
}
