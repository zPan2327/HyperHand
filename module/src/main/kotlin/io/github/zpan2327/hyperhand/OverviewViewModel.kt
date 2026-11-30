package io.github.zpan2327.hyperhand

import android.app.Application
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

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
    val installTime: String,
)

/**
 * 概览页的 UI 状态。
 *
 * [status] 的语义沿用 `MainActivity.displayStatus()`：**只有 0（未启用）/ 2（已激活）两种**，
 * 没有「检测中」中间态 —— 探测在途时宿主会继续推上一次的结论过来，卡片不会闪。
 */
data class OverviewUiState(
    val status: Int = 2,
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

    private val _state = MutableStateFlow(OverviewUiState(device = readDevice(app)))
    val state: StateFlow<OverviewUiState> = _state.asStateFlow()

    /**
     * 宿主推入最新结论与配置快照。重复调用无副作用（相同值 StateFlow 不会重复发射）。
     *
     * 参数刻意拆成基础类型而不是传 `Cfg`：`Cfg` 是包内可见的 Java 类，
     * public 的 Kotlin 函数暴露它会直接编译失败（EXPOSED_PARAMETER_TYPE）。
     * 拆开之后 UI 层也只依赖「它需要的两个布尔值」，不依赖配置对象的全貌。
     */
    fun update(status: Int, enabled: Boolean, slideEnabled: Boolean) {
        _state.update {
            it.copy(status = status, enabled = enabled, slideEnabled = slideEnabled)
        }
    }

    private companion object {

        fun readDevice(app: Application): OverviewDevice {
            val dm = app.resources.displayMetrics
            return try {
                val pkg = app.packageManager.getPackageInfo(app.packageName, 0)
                val name = pkg.versionName ?: "3.0.0"
                // 与关于页 hero 统一为「版本名(版本号)」，中间不留空格。
                val version = "$name(${pkg.longVersionCode})"
                val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
                OverviewDevice(
                    model = safe("${Build.MANUFACTURER} ${Build.MODEL}", app),
                    os = "${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）",
                    build = safe(Build.DISPLAY, app),
                    screen = "${dm.widthPixels} × ${dm.heightPixels} · ${dm.densityDpi} dpi",
                    moduleVersion = version,
                    installTime = fmt.format(Date(pkg.lastUpdateTime)),
                )
            } catch (t: Throwable) {
                OverviewDevice(
                    model = safe("${Build.MANUFACTURER} ${Build.MODEL}", app),
                    os = "${Build.VERSION.RELEASE}（API ${Build.VERSION.SDK_INT}）",
                    build = safe(Build.DISPLAY, app),
                    screen = "${dm.widthPixels} × ${dm.heightPixels} · ${dm.densityDpi} dpi",
                    moduleVersion = "3.0.0(30000)",
                    installTime = app.getString(R.string.ov_021),
                )
            }
        }

        /** 对应旧 `OverviewPage.safe()`：空值统一换成「未知」。 */
        fun safe(value: String?, app: Application): String {
            val trimmed = value?.trim()
            return if (trimmed.isNullOrEmpty()) app.getString(R.string.ov_015) else trimmed
        }
    }
}
