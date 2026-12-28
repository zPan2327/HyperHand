package io.github.zpan2327.hyperhand;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * HyperOS 4 原生快捷菜单 + 同触摸滑动选择（Phase 1，SystemUI 侧）。
 *
 * 设计：不绘制菜单，只做三件事：
 *   1) 读取 launcher 探针日志中的菜单几何（面板宽高 / 左上角）；
 *   2) 手指被 Rust 输入层接管期间（MOVE 被吞），按 native 计算的命中行
 *      显示一层「行高亮」覆盖窗（不拦截触摸）；
 *   3) 松手时在目标行中心注入一次原生 tap（DOWN+UP），让原生菜单项
 *      自己走 _handleTapDown/_handleTapUp/onItemClick —— 动作、原生动效与
 *      关闭生命周期全部复用原生实现。
 *
 * 日志协议（launcher 进程 native -> SystemUI）：
 *   HyperHandHook : MENU_REQ
 *   HyperHandGeom : GEOM READY w=<逻辑宽> h=<逻辑高> x=<左上x> y=<左上y>
 *   HyperHandTouch: HOVER row=<n>            （手指滑入某行/离开=-1，仅变化时）
 *   HyperHandTouch: PASS UP ... row=<n> ...  （松手；row 为目标行，-1 为无效）
 *   HyperHandTouch: PASS CANCEL              （取消）
 *
 * 开关：设置项 Cfg.K_SLIDE_ENABLED 变化时通过属性 debug.hh.swallow 同步给
 * launcher native（0/1），关闭时 native 不接管、host 不注入。
 * 熔断：注入连续失败 3 次自动停用（同步关闭 native 接管），直到用户重新开关设置项。
 */
public final class Os4NativeMenuHost {
    private static final String TAG = "HyperHandMenu";
    private static final String PROP_SWALLOW = "debug.hh.swallow";
    private static final int FUSE_THRESHOLD = 3;

    // 原生菜单布局（Flutter 逻辑像素，按原生按下态逐像素实测标定）：
    //   - 面板内左右留白 8；顶栏按钮 y=8..52（高 44）；列表自 58 起，行高 44；底部留白 8；
    //   - 按下态填充圆角 16dp；行高亮宽 = 面板宽 - 16；
    //   - 桌面 Flutter 实际换算 = 系统 density × 1.01875（3.0 → 3.05625，3 组菜单实测吻合 <1px）。
    private static final float SIDE_PAD = 8f;
    private static final float TOPBAR_TOP = 8f;
    private static final float LIST_TOP = 58f;
    private static final float ROW_H = 44f;
    private static final float CORNER_R = 16f;
    private static final float HYPER_VIEW_SCALE = 1.01875f;

    private static final Pattern P_PKG = Pattern.compile(
            "ShortcutMenuModel query package_name: Some\\(\"([^\"]+)\"\\)");
    private static final Pattern P_GEOM_READY = Pattern.compile(
            "GEOM READY w=([-0-9.]+) h=([-0-9.]+) x=([-0-9.]+) y=([-0-9.]+)" +
            " topN=(\\d+) rows=(\\d+) rh=([0-9,]*)");
    private static final Pattern P_HOVER = Pattern.compile(
            "HOVER row=(-?\\d+) x=([-0-9.]+) y=([-0-9.]+)");
    private static final Pattern P_PASS_UP = Pattern.compile(
            "PASS UP\\b.*?\\brow=(-?\\d+) x=([-0-9.]+) y=([-0-9.]+)");
    private static final Pattern P_PASS_CANCEL = Pattern.compile("PASS CANCEL");
    private static final Pattern P_ICON_TAP = Pattern.compile(
            "ICON_TAP_OPEN host=([-0-9.]+),([-0-9.]+)");

    private static volatile Os4NativeMenuHost sInstance;

    public static synchronized void start(Context ctx) {
        if (sInstance != null) return;
        sInstance = new Os4NativeMenuHost(ctx.getApplicationContext());
    }

    public static Os4NativeMenuHost instance() {
        return sInstance;
    }

