package io.github.zpan2327.hyperhand;

/**
 * 一次"用户从桌面启动了某个应用"的事件。
 *
 * <p>HyperOS 4 的桌面是 Flutter + Rust 实现（APK 内零 dex，业务逻辑在
 * {@code libapp.so} 的 Dart AOT 里），Java 层既没有 {@code DragController}
 * 这类可 Hook 的类，实测 LSPosed 也没有把模块注入到 {@code com.miui.home} 进程，
 * 所以传统"hook 图标点击回调"的路子在这台机器上完全走不通。</p>
 *
 * <p>本类只描述事实，不关心来源：谁识别出来的（桌面日志 / 旧版 Java Hook /
 * 系统启动事件）都由 {@link #source} 标明，业务层拿到的是统一形状。</p>
 */
public final class LauncherEvent {

    /** 来源：桌面自身日志里的 AppIconLaunchWrapper。 */
    public static final String SOURCE_LOGCAT = "logcat";
    /** 来源：OS3 及以前的 Java Hook（保留位）。 */
    public static final String SOURCE_LEGACY = "legacy";
    /** 来源：system_server 的 Activity 启动拦截（保留位）。 */
    public static final String SOURCE_SYSTEM_SERVER = "system_server";

    /** 目标应用包名，例如 {@code com.tencent.mm}。 */
    public final String packageName;

    /** 目标 Activity 名；日志里拿不到时为 null。 */
    public final String activityName;

    /** 事件产生的时刻（{@link android.os.SystemClock#elapsedRealtime()}）。 */
    public final long timestamp;

    /** 见上面的 {@code SOURCE_*} 常量。 */
    public final String source;

    public LauncherEvent(String packageName, String activityName, long timestamp, String source) {
        this.packageName = packageName;
        this.activityName = activityName;
        this.timestamp = timestamp;
        this.source = source;
    }

    public boolean hasActivity() {
        return activityName != null && activityName.length() > 0;
    }

    @Override
    public String toString() {
        return "LauncherEvent{" + (hasActivity() ? packageName + "/" + activityName : packageName)
                + ", source=" + source + ", t=" + timestamp + "}";
    }
}
