package io.github.zpan2327.hyperhand;

import android.app.ActivityManager;
import android.content.Context;
import android.os.SystemClock;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从桌面自身的日志里识别"用户点了哪个图标"。
 *
 * <p><b>为什么用日志而不是 Hook：</b>HyperOS 4 的桌面是 Flutter + Rust，
 * APK 内没有任何 dex（业务逻辑在 {@code libapp.so} 的 Dart AOT 里），
 * 原来那些 {@code NavStubView} / {@code DragController} 类根本不存在；
 * 实测 LSPosed 也没有把模块注入 {@code com.miui.home} 进程
 * （重启桌面后模块日志为 0 条），所以 Java Hook 这条路在 OS4 桌面上是死的。</p>
 *
 * <p>但桌面自己的日志把答案打出来了。点击图标启动应用时，它会输出：</p>
 * <pre>
 * I flutter : [Info]recents_flutter AppIconLaunchWrapper Build heroTag:HyperHeroTag{
 *   tag: com.android.settings/com.android.settings.MainSettings,
 *   type: HyperHeroTagType.appIcon sourceType: ... }
 * </pre>
 *
 * <p>包里名和 Activity 都在 {@code tag:} 后面。这个方案还有个额外好处：
 * <b>它天然只认桌面点击</b> —— 通知启动、应用内跳转、最近任务切换都不会产生
 * {@code AppIconLaunchWrapper}，比拿 Intent 类型猜来源可靠得多。</p>
 *
 * <p>已知代价与风险：</p>
 * <ul>
 *   <li>依赖未文档化的日志文本，桌面版本升级可能改格式 —— 匹配不上时只记一条
 *       WARN 后自愈重试，绝不崩溃；</li>
 *   <li>同一次点击会连打 2~3 条，按「包名 + 时间窗」去重；</li>
 *   <li>需要 {@code READ_LOGS}，只有 system uid 有 —— 所以这个适配器必须在
 *       SystemUI 进程里跑，不能放在普通 App 进程。</li>
 * </ul>
 */
public final class LogcatLauncherAdapter {

    private static final String TAG = "HyperHandL";

    /**
     * 只认 {@code AppIconLaunchWrapper}，避免和渲染期的
     * {@code AppIconWidgetMixin buildAppIconWidget} 混淆
     * （后者在滚动/刷新时也会打，不代表用户点击）。
     */
    private static final Pattern TAG_PATTERN = Pattern.compile(
            "AppIconLaunchWrapper.*?tag:\\s*([A-Za-z0-9_][A-Za-z0-9._]*)/([A-Za-z0-9_.$]+)");

    /**
     * 同一次点击的重复行间隔约 180~500ms（真机实测 3 条），
     * 窗口取 800ms 能覆盖；代价是 800ms 内连点同一个应用会被合并成一次。
     */
    private static final long DEDUP_WINDOW_MS = 800L;

    /** 读线程意外退出后的重连间隔。 */
    private static final long RECONNECT_DELAY_MS = 2000L;

    private static final String LAUNCHER_PKG = "com.miui.home";

    /** 日志事件必须落在这个窗口内的最近一次抬手之后，才认为是"手点启动的"。 */
    private static final long TOUCH_WINDOW_MS = 1500L;

    /** 事件出口。业务层接这里，适配器本身不关心拿来做什么。 */
    public interface Sink {
        void onLauncherEvent(LauncherEvent event);
    }

    private final Sink sink;
    private final Context ctx;

    private volatile boolean running;
    private volatile Process proc;
    private Thread reader;

    private String lastPkg;
    private long lastAt;
    private long deduped;
    private long unmatched;

    public LogcatLauncherAdapter(Context ctx, Sink sink) {
        this.ctx = ctx == null ? null : ctx.getApplicationContext();
        this.sink = sink;
    }