    private final Context ctx;
    private final HandlerThread ht;
    private final Handler h;
    private final WindowManager wm;
    private final float density;
    private Haptics haptics;

    // --- 开关/熔断（h 线程读写；enabled/fused 用 volatile 便于 logcat 线程可见） ---
    private volatile boolean enabled;
    private volatile boolean fused;
    private int failCount;
    private Method spSetMethod;

    // --- 以下状态只在 h 线程访问 ---
    private boolean sessionArmed;
    private boolean geomReady;
    private float wLogical, hLogical, posXLogical, posYLogical;
    private int rowCount;
    private int topN;
    private final int[] rowH = new int[8];
    private int hoverRow = -1;
    private int hoverTop = -1;
    private volatile String menuPkg;
    // 覆盖窗：窗口本身固定为「整个菜单面板」大小，高亮是其内部一个子 View。
    // 切换高亮时只改子 View 的布局参数（进程内立即生效），窗口 bounds 不变——
    // 避免系统对窗口 relayout bounds 变化做平滑过渡（顶栏 ↔ 菜单项之间的滑动/变形动画）。
    private View overlay;        // FrameLayout 根容器（= 面板 bbox）
    private View hlView;         // 高亮块（16dp 圆角填充）
    private GradientDrawable overlayBg;
    private WindowManager.LayoutParams overlayLp;
    private boolean overlayOk;

