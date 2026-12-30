package io.github.zpan2327.hyperhand

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs

/**
 * 「模块已激活」四条件综合判定器：
 *
 * 1. 系统为 HyperOS 3 或 HyperOS 4（否则直接返回 [OverviewViewModel.STATUS_UNSUPPORTED] 红色「不支持的系统」）；
 * 2. 运行在 LSPosed 环境且 libxposed API 版本为 **102**（由各被注入进程实时上报 `XposedModule.getApiVersion()`）；
 * 3. 模块在 LSPosed 中被启用（Root 可读 `/data/adb/lspd/config/modules_config.db` 时直接查 `modules_state.enabled`，
 *    无 Root 时以三进程实时上报交叉证明已加载）；
 * 4. 三个作用域 `system`、`com.android.systemui`、`com.miui.home` 全部勾选（查 `scope` 表），
 *    且三个进程都有本次开机后的近期存活上报（避免「只勾了 LSPosed 还没重启进程」或旧残留误判已激活）。
 */
object ModuleStatusEvaluator {
    const val REQUIRED_API = 102
    val REQUIRED_SCOPES = setOf("system", "com.android.systemui", "com.miui.home")

    private const val ACTION_REPORT = "io.github.zpan2327.hyperhand.action.SCOPE_REPORT"
    private const val ACTION_QUERY = "io.github.zpan2327.hyperhand.action.QUERY_SCOPES"
    private const val LIVE_WINDOW_MS = 22_000L
    private const val REPORT_FILE_POLL_MS = 650L

    private data class Report(
        val scope: String,
        val api: Int,
        val fw: String,
        val pid: Int,
        val boot: Long,
        val ts: Long,
        val atElapsed: Long,
    )

    private val reports = ConcurrentHashMap<String, Report>()
    @Volatile private var receiverRegistered = false
    @Volatile private var nativeLauncherAtElapsed = -1L
    @Volatile private var nativeLauncherPid = 0
    @Volatile private var rootAvailableCache: Boolean? = null
    @Volatile private var rootCheckedAt = 0L