    /**
     * 桌面是否在前台。
     *
     * <p>{@code AppIconLaunchWrapper ... Build heroTag} 并不只在"用户点图标"时出现：
     * 只要桌面在前台，即使应用是由 {@code am start}、通知等别的方式拉起，桌面也会
     * 先给目标应用预构建 heroTag。真机实测：{@code am start com.android.settings}
     * 同样被误判成了一次桌面点击。</p>
     *
     * <p>因此加一道"桌面必须在前台"的闸门 —— 能挡掉后台拉起、通知点击（此时前台是
     * 通知栏或别的应用）。仍挡不住"桌面在前台但用户用语音/手势启动"的极少数情况，
     * 这类误报由业务层按需再收窄。</p>
     */
    private boolean launcherForeground() {
        if (ctx == null) return true;
        try {
            ActivityManager am = (ActivityManager) ctx.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return true;
            for (ActivityManager.RunningAppProcessInfo p : am.getRunningAppProcesses()) {
                if (p.importance == ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND) {
                    return LAUNCHER_PKG.equals(p.processName);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "foreground probe failed: " + t);
        }
        return true;
    }

    public synchronized void start() {
        if (running) return;
        running = true;
        reader = new Thread(this::loop, "HH-launcher-logcat");
        reader.setDaemon(true);
        reader.start();
    }

    public synchronized void stop() {
        running = false;
        Process p = proc;
        if (p != null) {
            try {
                p.destroy();
            } catch (Throwable ignored) {
            }
        }
        Thread t = reader;
        if (t != null) {
            t.interrupt();
            reader = null;
        }
    }

    private void loop() {
        while (running) {
            try {
                proc = new ProcessBuilder("logcat", "-v", "brief", "-s", "flutter:I")
                        .redirectErrorStream(true)
                        .start();
                Log.i(TAG, "logcat attached");
                try (BufferedReader r = new BufferedReader(new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while (running && (line = r.readLine()) != null) {
                        try {
                            handle(line);
                        } catch (Throwable t) {
                            Log.w(TAG, "handle line failed: " + t);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "logcat reader error: " + t);
            }
            if (!running) return;
            // logcat 被系统杀掉或桌面重启导致流断开：等一下重连，不影响宿主
            try {
                Thread.sleep(RECONNECT_DELAY_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void handle(String line) {
        if (line.indexOf("AppIconLaunchWrapper") < 0) return;
        Matcher m = TAG_PATTERN.matcher(line);
        if (!m.find()) {
            // 出现了关键字但结构不认识：大概率是桌面改了日志格式
            if ((++unmatched % 20) == 1) {
                Log.w(TAG, "AppIconLaunchWrapper present but unparsable (count="
                        + unmatched + "), launcher may have changed log format: "
                        + line.substring(0, Math.min(line.length(), 160)));
            }
            return;
        }

        String pkg = m.group(1);
        String act = m.group(2);
        long now = SystemClock.elapsedRealtime();

        if (pkg.equals(lastPkg) && now - lastAt < DEDUP_WINDOW_MS) {
            lastAt = now;
            deduped++;
            return;
        }
        lastPkg = pkg;
        lastAt = now;

        if (!launcherForeground()) {
            Log.i(TAG, "skip " + pkg + " (launcher not foreground)");
            return;
        }

        // 必须有"手"参与：桌面点击必然紧跟一次抬手。
        // 反过来，am start / 通知拉起 / 语音启动都没有触摸 —— 真机实测
        // am start 会把设置误判成桌面点击，靠这一条挡掉。
        // 窗口取 1.5s：正常点击时日志在触摸后 1s 内出现；更大的间隔基本都是
        // 上一次点击延迟打出来的残留事件（实测出现过 4s 后才补打的）。
        long touchAt = HyperHand.sLastTouchAt;
        long sinceTouch = touchAt < 0 ? Long.MAX_VALUE : (now - touchAt);
        if (sinceTouch > TOUCH_WINDOW_MS) {
            Log.i(TAG, "skip " + pkg + " (no recent touch, sinceTouch=" + sinceTouch + "ms)");
            return;
        }

        LauncherEvent event = new LauncherEvent(pkg, act, now, LauncherEvent.SOURCE_LOGCAT);
        Log.i(TAG, "launch " + event);
        try {
            sink.onLauncherEvent(event);
        } catch (Throwable t) {
            Log.w(TAG, "sink threw: " + t);
        }
    }

    /** 便于日志页展示"适配器还活着、处理了多少条"。 */
    public String stat() {
        return "running=" + running + ", deduped=" + deduped + ", unmatched=" + unmatched;
    }
}
