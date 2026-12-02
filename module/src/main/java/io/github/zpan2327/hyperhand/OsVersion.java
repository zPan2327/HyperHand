package io.github.zpan2327.hyperhand;

import android.os.Build;

import java.lang.reflect.Method;

/**
 * 系统版本探测 —— 用来按 OS 大版本切换 Hook 策略。
 *
 * <p>背景：HyperOS 4（澎湃 4）把桌面 {@code com.miui.home} 整个换成了 Flutter 实现
 * （APK 内零个 dex，业务逻辑编译进 {@code libapp.so} 的 Dart AOT 机器码），
 * 原来挂在 {@code NavStubView} / {@code DragController} / {@code StatusBarSwipeController}
 * 这些 Java 类上的 Hook 全部失效。而 SystemUI / system_server 仍是 Java（Kotlin），
 * 那边的 Hook 继续可用。</p>
 *
 * <p>所以需要一个"现在是哪一代"的判断，让两套实现共存于同一个 APK：</p>
 * <ul>
 *   <li>OS3 及以前：桌面是 Java，走原来的 Java Hook（{@code ShortcutSlide} 等）；</li>
 *   <li>OS4 起：桌面是 Flutter，桌面侧 Java Hook 一律不装，改用模块自建的能力。</li>
 * </ul>
 *
 * <p>判定优先用小米自带的 {@code ro.mi.os.version.code}（整数，最稳），
 * 其次退回 {@code ro.mi.os.version.name} 解析，最后才看 {@link Build.VERSION}。
 * 全部走反射读 {@code android.os.SystemProperties} —— 它是隐藏 API，
 * 直接引用在非系统进程会报 NoSuchMethodError。</p>
 */
public final class OsVersion {

    /** 无法判定。 */
    public static final int UNKNOWN = 0;
    /** MIUI / HyperOS 3 及以前：桌面为 Java/View 实现。 */
    public static final int OS3 = 3;
    /** HyperOS 4 起：桌面为 Flutter 实现。 */
    public static final int OS4 = 4;

    private static volatile int sCode = -1;
    private static volatile String sName;

    private OsVersion() {
    }

    /** 大版本号：3 / 4 / 0（未知）。结果缓存，进程内只探一次。 */
    public static int code() {
        int c = sCode;
        if (c >= 0) return c;
        c = detect();
        sCode = c;
        return c;
    }

    /** 桌面是否为 Flutter 实现（决定桌面侧 Java Hook 要不要装）。 */
    public static boolean isFlutterLauncher() {
        return code() >= OS4;
    }

    /** 人类可读的版本串，用于日志与设置页展示。 */
    public static String describe() {
        String n = sName;
        if (n != null) return n;
        String name = prop("ro.mi.os.version.name");
        if (name == null || name.isEmpty()) {
            name = prop("ro.miui.ui.version.name");
        }
        if (name == null || name.isEmpty()) {
            name = "Android " + Build.VERSION.RELEASE;
        }
        sName = name;
        return name;
    }

    private static int detect() {
        Integer byCode = intProp("ro.mi.os.version.code");
        if (byCode != null && byCode > 0) {
            return byCode >= 4 ? OS4 : OS3;
        }
        // 老机型没有 ro.mi.os.*，只有 ro.miui.ui.version.name（V816 这类）
        String name = prop("ro.mi.os.version.name");
        if (name != null && name.length() > 0) {
            int v = leadingNumber(name.replace("OS", ""));
            if (v > 0) return v >= 4 ? OS4 : OS3;
        }
        String miui = prop("ro.miui.ui.version.name");
        if (miui != null && miui.length() > 0) {
            // V816 / V14x 都属 OS3 一代（桌面仍是 Java）
            return OS3;
        }
        return UNKNOWN;
    }

    private static int leadingNumber(String s) {
        int i = 0;
        while (i < s.length() && !Character.isDigit(s.charAt(i))) i++;
        int j = i;
        while (j < s.length() && Character.isDigit(s.charAt(j))) j++;
        if (j == i) return 0;
        try {
            return Integer.parseInt(s.substring(i, j));
        } catch (Throwable t) {
            return 0;
        }
    }

    private static Integer intProp(String key) {
        String v = prop(key);
        if (v == null || v.isEmpty()) return null;
        try {
            return Integer.parseInt(v.trim());
        } catch (Throwable t) {
            return null;
        }
    }

    /** 反射读 {@code android.os.SystemProperties.get(String)}。 */
    private static String prop(String key) {
        try {
            Class<?> cls = Class.forName("android.os.SystemProperties");
            Method get = cls.getMethod("get", String.class);
            Object v = get.invoke(null, key);
            return v instanceof String ? (String) v : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
