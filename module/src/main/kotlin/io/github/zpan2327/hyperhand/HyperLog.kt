package io.github.zpan2327.hyperhand

import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.util.Log
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * HyperHand 本地诊断日志中心（结构参考 KernelSU 的 bugreport 导出）：
 *
 * - **滚动事件日志**：存放在 `filesDir/logs/log-YYYY-MM-DD[-N].log`，异步单线程落盘，不卡 UI。
 *   保留最近 [RETENTION_DAYS] 个自然日（含今天），单文件 4MB 自动分片、总量 32MB 熔断清理最旧文件，
 *   避免异常刷屏时无限占满存储。记录 App 启动、配置提交、主题切换、Root 执行失败与未捕获崩溃堆栈。
 * - **跨进程 Hook 日志**：Hook 跑在 `system_server` / SystemUI / 桌面进程里，无法写 App 私有目录，
 *   它们的日志本来就走 logcat（TAG 见 [HOOK_TAGS]）。导出时通过 Root 读取全量 logcat、模块 TAG 过滤日志、
 *   crash 缓冲区、dropbox 摘要与 LSPosed `modules_*.log` 尾部，连同 `device_info.txt`、`props.txt`、
 *   全局配置快照一起打成 `.zip`（对齐 KernelSU `LogEvent.getBugreportFile` 的信息范围）。
 */
object HyperLog {
    /** 评估后采用 7 天而非 3 天：偶发 / 隔天反馈的框架与桌面异常更容易保留住，且有容量上限兜底。 */
    const val RETENTION_DAYS = 7

    private const val MAX_FILE_BYTES = 4L * 1024 * 1024
    private const val MAX_TOTAL_BYTES = 32L * 1024 * 1024
    private const val CLEANUP_INTERVAL_MS = 6 * 3600 * 1000L
    private const val LOGCAT_TAG = "HyperHandApp"
    private const val DIR_NAME = "logs"

    /** Hook 侧（system_server / SystemUI / launcher）使用的 logcat TAG。 */
    val HOOK_TAGS = setOf(
        "HyperHand",
        "HyperHandL",
        "HyperHandMenu",
        "HyperHandSK",
        "HyperHandApp",
        "HHBack",
        "HHSKTest",
    )