    private Os4NativeMenuHost(Context c) {
        ctx = c;
        float baseDensity = c.getResources().getDisplayMetrics().density;
        float scale = 1f;
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Method get = sp.getMethod("get", String.class, String.class);
            Object hv = get.invoke(null, "persist.sys.hyper_view_scale", "false");
            if ("true".equals(String.valueOf(hv))) scale = HYPER_VIEW_SCALE;
        } catch (Throwable t) {
            Log.w(TAG, "read hyper_view_scale failed: " + t);
        }
        density = baseDensity * scale;
        wm = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
        try {
            haptics = Haptics.get(ctx);
        } catch (Throwable t) {
            Log.w(TAG, "haptics unavailable: " + t);
        }
        ht = new HandlerThread("HH-NativeMenu");
        ht.start();
        h = new Handler(ht.getLooper());
        h.post(this::ensureOverlay);
        // 初始同步一次设置项，并监听变化
        h.post(() -> applySetting(true));
        try {
            ContentObserver co = new ContentObserver(h) {
                @Override
                public void onChange(boolean self) {
                    applySetting(true);
                }
            };
            ctx.getContentResolver().registerContentObserver(
                    Settings.Global.getUriFor(Cfg.K_SLIDE_ENABLED), false, co);
        } catch (Throwable t) {
            Log.w(TAG, "register setting observer failed: " + t);
        }
        Thread t = new Thread(this::readerLoop, "HH-menu-logcat");
        t.setDaemon(true);
        t.start();
        Log.i(TAG, "started, density=" + density + " (base=" + baseDensity + " scale=" + scale + ")");
    }

    private void applySetting(boolean resetFuse) {
        boolean en;
        try {
            en = Cfg.boolOf(ctx.getContentResolver(), Cfg.K_SLIDE_ENABLED, true);
        } catch (Throwable t) {
            en = false;
            Log.w(TAG, "read setting failed: " + t);
        }
        if (resetFuse) {
            failCount = 0;
            fused = false;
        }
        enabled = en && !fused;
        Log.i(TAG, "slide setting=" + en + " fused=" + fused + " enabled=" + enabled);
        pushNativeEnabled(enabled);
        if (!enabled) {
            sessionArmed = false;
            hoverRow = -1;
            hoverTop = -1;
            hideHighlight();
        }
    }

    /** 通过 SystemProperties.set 同步属性给 launcher native（反射，避免编译期 hidden API 问题）。 */
    private void pushNativeEnabled(boolean on) {
        try {
            if (spSetMethod == null) {
                Class<?> sp = Class.forName("android.os.SystemProperties");
                spSetMethod = sp.getMethod("set", String.class, String.class);
            }
            spSetMethod.invoke(null, PROP_SWALLOW, on ? "1" : "0");
            Log.i(TAG, "native " + PROP_SWALLOW + "=" + (on ? "1" : "0") + " ok");
        } catch (Throwable t) {
            Log.w(TAG, "set property " + PROP_SWALLOW + " failed: " + t);
        }
    }

    private void noteFailure(String why) {
        failCount++;
        Log.w(TAG, "failure #" + failCount + " (" + why + ")");
        if (failCount >= FUSE_THRESHOLD && !fused) {
            fused = true;
            enabled = false;
            sessionArmed = false;
            hoverRow = -1;
            hoverTop = -1;
            hideHighlight();
            pushNativeEnabled(false);
            Log.w(TAG, "FUSE opened after " + FUSE_THRESHOLD
                    + " failures -> disabled until setting toggled");
        }
    }

    private void resetSession() {
        sessionArmed = true;
        geomReady = false;
        wLogical = hLogical = posXLogical = posYLogical = 0f;
        rowCount = 0;
        topN = 0;
        for (int i = 0; i < rowH.length; ++i) rowH[i] = 0;
        hoverRow = -1;
        hoverTop = -1;
        hideHighlight();
    }

    private void hideHighlight() {
        if (overlayOk && hlView != null) {
            try {
                hlView.setVisibility(View.GONE);
            } catch (Throwable ignore) {
            }
        }
    }

    private void ensureOverlay() {
        try {
            overlayBg = new GradientDrawable();
            // 原生按下态实测：0x22000000 叠加 + 16dp 圆角
            overlayBg.setColor(0x22000000);
            overlayBg.setCornerRadius(CORNER_R * density);
            FrameLayout root = new FrameLayout(ctx);
            root.setClipChildren(false);
            hlView = new View(ctx);
            hlView.setBackground(overlayBg);
            hlView.setVisibility(View.GONE);
            FrameLayout.LayoutParams hlLp = new FrameLayout.LayoutParams(1, 1);
            hlLp.gravity = Gravity.TOP | Gravity.START;
            root.addView(hlView, hlLp);
            overlay = root;
            overlayLp = new WindowManager.LayoutParams(
                    1, 1,
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                    PixelFormat.TRANSLUCENT);
            overlayLp.gravity = Gravity.TOP | Gravity.START;
            overlayLp.x = 0;
            overlayLp.y = 0;
            overlayLp.windowAnimations = 0; // 禁用窗口显隐/relayout 过渡动画
            wm.addView(overlay, overlayLp);
            overlayOk = true;
            Log.i(TAG, "overlay window added");
        } catch (Throwable t) {
            overlayOk = false;
            Log.w(TAG, "overlay window failed: " + t);
        }
    }

    /** 把覆盖窗固定到当前菜单面板的 bbox（只在几何就绪/会话开始时改一次，此时高亮不可见）。 */
    private void setPanelBounds() {
        if (overlay == null || overlayLp == null || !overlayOk || !geomReady) return;
        try {
            float d = density;
            overlayLp.x = Math.round(posXLogical * d);
            overlayLp.y = Math.round(posYLogical * d);
            overlayLp.width = Math.max(1, (int) Math.ceil(wLogical * d));
            overlayLp.height = Math.max(1, (int) Math.ceil(hLogical * d));
            wm.updateViewLayout(overlay, overlayLp);
        } catch (Throwable t) {
            Log.w(TAG, "setPanelBounds failed: " + t);
        }
        hideHighlight();
    }

    /** 第 row 行在面板内的顶部偏移与高度（逻辑像素）；行高来自 Dart 控制器实测（含折行项）。 */
    private float rowTop(int row) {
        float y = LIST_TOP;
        for (int i = 0; i < row && i < rowH.length; ++i) {
            y += rowH[i] > 0 ? rowH[i] : ROW_H;
        }
        return y;
    }

    private float rowHeight(int row) {
        return (row >= 0 && row < rowH.length && rowH[row] > 0) ? rowH[row] : ROW_H;
    }

    private void showHighlight(int row) {
        if (row < 0) {
            hideHighlight();
            return;
        }
        float d = density;
        showRect((posXLogical + SIDE_PAD) * d,
                (posYLogical + rowTop(row)) * d,
                (wLogical - 2f * SIDE_PAD) * d,
                rowHeight(row) * d);
    }

    private void showTopHighlight(int idx, int n) {
        float d = density;
        float cellW = (wLogical - 2f * SIDE_PAD) / n;
        // 顶栏按钮按下态：均分 (W-16) 宽，高 44，y=panelTop+8
        showRect((posXLogical + SIDE_PAD + idx * cellW) * d,
                (posYLogical + TOPBAR_TOP) * d,
                cellW * d,
                ROW_H * d);
    }

    /** x/y/w/h 为屏幕绝对物理像素；换算为面板窗口内部坐标后直接改子 View 布局（无过渡动画）。 */
    private void showRect(float x, float y, float w, float h) {
        if (overlay == null || hlView == null || !overlayOk) return;
        try {
            int lx = Math.round(x) - overlayLp.x;
            int ly = Math.round(y) - overlayLp.y;
            int lw = Math.max(1, (int) Math.ceil(w));
            int lh = Math.max(1, (int) Math.ceil(h));
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) hlView.getLayoutParams();
            if (lp == null) {
                lp = new FrameLayout.LayoutParams(lw, lh);
                lp.gravity = Gravity.TOP | Gravity.START;
            }
            if (lp.leftMargin != lx || lp.topMargin != ly || lp.width != lw || lp.height != lh) {
                lp.leftMargin = lx;
                lp.topMargin = ly;
                lp.width = lw;
                lp.height = lh;
                hlView.setLayoutParams(lp);
            }
            if (hlView.getVisibility() != View.VISIBLE) hlView.setVisibility(View.VISIBLE);
        } catch (Throwable t) {
            Log.w(TAG, "showRect failed: " + t);
        }
    }

    private void playHaptic() {
        // 旧版滑选体验：每滑到一个新菜单项（含顶栏按钮）给一记「设置」边界回弹同款震动。
        try {
            if (haptics != null) haptics.rebound();
        } catch (Throwable t) {
            Log.w(TAG, "haptic rebound failed: " + t);
        }
    }

    /** 真值来自 Dart 控制器顶栏按钮列表；仅当元数据缺失时按包名兜底。 */
    private int topActionCount() {
        if (topN > 0) return topN;
        String p = menuPkg;
        if (p == null) return 2;
        try {
            android.content.pm.ApplicationInfo ai =
                    ctx.getPackageManager().getApplicationInfo(p, 0);
            boolean sys = (ai.flags & android.content.pm.ApplicationInfo.FLAG_SYSTEM) != 0;
            return sys ? 2 : 3;
        } catch (Throwable t) {
            return 2;
        }
    }

    private void handleLine(String line) {
        if (line == null) return;
        try {
            Matcher pkgM = P_PKG.matcher(line);
            if (pkgM.find()) {
                String p = pkgM.group(1);
                if (!p.equals(menuPkg)) {
                    menuPkg = p;
                    Log.i(TAG, "menu pkg=" + p);
                }
                return;
            }
            if (line.contains("MENU_REQ")) {
                if (!enabled || fused) {
                    Log.i(TAG, "MENU_REQ ignored (enabled=" + enabled + " fused=" + fused + ")");
                    return;
                }
                resetSession();
                Log.i(TAG, "MENU_REQ -> session armed");
                return;
            }
            if (line.contains("MENU_HIDE")) {
                Log.i(TAG, "MENU_HIDE -> hide");
                hoverRow = -1;
                hoverTop = -1;
                sessionArmed = false;
                hideHighlight();
                return;
            }
            // 菜单开着时再次点击宿主图标：等原生菜单关闭动画结束再补一次 tap 打开 App。
            Matcher tm = P_ICON_TAP.matcher(line);
            if (tm.find()) {
                if (!enabled || fused) return;
                final float hx = Float.parseFloat(tm.group(1));
                final float hy = Float.parseFloat(tm.group(2));
                Log.i(TAG, "ICON_TAP_OPEN host=(" + hx + "," + hy + "), reopen after close");
                // 实测 hideOverlay → animationFinish 约 450~470ms，留余量等菜单完全收起，
                // 否则注入的 tap 会被正在关闭的菜单层吞掉。
                h.postDelayed(() -> injectTapAt(hx, hy, "reopen-icon"), 650L);
                return;
            }
            if (!sessionArmed) return;

            Matcher m;
            if ((m = P_GEOM_READY.matcher(line)).find()) {
                wLogical = Float.parseFloat(m.group(1));
                hLogical = Float.parseFloat(m.group(2));
                posXLogical = Float.parseFloat(m.group(3));
                posYLogical = Float.parseFloat(m.group(4));
                geomReady = true;
                topN = Integer.parseInt(m.group(5));
                rowCount = Integer.parseInt(m.group(6));
                String rhsRaw = m.group(7);
                String[] rhs = rhsRaw.isEmpty() ? new String[0] : rhsRaw.split(",");
                for (int i = 0; i < rowH.length; ++i) {
                    rowH[i] = (i < rhs.length && !rhs[i].isEmpty())
                            ? Integer.parseInt(rhs[i]) : 0;
                }
                setPanelBounds();
                Log.i(TAG, "geom ready panel=[" + (posXLogical * density) + "," +
                        (posYLogical * density) + "] w=" + (wLogical * density) +
                        " h=" + (hLogical * density) + " topN=" + topN + " rows=" + rowCount);
                return;
            }
            if ((m = P_HOVER.matcher(line)).find()) {
                if (!geomReady) return;
                int row = Integer.parseInt(m.group(1));
                float hx = Float.parseFloat(m.group(2));
                float hy = Float.parseFloat(m.group(3));
                if (row >= 0) {
                    if (row != hoverRow || hoverTop != -1) {
                        hoverRow = row;
                        hoverTop = -1;
                        Log.i(TAG, "hover row=" + row);
                        showHighlight(row);
                        playHaptic();
                    }
                } else if (row == -2) {
                    // 顶栏操作区：按 x 命中等分按钮（N 来自 Dart 控制器真实顶栏列表）
                    int n = topActionCount();
                    float d = density;
                    float cellW = (wLogical - 2f * SIDE_PAD) / n;
                    int idx = (int) Math.floor((hx / d - posXLogical - SIDE_PAD) / cellW);
                    if (idx < 0) idx = 0;
                    if (idx >= n) idx = n - 1;
                    if (hoverRow != -2 || idx != hoverTop) {
                        hoverRow = -2;
                        hoverTop = idx;
                        Log.i(TAG, "hover top idx=" + idx + "/" + n + " x=" + hx + " pkg=" + menuPkg);
                        showTopHighlight(idx, n);
                        playHaptic();
                    }
                } else {
                    if (hoverRow != -1 || hoverTop != -1) {
                        hoverRow = -1;
                        hoverTop = -1;
                        Log.i(TAG, "hover none");
                        hideHighlight();
                    }
                }
                return;
            }
            if ((m = P_PASS_UP.matcher(line)).find()) {
                int row = Integer.parseInt(m.group(1));
                float rx = Float.parseFloat(m.group(2));
                float ry = Float.parseFloat(m.group(3));
                Log.i(TAG, "release row=" + row + " at (" + rx + "," + ry + ") hoverRow=" + hoverRow);
                sessionArmed = false;
                if (row >= 0) {
                    if (geomReady) {
                        // 留一点时间让 launcher 先把「原始手指 UP」处理完，避免注入的 tap
                        // 被当成第二根手指（会触发 onSecondaryPointerDown 直接关菜单）。
                        // 覆盖高亮保持到注入 tap 的 DOWN 生效，由原生按下态无缝接力，
                        // 避免「松手→高亮消失→120ms 空窗→原生按下态闪现」的菜单闪烁。
                        final int r = row;
                        h.postDelayed(() -> injectTapAtRow(r), 120L);
                    } else {
                        hideHighlight();
                        noteFailure("geom not ready at release");
                    }
                } else if (row == -2 && geomReady) {
                    // 顶栏操作区（图标行/应用信息）：无法按行中心对齐，直接按松手坐标注入，
                    // 由 Flutter 原生命中测试判断点中哪个按钮。
                    final float tx = rx, ty = ry;
                    h.postDelayed(() -> injectTapAt(tx, ty, "topbar"), 120L);
                } else {
                    hideHighlight();
                }
                return;
            }
            if (P_PASS_CANCEL.matcher(line).find()) {
                Log.i(TAG, "cancel -> hide");
                hideHighlight();
                sessionArmed = false;
            }
        } catch (Throwable t) {
            Log.w(TAG, "parse error: " + t + " line=" + line);
        }
    }

    private void injectTapAtRow(int row) {
        float cx = (posXLogical + wLogical / 2f) * density;
        float cy = (posYLogical + rowTop(row) + rowHeight(row) / 2f) * density;
        injectTapAt(cx, cy, "row=" + row);
    }

    private void injectTapAt(float cx, float cy, String label) {
        if (!enabled || fused) {
            Log.i(TAG, "inject skipped (enabled=" + enabled + " fused=" + fused + ")");
            hideHighlight();
            return;
        }
        Log.i(TAG, "inject native tap " + label + " at (" + cx + "," + cy + ")");
        final Object im;
        final Method inject;
        try {
            im = ctx.getSystemService("input");
            inject = im.getClass().getMethod("injectInputEvent", InputEvent.class, int.class);
            inject.setAccessible(true);
        } catch (Throwable t) {
            noteFailure("input service unavailable: " + t);
            hideHighlight();
            return;
        }
        final long downTime = SystemClock.uptimeMillis();
        try {
            MotionEvent down = MotionEvent.obtain(downTime, downTime,
                    MotionEvent.ACTION_DOWN, cx, cy, 0);
            down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            inject.invoke(im, down, 0); // INJECT_INPUT_EVENT_MODE_ASYNC
            down.recycle();
            Log.i(TAG, "inject DOWN ok");
            // 原生 _handleTapDown 已收到注入 DOWN 并开始画按下态，稍等一帧再撤覆盖高亮，
            // 两者位置/颜色/圆角一致（误差 ≤1px），视觉上一次连续高亮，无空窗与闪跳。
            h.postDelayed(this::hideHighlight, 10L);
        } catch (Throwable t) {
            noteFailure("inject DOWN failed: " + t);
            hideHighlight();
            return;
        }
        h.postDelayed(() -> {
            try {
                long now = SystemClock.uptimeMillis();
                MotionEvent up = MotionEvent.obtain(downTime, now,
                        MotionEvent.ACTION_UP, cx, cy, 0);
                up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                inject.invoke(im, up, 0);
                up.recycle();
                Log.i(TAG, "inject UP ok");
            } catch (Throwable t) {
                noteFailure("inject UP failed: " + t);
            }
        }, 45L);
    }

    private void readerLoop() {
        // logcat 子进程可能被系统清理 / 流被截断；线程一旦退出模块就再也收不到
        // MENU_REQ / GEOM / HOVER / PASS UP，滑选会静默失效直到重启 SystemUI。
        // 与 LogcatLauncherAdapter 一样做成断线重连，保证长期可用。
        while (true) {
            Process proc = null;
            try {
                ProcessBuilder pb = new ProcessBuilder("logcat", "-v", "brief", "-T", "1",
                        "-s", "HyperHandHook:I", "HyperHandGeom:I", "HyperHandTouch:I",
                        "hyper_launcher_app:I");
                pb.redirectErrorStream(true);
                proc = pb.start();
                Log.i(TAG, "logcat reader attached");
                try (BufferedReader br = new BufferedReader(
                        new InputStreamReader(proc.getInputStream()))) {
                    String line;
                    while ((line = br.readLine()) != null) {
                        final String l = line;
                        h.post(() -> handleLine(l));
                    }
                }
                Log.w(TAG, "logcat reader EOF, reconnecting");
            } catch (Throwable t) {
                Log.w(TAG, "logcat reader failed: " + t);
            } finally {
                if (proc != null) proc.destroy();
            }
            try {
                Thread.sleep(1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }
}