    @Synchronized
    fun ensureRegistered(context: Context) {
        if (receiverRegistered) return
        receiverRegistered = true
        val app = context.applicationContext
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                if (intent.action != ACTION_REPORT) return
                val scope = intent.getStringExtra("scope") ?: return
                if (scope !in REQUIRED_SCOPES) return
                val nowMs = System.currentTimeMillis()
                val boot = intent.getLongExtra("boot", 0L)
                val expectedBoot = nowMs - SystemClock.elapsedRealtime()
                // 只接受本次开机后产生的上报
                if (boot <= 0L || abs(boot - expectedBoot) > 120_000L) return
                reports[scope] = Report(
                    scope = scope,
                    api = intent.getIntExtra("api", -1),
                    fw = intent.getStringExtra("fw").orEmpty(),
                    pid = intent.getIntExtra("pid", 0),
                    boot = boot,
                    ts = intent.getLongExtra("ts", nowMs),
                    atElapsed = SystemClock.elapsedRealtime(),
                )
            }
        }
        val filter = IntentFilter(ACTION_REPORT)
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(receiver, filter, null, null, Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(receiver, filter, null, null)
            }
        } catch (t: Throwable) {
            HyperLog.w("Status", "register scope report receiver failed", t)
        }
    }

    /**
     * 用一次 root shell 同时取出当前 `com.miui.home` PID 和最近的 native 心跳日志行，
     * 要求存在一行 `hh_hb ... pid=<当前桌面pid> ts_ms=...` 且 ts_ms 距今不超过 20 秒。
     */
    private fun readNativeLauncherHeartbeat(): Boolean {
        if (!rootAvailableCached()) return false
        val out = RootShell.suCapture(
            "pidof com.miui.home; logcat -d -s 'HyperHandN:*' '*:S' 2>/dev/null | tail -n 80",
            120, 12_000L,
        ) ?: return false
        val lines = out.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val first = lines.firstOrNull { it.all { c -> c.isDigit() } } ?: return false
        val pids = first.split(" ").mapNotNull { it.toIntOrNull() }.toSet()
        if (pids.isEmpty()) return false
        val nowMs = System.currentTimeMillis()
        val hbRegex = Regex("""hh_hb scope=com\.miui\.home pid=(\d+) ts_ms=(\d+)""")
        for (line in lines) {
            val m = hbRegex.find(line) ?: continue
            val pid = m.groupValues[1].toIntOrNull() ?: continue
            val ts = m.groupValues[2].toLongOrNull() ?: continue
            if (pid in pids && abs(nowMs - ts) <= 20_000L) return true
        }
        return false
    }

    /** 向三个目标进程包名广播查询请求，触发各进程立即回一条实时上报。 */
    private fun queryScopesNow(context: Context) {
        for (pkg in listOf("android", "com.android.systemui", "com.miui.home")) {
            runCatching { context.sendBroadcast(Intent(ACTION_QUERY).setPackage(pkg)) }
        }
    }

    private fun liveReports(): Map<String, Report> {
        val nowEl = SystemClock.elapsedRealtime()
        return reports.filterValues { nowEl - it.atElapsed in 0..LIVE_WINDOW_MS }
    }

    /**
     * 在后台线程执行完整判定，返回 `status to 诊断说明`。
     */
    fun evaluate(context: Context): Pair<Int, String> {
        val ctx = context.applicationContext
        ensureRegistered(ctx)
        // 1. 系统版本门槛（HyperOS 3 / 4）
        if (!OverviewViewModel.isSupportedHyperOs()) {
            return OverviewViewModel.STATUS_UNSUPPORTED to "unsupported OS (not HyperOS 3/4)"
        }

        // 主动拉取各作用域即时上报，再等一小段时间收集回复
        queryScopesNow(ctx)
        Thread.sleep(REPORT_FILE_POLL_MS)
        val live = liveReports()
        // 2/4. LSPosed 启用状态与作用域勾选状态：优先读 LSPosed 自己的数据库（配置真源）
        val db = readLspdDb(ctx)
        val nowEl = SystemClock.elapsedRealtime()
        // 桌面作用域（com.miui.home）在 OS4 由 native 库承载：Java 上报或 native socket 心跳任一新鲜即算存活
        val nativeHbOk = readNativeLauncherHeartbeat()
        val nativeHbFresh = nativeHbOk
        val launcherJava = live["com.miui.home"]
        val launcherApiOk = if (launcherJava != null) launcherJava.api == REQUIRED_API else true
        val launcherLiveOk = (launcherJava != null && launcherJava.api == REQUIRED_API) || nativeHbFresh

        // system / com.android.systemui 两个 Java 注入进程必须实时上报 api=102（证明 LSPosed API 102 运行时）
        val javaCoreApiOk = listOf("system", "com.android.systemui").all { s ->
            val r = live[s]
            r != null && r.api == REQUIRED_API && (r.fw.isBlank() || r.fw.contains("lsposed", ignoreCase = true))
        }
        val hasLiveAll3 = launcherLiveOk && live.containsKey("system") && live.containsKey("com.android.systemui")
        val apiAndRuntimeOk = javaCoreApiOk && launcherApiOk && launcherLiveOk

        if (db != null) {
            if (!db.enabled) {
                return OverviewViewModel.STATUS_TIMEOUT to "LSPosed modules_state.enabled != 1"
            }
            if (!db.scopes.containsAll(REQUIRED_SCOPES)) {
                return OverviewViewModel.STATUS_TIMEOUT to "LSPosed scope incomplete: ${db.scopes}"
            }
            // 库中已启用且三作用域勾选，还需运行时 API 102 + 三进程实际上报都到位
            if (!apiAndRuntimeOk) {
                return OverviewViewModel.STATUS_TIMEOUT to buildString {
                    append("live/api check incomplete: javaApi={system=${live["system"]?.api}, sysui=${live["com.android.systemui"]?.api}}, ")
                    append("launcherJavaApi=${launcherJava?.api}, nativeHbFresh=$nativeHbFresh")
                }
            }
            return OverviewViewModel.STATUS_ACTIVE to "all 4 conditions met (DB enabled+3 scopes, live api=102 x3)"
        }

        // 无 Root 读不到 LSPosed 库时降级：以三进程实时上报（覆盖全部 3 个作用域且 API 102）作为启用与注入证明
        if (!hasLiveAll3 || !apiAndRuntimeOk) {
            return OverviewViewModel.STATUS_TIMEOUT to "no-root fallback live incomplete: api map=${live.mapValues { it.value.api }}"
        }
        return OverviewViewModel.STATUS_ACTIVE to "all 4 conditions met (live fallback, api=102 x3)"
    }

    // ------------------------------------------------------------------ LSPosed DB

    private data class LspdDbInfo(val enabled: Boolean, val scopes: Set<String>)

    private fun readLspdDb(ctx: Context): LspdDbInfo? {
        if (!rootAvailableCached()) return null
        val uid = android.os.Process.myUid()
        val workDir = File(ctx.cacheDir, "lspd_status_db")
        val dirPath = workDir.absolutePath
        val cmd = buildString {
            append("rm -rf '$dirPath' && mkdir -p '$dirPath' && ")
            append("for f in /data/adb/lspd/config/modules_config.db*; do [ -f \"\$f\" ] && cp \"\$f\" '$dirPath/'; done; ")
            append("chown -R $uid:$uid '$dirPath' && chmod 0755 '$dirPath' && chmod 0600 '$dirPath'/*")
        }
        val err = RootShell.su(cmd, 10_000L)
        if (err != null) {
            HyperLog.w("Status", "copy LSPosed db failed: $err")
            runCatching { workDir.deleteRecursively() }
            return null
        }

        var db: SQLiteDatabase? = null
        return try {
            val file = File(workDir, "modules_config.db")
            if (!file.exists()) return null
            db = SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val myUser = android.os.Process.myUid() / 100000
            var enabled: Boolean? = null
            var chosenUser: Int? = null
            db.rawQuery(
                "SELECT user_id, enabled FROM modules_state WHERE module_pkg_name = ?",
                arrayOf(ctx.packageName),
            ).use { c ->
                val ui = c.getColumnIndex("user_id")
                val ei = c.getColumnIndex("enabled")
                while (c.moveToNext()) {
                    val u = c.getInt(ui)
                    val en = c.getInt(ei) == 1
                    if (u == myUser) {
                        enabled = en
                        chosenUser = u
                        break
                    }
                    if (chosenUser == null) {
                        enabled = en
                        chosenUser = u
                    }
                }
            }
            if (enabled == null || chosenUser == null) {
                return LspdDbInfo(false, emptySet())
            }
            val scopes = mutableSetOf<String>()
            db.rawQuery(
                "SELECT app_pkg_name FROM scope WHERE module_pkg_name = ? AND user_id = ?",
                arrayOf(ctx.packageName, chosenUser.toString()),
            ).use { c ->
                while (c.moveToNext()) scopes.add(c.getString(0))
            }
            LspdDbInfo(enabled, scopes)
        } catch (t: Throwable) {
            HyperLog.w("Status", "read LSPosed db failed", t)
            null
        } finally {
            runCatching { db?.close() }
            runCatching { workDir.deleteRecursively() }
        }
    }

    private fun rootAvailableCached(): Boolean {
        val now = SystemClock.uptimeMillis()
        val cached = rootAvailableCache
        // true 缓存 60s；false 缓存 120s（避免频繁触发 Root 授权弹窗）
        val ttl = if (cached == true) 60_000L else 120_000L
        if (cached != null && now - rootCheckedAt < ttl) return cached
        val ok = RootShell.hasRoot()
        rootAvailableCache = ok
        rootCheckedAt = now
        return ok
    }
}
