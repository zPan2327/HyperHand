package io.github.zpan2327.hyperhand

import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.util.concurrent.TimeUnit

/**
 * `MainActivity.hasRoot()` / `su()` 的 Kotlin 版 —— 逐条对齐原实现的判定与兜底。
 *
 * 两条关键约束（原注释里强调过，不要"优化"掉）：
 *
 * 1. **不能只判断 su 文件存在**。授权被拒时 su 也在，但命令会以非 0 退出；
 *    所以跑一条无害的 `id -u`，只有输出为 `0` 才算有 root。
 * 2. **首次 su 会弹授权框**，`hasRoot()` 必须后台调用、最多等 10 秒，超时按无 root 处理
 *    （宁可不重启，也不要卡在 UI 线程上）。
 *
 * `su 存在但被拒绝` 时**不再尝试其它路径** —— 它们都是同一个 su，继续试只会重复弹授权。
 * 只有 `exec` 本身抛异常（该路径压根没有 su）才试下一个。
 */
object RootShell {

    private val BINS = arrayOf("su", "/system/bin/su", "/debug_ramdisk/su", "/sbin/su")

    /** 是否已获得 root。**必须在后台线程调用**（首次授权要等人点）。 */
    fun hasRoot(): Boolean {
        for (bin in BINS) {
            var p: Process? = null
            try {
                p = Runtime.getRuntime().exec(arrayOf(bin, "-c", "id -u"))
                if (!p.waitFor(10_000L, TimeUnit.MILLISECONDS)) {
                    return false
                }
                val out = readStream(p.inputStream).trim()
                return p.exitValue() == 0 && out == "0"
            } catch (t: Throwable) {
                // 该路径没有可用的 su，继续试下一个
            } finally {
                p?.destroy()
            }
        }
        return false
    }

    /**
     * 跑一条 root 命令。成功返回 `null`，失败返回可直接展示的原因。
     *
     * @param timeoutMs 等待上限。system_server 的 `killall` 成功时本进程多半已经被回收，
     *   所以那个超时给得比较宽（15s），避免把"进程没了"误判成"命令失败"。
     */
    fun su(cmd: String, timeoutMs: Long): String? {
        var last = "未找到可用的 su"
        for (bin in BINS) {
            var p: Process? = null
            try {
                p = Runtime.getRuntime().exec(arrayOf(bin, "-c", cmd))
                val out = readStream(p.inputStream)
                if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    p.destroy()
                    return "执行超时"
                }
                val code = p.exitValue()
                return if (code == 0) {
                    null
                } else {
                    out.trim().ifEmpty { "exit $code" }
                }
            } catch (t: Throwable) {
                last = t.message ?: "exec 失败"
            } finally {
                p?.destroy()
            }
        }
        return last
    }

    /**
     * 跑一条 root 命令并返回其标准输出（保留尾部最多 [maxLines] 行，内存有上限）。
     * 供日志导出抓取 logcat / getprop / settings 等输出型命令；失败或超时返回 null。
     * 必须在后台线程调用。
     */
    fun suCapture(cmd: String, maxLines: Int = 10000, timeoutMs: Long = 30000L): String? {
        for (bin in BINS) {
            var p: Process? = null
            try {
                p = Runtime.getRuntime().exec(arrayOf(bin, "-c", cmd))
                val proc = p
                // 必须另开线程排空 stderr，否则 logcat 大量输出时管道缓冲满会互相死锁。
                val stderrDrain = Thread {
                    try {
                        proc.errorStream.use { it.readBytes() }
                    } catch (_: Throwable) {
                    }
                }.apply { isDaemon = true; start() }

                val lines = java.util.ArrayDeque<String>()
                val finished = java.util.concurrent.atomic.AtomicBoolean(false)
                val stdoutReader = Thread {
                    try {
                        java.io.BufferedReader(
                            java.io.InputStreamReader(proc.inputStream, Charsets.UTF_8),
                        ).useLines { seq ->
                            seq.forEach { line ->
                                if (lines.size >= maxLines) lines.removeFirst()
                                lines.addLast(line)
                            }
                        }
                    } catch (_: Throwable) {
                    } finally {
                        finished.set(true)
                    }
                }.apply { isDaemon = true; start() }

                if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                    p.destroyForcibly()
                    return null
                }
                stdoutReader.join(3000L)
                stderrDrain.join(1000L)
                return lines.joinToString("\n")
            } catch (t: Throwable) {
                // 该 bin 路径不存在，继续试下一个
            } finally {
                p?.destroy()
            }
        }
        return null
    }

    private fun readStream(input: InputStream): String = try {
        val bos = ByteArrayOutputStream()
        val buf = ByteArray(512)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            bos.write(buf, 0, n)
        }
        bos.toByteArray().toString(Charsets.UTF_8)
    } catch (t: Throwable) {
        ""
    }
}
