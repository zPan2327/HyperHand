package io.github.zpan2327.hyperhand

import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * 概览页的设备信息。进程生命周期内不变，所以只在 ViewModel 构造时读一次
 * （对应旧 `OverviewPage.refresh()` 里「dynamic 只构建一次，避免整页重新测量」那条注释）。
 */
data class OverviewDevice(
    val model: String,
    val os: String,
    val build: String,
    val screen: String,
    val moduleVersion: String,
    val buildTime: String,
)

/**
 * 概览页的 UI 状态。
 *
 * [status] 的语义沿用 `MainActivity.displayStatus()`：**只有 0（未启用）/ 2（已激活）两种**，
 * 没有「检测中」中间态 —— 探测在途时宿主会继续推上一次的结论过来，卡片不会闪。
 */
data class OverviewUiState(
    val status: Int = OverviewViewModel.STATUS_ACTIVE,
    val enabled: Boolean = false,
    val slideEnabled: Boolean = false,
    val device: OverviewDevice = OverviewDevice("", "", "", "", "", ""),
)

/**
 * 概览页 ViewModel。
 *
 * 边界说明（为什么不把探测逻辑搬进来）：
 * 状态结论来自 `MainActivity.probeModule()` —— 往 `com.android.systemui` / `com.miui.home`
 * 发 `ACTION_SET/probe` 广播，再读回写的心跳时间戳。这属于业务/系统交互层，
 * 按迁移约束「不允许为了 Compose 迁移而重写 Hook、识别算法或系统调用」保持在宿主里。
 * ViewModel 只负责：
 *   1. 持有 UI State（`StateFlow`，Compose 用 `collectAsState()` 订阅）；
 *   2. 一次性读取设备信息（Build / PackageManager / DisplayMetrics）；
 *   3. 接收宿主推来的 status + 配置快照。
 *
 * 这样 UI 与「谁触发了刷新」彻底解耦：探测回写、ContentObserver、切页刷新
 * 全部走同一个 `update()`，不存在「界面显示了但配置没同步」的窗口。
 */
class OverviewViewModel(app: Application) : AndroidViewModel(app) {

    private val systemSupported: Boolean = isSupportedHyperOs()
    private val statusPrefs = app.getSharedPreferences(PREFS_STATUS, Context.MODE_PRIVATE)

    private val _state = MutableStateFlow(
        OverviewUiState(
            status = initialStatus(),
            device = readDevice(app),
        ),
    )
    val state: StateFlow<OverviewUiState> = _state.asStateFlow()

    /**
     * 启动首帧状态：非 HyperOS 3/4 直接「不支持的系统」；其余优先展示上次检测确认的状态，
     * 无缓存（首次安装启动）时乐观默认「已激活」，等后台四条件检测返回未满足后再切到未激活，
     * 避免每次冷启动都先闪一下「模块未启用」。
     */
    private fun initialStatus(): Int {
        if (!systemSupported) return STATUS_UNSUPPORTED
        return when (val saved = statusPrefs.getInt(KEY_LAST_STATUS, STATUS_ACTIVE)) {
            STATUS_INACTIVE, STATUS_TIMEOUT, STATUS_ACTIVE -> saved
            else -> STATUS_ACTIVE
        }
    }

    /**
     * 宿主推入最新结论与配置快照。重复调用无副作用（相同值 StateFlow 不会重复发射）。
     *
     * 参数刻意拆成基础类型而不是传 `Cfg`：`Cfg` 是包内可见的 Java 类，
     * public 的 Kotlin 函数暴露它会直接编译失败（EXPOSED_PARAMETER_TYPE）。
     * 拆开之后 UI 层也只依赖「它需要的两个布尔值」，不依赖配置对象的全貌。
     */
    fun update(status: Int, enabled: Boolean, slideEnabled: Boolean) {
        val effectiveStatus = if (!systemSupported) STATUS_UNSUPPORTED else status
        if (systemSupported) {
            statusPrefs.edit().putInt(KEY_LAST_STATUS, effectiveStatus).apply()
        }
        _state.update {
            it.copy(status = effectiveStatus, enabled = enabled, slideEnabled = slideEnabled)
        }
    }