    private val FILE_REGEX = Regex("""^log-(\d{4}-\d{2}-\d{2})(?:-(\d+))?\.log$""")
    private val THREADTIME_REGEX = Regex(
        """^\d{2}-\d{2}\s+\d{2}:\d{2}:\d{2}\.\d+\s+\d+\s+\d+\s+[VDIWEFS]\s+([^:]+):.*$""",
    )
    private val FILE_DATE_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.US)

    private val executor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "HHLogWriter").apply { isDaemon = true }
    }
    private val lock = Any()
    private val crashInstalled = AtomicBoolean(false)
    @Volatile private var appContext: Context? = null
    @Volatile private var lastCleanupAt = 0L
    @Volatile private var handlingCrash = false

    fun init(context: Context) {
        val app = context.applicationContext
        appContext = app
        installCrashHandler(app)
        executor.execute {
            cleanup(app)
        }
    }

    fun i(tag: String, msg: String) {
        Log.i(LOGCAT_TAG, "[$tag] $msg")
        enqueue("I", tag, msg)
    }

    fun w(tag: String, msg: String, tr: Throwable? = null) {
        if (tr != null) Log.w(LOGCAT_TAG, "[$tag] $msg", tr) else Log.w(LOGCAT_TAG, "[$tag] $msg")
        enqueue("W", tag, formatWithStack(msg, tr))
    }

    fun e(tag: String, msg: String, tr: Throwable? = null) {
        if (tr != null) Log.e(LOGCAT_TAG, "[$tag] $msg", tr) else Log.e(LOGCAT_TAG, "[$tag] $msg")
        enqueue("E", tag, formatWithStack(msg, tr))
    }

    private fun enqueue(level: String, tag: String, msg: String) {
        val ctx = appContext ?: return
        executor.execute {
            try {
                writeLineSync(ctx, level, tag, msg)
            } catch (_: Throwable) {
                // 日志写失败绝不反过来影响主流程
            }
        }
    }

    private fun formatWithStack(msg: String, tr: Throwable?): String {
        if (tr == null) return msg
        val sw = StringWriter()
        tr.printStackTrace(PrintWriter(sw))
        return msg + "\n" + sw.toString().trimEnd()
    }

    private fun nowPrefix(level: String, tag: String): String {
        val ts = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
        return "$ts $level/(${android.os.Process.myPid()}) $tag: "
    }

    private fun writeLineSync(ctx: Context, level: String, tag: String, msg: String) {
        synchronized(lock) {
            val text = nowPrefix(level, tag) + msg + "\n"
            var file = currentSegmentFile(ctx)
            if (file.length() + text.length > MAX_FILE_BYTES) {
                file = nextSegmentFile(ctx, file)
            }
            FileOutputStream(file, true).use { it.write(text.toByteArray(Charsets.UTF_8)) }
            val now = SystemClock.uptimeMillis()
            if (now - lastCleanupAt > CLEANUP_INTERVAL_MS) {
                lastCleanupAt = now
                cleanupLocked(ctx)
            }
        }
    }

    private fun currentSegmentFile(ctx: Context): File {
        val day = LocalDate.now().format(FILE_DATE_FORMAT)
        val dir = logDir(ctx)
        var idx = 0
        var candidate = segmentName(day, 0)
        while (File(dir, candidate).exists() && File(dir, candidate).length() >= MAX_FILE_BYTES) {
            idx++
            candidate = segmentName(day, idx)
        }
        return File(dir, candidate)
    }

    private fun nextSegmentFile(ctx: Context, prev: File): File {
        val m = FILE_REGEX.matchEntire(prev.name)
        val day = m?.groupValues?.get(1) ?: LocalDate.now().format(FILE_DATE_FORMAT)
        val nextIdx = (m?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0) + 1
        return File(logDir(ctx), segmentName(day, nextIdx))
    }

    private fun segmentName(day: String, idx: Int): String =
        if (idx == 0) "log-$day.log" else "log-$day-$idx.log"

    private fun logDir(ctx: Context): File =
        File(ctx.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    private fun installCrashHandler(ctx: Context) {
        if (!crashInstalled.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                if (!handlingCrash) {
                    handlingCrash = true
                    val info = buildString {
                        appendLine("FATAL EXCEPTION (uncaught, thread=${thread.name}): ")
                        append(stackTraceOf(error))
                    }
                    writeLineSync(ctx, "E", "Crash", info)
                }
            } catch (_: Throwable) {
            } finally {
                handlingCrash = false
            }
            if (previous != null) previous.uncaughtException(thread, error)
        }
    }

    private fun stackTraceOf(t: Throwable): String {
        val sw = StringWriter()
        t.printStackTrace(PrintWriter(sw))
        return sw.toString()
    }

    private fun cleanup(ctx: Context) {
        synchronized(lock) { cleanupLocked(ctx) }
    }

    private fun cleanupLocked(ctx: Context) {
        val dir = logDir(ctx)
        val today = LocalDate.now()
        val cutoff = today.minusDays((RETENTION_DAYS - 1).toLong())
        val nowMs = System.currentTimeMillis()
        val files = dir.listFiles { f -> f.isFile && FILE_REGEX.matches(f.name) }?.toMutableList()
            ?: mutableListOf()

        val iterator = files.iterator()
        while (iterator.hasNext()) {
            val f = iterator.next()
            val m = FILE_REGEX.matchEntire(f.name)
            val date = m?.let { runCatching { LocalDate.parse(it.groupValues[1], FILE_DATE_FORMAT) }.getOrNull() }
            val expired = if (date != null) {
                date.isBefore(cutoff)
            } else {
                nowMs - f.lastModified() > RETENTION_DAYS * 24 * 3600 * 1000L
            }
            if (expired && f.delete()) {
                iterator.remove()
            }
        }

        // 总量熔断：按日期与分片号从最旧开始删，直到低于上限
        var total = files.sumOf { it.length() }
        if (total > MAX_TOTAL_BYTES) {
            val sorted = files.sortedBy { sortKey(it.name) }
            for (f in sorted) {
                if (total <= MAX_TOTAL_BYTES) break
                val len = f.length()
                if (f.delete()) total -= len
            }
        }
    }

    private fun sortKey(name: String): String {
        val k = fileOrderKey(name)
        return "${k.first}#${k.second.toString().padStart(4, '0')}"
    }

    private fun fileOrderKey(name: String): Pair<String, Int> {
        val m = FILE_REGEX.matchEntire(name)
        return (m?.groupValues?.get(1) ?: name) to (m?.groupValues?.get(2)?.takeIf { it.isNotEmpty() }?.toIntOrNull() ?: 0)
    }

    private fun sortedLogFiles(ctx: Context): List<File> {
        cleanup(ctx)
        val dir = logDir(ctx)
        return (dir.listFiles { f -> f.isFile && FILE_REGEX.matches(f.name) } ?: emptyArray())
            .sortedBy { sortKey(it.name) }
    }

    /** 返回 (日志文件数, 总字节数)，后台线程调用。 */
    fun stats(context: Context): Pair<Int, Long> {
        val files = sortedLogFiles(context.applicationContext)
        return files.size to files.sumOf { it.length() }
    }

    /**
     * 清空滚动日志并写入一条清除标记。删除与写入全部提交到日志专用单线程队列并同步等待完成，
     * 保证排在它之前的写入先执行、随后的 [stats] 读到的是确定结果，不会和异步写入交错。
     */
    fun clear(context: Context): Int {
        val ctx = context.applicationContext
        val future = executor.submit<Int> {
            val count: Int = synchronized(lock) {
                val dir = logDir(ctx)
                val files = dir.listFiles { f -> f.isFile && FILE_REGEX.matches(f.name) } ?: emptyArray()
                var deleted = 0
                for (f in files) if (f.delete()) deleted++
                writeLineSync(ctx, "I", "Log", "rolling logs cleared by user ($deleted files removed)")
                deleted
            }
            count
        }
        return try {
            future.get(5, TimeUnit.SECONDS)
        } catch (_: Throwable) {
            0
        }
    }

    // ------------------------------------------------------------------ 导出诊断包

    /**
     * 生成 KernelSU 风格的 `.zip` 诊断包（后台 IO 线程调用）。
     */
    fun exportZip(context: Context, out: OutputStream) {
        val ctx = context.applicationContext
        appContext = ctx
        // 先确保队列里已产生的日志写完，再打包
        val flush = java.util.concurrent.CountDownLatch(1)
        executor.execute { flush.countDown() }
        flush.await(3, TimeUnit.SECONDS)

        val rootOk = RootShell.hasRoot()
        ZipOutputStream(out.buffered()).use { zip ->
            putText(zip, "README.txt", buildReadme(rootOk))
            putText(zip, "device_info.txt", buildDeviceInfo(ctx, rootOk))
            putText(zip, "props.txt", capturePlain(arrayOf("getprop"), 6000, 15000))
            putText(zip, "settings_global.txt", buildSettingsSnapshot(ctx, rootOk))

            val prefFile = File(ctx.dataDir, "shared_prefs/hyperhand_theme.xml")
            if (prefFile.exists() && prefFile.canRead()) {
                putText(zip, "theme_prefs.xml", runCatching { prefFile.readText() }.getOrDefault("(read failed)"))
            }

            for (f in sortedLogFiles(ctx)) {
                val text = runCatching { f.readText(Charsets.UTF_8) }.getOrDefault("(read failed)")
                putText(zip, "rolling/${f.name}", text)
            }

            val allLogcat = captureLogcat(rootOk, 20000)
            val moduleLogcat = filterModuleLogcat(allLogcat)
            putText(zip, "logcat_module.txt", moduleLogcat.ifBlank { "(no matching module log lines in current buffer)" })
            putText(zip, "logcat_crash.txt", captureLogcatBuffer("crash", rootOk, 4000))
            putText(zip, "logcat_full_tail.txt", tailLines(allLogcat, 12000))

            if (rootOk) {
                putText(zip, "lsposed_module_log_tail.txt", captureLsposedModuleLog())
                putText(zip, "lsposed_log_dir.txt",
                    RootShell.suCapture("ls -la /data/adb/lspd/log 2>/dev/null", 200, 10000) ?: "(none)")
            } else {
                putText(zip, "root_notice.txt",
                    "Root 未授权或不可用：hook 进程（SystemUI / system_server / 桌面）的完整 logcat 与 LSPosed 日志可能不全。\n" +
                        "请在 Root 管理器授予 HyperHand 超级用户权限后重新导出，以获取完整诊断信息。")
            }
        }
        i("Log", "diagnostic zip exported (root=$rootOk)")
    }

    private fun putText(zip: ZipOutputStream, name: String, content: String) {
        zip.putNextEntry(ZipEntry(name))
        zip.write(content.toByteArray(Charsets.UTF_8))
        zip.closeEntry()
    }

    private fun buildReadme(rootOk: Boolean): String = buildString {
        appendLine("HyperHand Diagnostic Log Bundle (format inspired by KernelSU bugreport)")
        appendLine("Generated: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).format(Date())}")
        appendLine("Timezone: ${TimeZone.getDefault().id}")
        appendLine("Retention: rolling $RETENTION_DAYS calendar days, 4 MB segment, 32 MB total cap.")
        appendLine("Root granted at export: $rootOk")
        appendLine()
        appendLine("Files:")
        appendLine("- device_info.txt           : 机型 / Android / ROM / 内核 / 屏幕 / Root / LSPosed 目录信息（KernelSU basic.txt 同款扩展）")
        appendLine("- props.txt                 : getprop 全部属性")
        appendLine("- settings_global.txt       : oh_tuner_* 与 hyperhand_sk_* 全局参数快照")
        appendLine("- theme_prefs.xml           : 主题/外观偏好快照（存在且可读时）")
        appendLine("- rolling/*.log             : 最近 $RETENTION_DAYS 天本机持久滚动日志（App 事件 / 配置 / 异常崩溃）")
        appendLine("- logcat_module.txt         : 按模块 TAG 过滤的 logcat（含多行堆栈，跨 SystemUI / system / launcher 进程）")
        appendLine("- logcat_crash.txt          : logcat crash 缓冲区（Java / native 崩溃栈）")
        appendLine("- logcat_full_tail.txt      : 全量 logcat 尾部最多 12000 行（提供系统上下文）")
        appendLine("- lsposed_module_log_tail.txt: LSPosed 最新 modules_*.log 尾部 3000 行（需 Root，Xposed 框架日志）")
    }

    private fun buildDeviceInfo(ctx: Context, rootOk: Boolean): String = buildString {
        val uname = runCatching { android.system.Os.uname() }.getOrNull()
        val pm = ctx.packageManager
        val pi = runCatching { pm.getPackageInfo(ctx.packageName, 0) }.getOrNull()
        val dm = ctx.resources.displayMetrics
        val versionText = pi?.let {
            if (Build.VERSION.SDK_INT >= 28) "${it.versionName} (${it.longVersionCode})" else "${it.versionName} (${it.versionCode})"
        } ?: "(unknown)"
        val selinux = RootShell.suCapture("getenforce", 20, 8000)?.trim()
            ?: runCatching { capturePlain(arrayOf("getenforce"), 10, 5000).trim() }.getOrDefault("(unknown)")

        appendLine("BRAND: ${Build.BRAND}")
        appendLine("MODEL: ${Build.MODEL}")
        appendLine("DEVICE: ${Build.DEVICE}")
        appendLine("PRODUCT: ${Build.PRODUCT}")
        appendLine("MANUFACTURER: ${Build.MANUFACTURER}")
        appendLine("HARDWARE: ${Build.HARDWARE}")
        appendLine("BOARD: ${Build.BOARD}")
        appendLine("Android RELEASE: ${Build.VERSION.RELEASE}")
        appendLine("SDK: ${Build.VERSION.SDK_INT} (PREVIEW_SDK=${Build.VERSION.PREVIEW_SDK_INT})")
        appendLine("SECURITY_PATCH: ${Build.VERSION.SECURITY_PATCH}")
        appendLine("BUILD.DISPLAY: ${Build.DISPLAY}")
        appendLine("FINGERPRINT: ${Build.FINGERPRINT}")
        appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(",")}")
        appendLine("Kernel (os.version): ${System.getProperty("os.version")}")
        if (uname != null) {
            appendLine("Kernel uname.release: ${uname.release}")
            appendLine("Kernel uname.version: ${uname.version}")
            appendLine("Machine: ${uname.machine}")
        }
        appendLine("Screen: ${dm.widthPixels}x${dm.heightPixels} px, density=${dm.density}, dpi=${dm.densityDpi}")
        appendLine("Locale: ${(0 until ctx.resources.configuration.locales.size()).joinToString(",") { i -> ctx.resources.configuration.locales[i].toLanguageTag() }}")
        appendLine("SELinux: $selinux")
        appendLine("HyperHand version: $versionText")
        appendLine("RootAvailable (su id -u == 0): $rootOk")

        if (rootOk) {
            val rootDirs = RootShell.suCapture("for d in /data/adb/lspd /data/adb/ksu /data/adb/ap /data/adb/magisk; do [ -d \$d ] && echo \$d; done", 20, 8000)
            appendLine("Root / Hook dirs present: ${rootDirs?.trim().orEmpty().ifEmpty { "(none matched)" }}")
            val miProps = RootShell.suCapture(
                "getprop ro.mi.os.version.name; getprop ro.mi.os.version.code; getprop ro.miui.ui.version.name; getprop ro.build.version.incremental",
                20, 8000,
            )
            appendLine("MIUI / HyperOS props (os.name, os.code, miui.ui, incremental):")
            miProps?.lines()?.forEachIndexed { i, l -> appendLine("  [$i] $l") }
        }
    }

    private fun buildSettingsSnapshot(ctx: Context, rootOk: Boolean): String {
        val raw = if (rootOk) {
            RootShell.suCapture("settings list global", 60000, 15000)
        } else {
            capturePlain(arrayOf("settings", "list", "global"), 60000, 10000)
        }
        val filtered = raw.orEmpty().lineSequence()
            .filter { it.startsWith("oh_tuner") || it.startsWith("hyperhand") }
            .sorted()
            .joinToString("\n")
        return filtered.ifBlank {
            "(未能通过 settings list global 读取；非 Root 下系统限制读取 Global 列表，请授权 Root 导出)"
        }
    }

    private fun captureLsposedModuleLog(): String {
        val latest = RootShell.suCapture(
            "ls -t /data/adb/lspd/log/modules_*.log 2>/dev/null | head -n 1",
            5, 10000,
        )?.trim().orEmpty()
        if (latest.isEmpty() || !Regex("""^/data/adb/lspd/log/[A-Za-z0-9._:-]+$""").matches(latest)) {
            return "(no LSPosed modules_*.log found under /data/adb/lspd/log)"
        }
        val content = RootShell.suCapture("tail -n 3000 \"$latest\"", 3500, 20000)
            ?: return "(failed to read $latest)"
        return "Source: $latest (last <=3000 lines)\n\n$content"
    }

    private fun captureLogcatBuffer(buffer: String, rootOk: Boolean, maxLines: Int): String {
        val cmd = "logcat -b $buffer -v threadtime -d 2>/dev/null"
        val out = if (rootOk) {
            RootShell.suCapture(cmd, maxLines, 30000)
        } else {
            capturePlain(arrayOf("logcat", "-b", buffer, "-v", "threadtime", "-d"), maxLines, 20000)
        }
        return out.orEmpty().ifBlank { if (buffer == "crash") "(empty: no crash entries in current logcat crash buffer)" else "(empty or unavailable)" }
    }

    private fun captureLogcat(rootOk: Boolean, maxLines: Int): String {
        // 不指定 -b 默认抓 main+system+crash；-b all 在部分 ROM 上开销大但信息全，限定 root 时抓 all
        val cmd = "logcat -b all -v threadtime -d 2>/dev/null"
        val out = if (rootOk) {
            RootShell.suCapture(cmd, maxLines, 30000)
        } else {
            capturePlain(arrayOf("logcat", "-v", "threadtime", "-d"), maxLines, 20000)
        }
        return out.orEmpty()
    }

    private fun filterModuleLogcat(raw: String): String {
        if (raw.isBlank()) return ""
        val keep = ArrayDeque<String>()
        var inModuleBlock = false
        for (line in raw.lineSequence()) {
            val m = THREADTIME_REGEX.matchEntire(line)
            if (m != null) {
                val tag = m.groupValues[1].trim()
                inModuleBlock = tag in HOOK_TAGS
            }
            if (inModuleBlock || line.contains("FATAL EXCEPTION")) {
                keep.addLast(line)
                while (keep.size > 10000) keep.removeFirst()
            }
        }
        return keep.joinToString("\n")
    }

    private fun tailLines(text: String, maxLines: Int): String {
        if (text.isBlank()) return "(empty)"
        val lines = text.split('\n')
        return lines.takeLast(maxLines).joinToString("\n")
    }

    private fun capturePlain(argv: Array<String>, maxLines: Int, timeoutMs: Long): String {
        var p: Process? = null
        return try {
            p = ProcessBuilder(*argv).redirectErrorStream(true).start()
            val lines = ArrayDeque<String>()
            val reader = BufferedReader(InputStreamReader(p.inputStream, Charsets.UTF_8))
            val done = AtomicBoolean(false)
            val readerThread = Thread {
                try {
                    reader.useLines { seq ->
                        seq.forEach { line ->
                            if (lines.size >= maxLines) lines.removeFirst()
                            lines.addLast(line)
                        }
                    }
                } catch (_: Throwable) {
                } finally {
                    done.set(true)
                }
            }.apply { isDaemon = true; start() }
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly()
                return ""
            }
            readerThread.join(3000)
            lines.joinToString("\n")
        } catch (t: Throwable) {
            ""
        } finally {
            p?.destroy()
        }
    }

    fun formatSize(bytes: Long): String = when {
        bytes < 1024L -> "$bytes B"
        bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.2f MB", bytes / (1024.0 * 1024.0))
    }

    fun defaultZipName(): String {
        val ts = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
        return "HyperHand_log_$ts.zip"
    }
}