    companion object {
        private const val PREFS_STATUS = "module_status_cache"
        private const val KEY_LAST_STATUS = "last_status"

        const val STATUS_INACTIVE = 0
        const val STATUS_TIMEOUT = 1
        const val STATUS_ACTIVE = 2
        const val STATUS_UNSUPPORTED = 3

        /**
         * 当前只支持 HyperOS 3 与 HyperOS 4（含后续 OS3.x / OS4.x）：
         * 判定 `ro.mi.os.version.code`（3 / 4）或 `ro.mi.os.version.name`（OS3* / OS4*），
         * 非 HyperOS 或 HyperOS 1/2 一律视为不支持。结果在进程内恒定。
         */
        fun isSupportedHyperOs(): Boolean {
            val code = sysProp("ro.mi.os.version.code").trim()
            if (code == "3" || code == "4") return true
            val name = sysProp("ro.mi.os.version.name").trim()
            return name.startsWith("OS3") || name.startsWith("OS4")
        }

        private fun sysProp(key: String): String {
            return try {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/os/SystemProperties;")
                val cls = Class.forName("android.os.SystemProperties")
                val m = cls.getMethod("get", String::class.java)
                (m.invoke(null, key) as? String).orEmpty()
            } catch (_: Throwable) {
                ""
            }
        }

        fun readDevice(app: Application): OverviewDevice {
            val dm = app.resources.displayMetrics
            return try {
                val pkg = app.packageManager.getPackageInfo(app.packageName, 0)
                val name = pkg.versionName ?: "3.0.0"
                // 与关于页 hero 统一为「版本名(版本号)」，中间不留空格。
                val version = "$name(${pkg.longVersionCode})"
                val osBuild = hyperOsVersionLabel() ?: safe(Build.DISPLAY, app)
                OverviewDevice(
                    model = safe("${Build.MANUFACTURER} ${Build.MODEL}", app),
                    os = "${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）",
                    build = osBuild,
                    screen = "${dm.widthPixels} × ${dm.heightPixels} · ${dm.densityDpi} dpi",
                    moduleVersion = version,
                    buildTime = BuildConfig.BUILD_TIME,
                )
            } catch (t: Throwable) {
                OverviewDevice(
                    model = safe("${Build.MANUFACTURER} ${Build.MODEL}", app),
                    os = "${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）",
                    build = hyperOsVersionLabel() ?: safe(Build.DISPLAY, app),
                    screen = "${dm.widthPixels} × ${dm.heightPixels} · ${dm.densityDpi} dpi",
                    moduleVersion = "3.0.0(30000)",
                    buildTime = BuildConfig.BUILD_TIME,
                )
            }
        }

        /**
         * HyperOS 完整版本号（如 `4.0.2.0.XNCCNXM.D02`）：
         * - 主体取 `ro.mi.os.version.incremental`（`OS4.0.2.0.XNCCNXM`，回退 `ro.build.version.incremental`），去掉 `OS` 前缀；
         * - 后缀拼 `ro.mi.xms.version.incremental`（如 `D02`，有值时以 `.` 连接）；
         * - 非 HyperOS（属性为空）返回 null，调用方回退 `Build.DISPLAY`。
         * 用 `SystemProperties.get` 内存直读，避免主线程起 `getprop` 子进程开销。
         */
        private fun hyperOsVersionLabel(): String? {
            return try {
                HiddenApiBypass.addHiddenApiExemptions("Landroid/os/SystemProperties;")
                val cls = Class.forName("android.os.SystemProperties")
                val m = cls.getMethod("get", String::class.java)
                fun prop(k: String): String =
                    (runCatching { m.invoke(null, k) as? String }.getOrNull() ?: "").trim()

                var inc = prop("ro.mi.os.version.incremental")
                if (inc.isEmpty()) inc = prop("ro.build.version.incremental")
                if (!inc.startsWith("OS")) return null
                val body = inc.removePrefix("OS").trimStart()
                if (body.isEmpty()) return null
                val xms = prop("ro.mi.xms.version.incremental")
                if (xms.isNotEmpty()) "$body.$xms" else body
            } catch (_: Throwable) {
                null
            }
        }

        /** 对应旧 `OverviewPage.safe()`：空值统一换成「未知」。 */
        fun safe(value: String?, app: Application): String {
            val trimmed = value?.trim()
            return if (trimmed.isNullOrEmpty()) app.getString(R.string.ov_015) else trimmed
        }
    }
}
