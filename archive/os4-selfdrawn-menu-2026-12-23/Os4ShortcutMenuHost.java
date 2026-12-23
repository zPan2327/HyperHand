package io.github.zpan2327.hyperhand;

import android.app.Instrumentation;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ApplicationInfo;
import android.content.pm.LauncherApps;
import android.content.pm.PackageManager;
import android.content.pm.ShortcutInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.Log;
import android.view.KeyEvent;
import android.view.MotionEvent;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * OS4 自绘 Glass 快捷菜单的 SystemUI 侧调度器（方案 A）。
 *
 * <p>链路（2026-12-19 定稿版，无 BACK 时序竞争）：</p>
 * <ol>
 *   <li>桌面 native hook 只挂 {@code Workspace._showShortcutMenu} 一个冷函数，长按时只打一行
 *       {@code HyperHandHook: MENU_REQ}（不读内存、不改桌面行为）。</li>
 *   <li>桌面自己的日志随后输出 {@code ShortcutMenuModel query package_name: Some("pkg")}，
 *       本类直接解析它拿包名（版本无关，比对象图扫描可靠）。</li>
 *   <li>拿到包名后：<b>先注入一次 BACK 关掉原生菜单</b>（此时焦点一定在桌面），等约 140ms
 *       再启动 {@link QuickMenuActivity}（可聚焦、可触摸）；数据（快捷方式/图标/系统操作）
 *       由 SystemUI 的 LauncherApps 权限代取并通过 Intent 传入。</li>
 *   <li>原始长按手势还在桌面窗口里进行：OneHandedTouchHandler 的全局触摸监视把
 *       MOVE/UP 坐标广播给 Activity 做高亮/滑选（Activity READY 前的先缓存后回放）。</li>
 *   <li>选中项通过广播回到这里执行（SystemUI 有权限）：快捷方式 startShortcut，
 *       应用信息/卸载走系统 Intent。</li>
 * </ol>
 *
 * <p>严格约束：绝不 hook Flutter 手势分发。BACK 只在启动 Activity 之前发一次。</p>
 */
public final class Os4ShortcutMenuHost {

    private static final String TAG = "HyperHandMenu";
    private static volatile Os4ShortcutMenuHost sInstance;
    private static final int MAX_SHORTCUTS = 6;
    private static final int ICON_PX = 96; // 32dp @ xhdpi480
    private static final long DEDUP_MS = 450L;
    private static final long BACK_LAND_MS = 140L;   // 给注入的 BACK 落地留的时间
    private static final long TRIGGER_DELAY_MS = 300L; // 等原生菜单完成显示/进入可关闭状态后再发 BACK
    private static final long SESSION_TIMEOUT_MS = 4000L;

    public static Os4ShortcutMenuHost instance() {
        return sInstance;
    }

    public static synchronized Os4ShortcutMenuHost start(Context ctx) {
        if (ctx == null) return null;
        if (sInstance == null) {
            sInstance = new Os4ShortcutMenuHost(ctx.getApplicationContext());
        }
        sInstance.ensureStarted();
        return sInstance;
    }

    private final Context ctx;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "HH-menu-prep");
        t.setDaemon(true);
        return t;
    });

    private volatile boolean started;
    private volatile boolean sessionActive;
    private volatile boolean activityReady;
    private String token;
    private String pkg;
    private int sessionSeq;
    private final List<TouchEv> pending = new ArrayList<>();

    // 全局触摸轨迹（定位锚点 / 初始手势转发）
    private float lastX, lastY;
    private long lastTouchAt;
    private int lastAction = -1;

    // 桌面日志
    private static final Pattern MENU_PKG_PATTERN = Pattern.compile(
            "ShortcutMenuModel query package_name: Some\\(\"([^\"]+)\"\\)");
    private volatile String lastMenuPkg;
    private volatile long lastMenuPkgAt;

    // 待触发的一次长按菜单请求
    private volatile boolean pendingMenu;
    private volatile long pendingReqAt;
    private volatile float pendingX, pendingY;
    private volatile boolean triggerScheduled;
    private long lastRequestWall;
    private String lastRequestPkg;

    private static final class TouchEv {
        final int action;
        final float x, y;
        TouchEv(int a, float x, float y) { this.action = a; this.x = x; this.y = y; }
    }

    private Os4ShortcutMenuHost(Context ctx) {
        this.ctx = ctx;
    }

    private synchronized void ensureStarted() {
        if (started) return;
        started = true;
        try {
            IntentFilter f = new IntentFilter(QuickMenuContract.ACTION_CONTROL);
            ctx.registerReceiver(controlReceiver, f, Context.RECEIVER_EXPORTED);
            Log.i(TAG, "control receiver registered");
        } catch (Throwable t) {
            Log.w(TAG, "register control receiver failed: " + t);
        }
        Thread logcat = new Thread(this::logcatLoop, "HH-menu-logcat");
        logcat.setDaemon(true);
        logcat.start();
        Log.i(TAG, "started, pkg=" + ctx.getPackageName());
    }

    // -------------------------------------------------------------- 触摸跟踪

    /** 由 HyperHand 的 OneHandedTouchHandler 监视器回调（主线程）。 */
    public void onTouchEvent(MotionEvent me) {
        if (me == null) return;
        float x, y;
        try {
            x = me.getRawX();
            y = me.getRawY();
        } catch (Throwable t) {
            x = me.getX();
            y = me.getY();
        }
        int action = me.getActionMasked();
        lastX = x;
        lastY = y;
        lastTouchAt = SystemClock.elapsedRealtime();
        lastAction = action;

        if (!sessionActive) return;
        if (action == MotionEvent.ACTION_DOWN) return;
        deliverTouch(action, x, y);
    }

    private void deliverTouch(int action, float x, float y) {
        if (!activityReady) {
            synchronized (pending) {
                if (pending.size() < 300) pending.add(new TouchEv(action, x, y));
            }
            return;
        }
        broadcastTouch(action, x, y);
    }

    private void broadcastTouch(int action, float x, float y) {
        try {
            Intent i = new Intent(QuickMenuContract.ACTION_TOUCH);
            i.setPackage(QuickMenuContract.PKG_SELF);
            i.putExtra(QuickMenuContract.EXTRA_TOKEN, token);
            i.putExtra(QuickMenuContract.EXTRA_TOUCH_ACTION, action);
            i.putExtra(QuickMenuContract.EXTRA_X, x);
            i.putExtra(QuickMenuContract.EXTRA_Y, y);
            ctx.sendBroadcast(i);
        } catch (Throwable t) {
            Log.w(TAG, "broadcastTouch failed: " + t);
        }
    }

    // -------------------------------------------------------------- 日志通道

    private void logcatLoop() {
        while (true) {
            try {
                java.lang.Process p = new ProcessBuilder("logcat", "-v", "brief", "-T", "1",
                        "-s", "HyperHandHook:I", "hyper_launcher_app:I")
                        .redirectErrorStream(true).start();
                Log.i(TAG, "logcat attached");
                try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                    String line;
                    while ((line = r.readLine()) != null) {
                        try {
                            handleLogLine(line);
                        } catch (Throwable t) {
                            Log.w(TAG, "handle log failed: " + t);
                        }
                    }
                }
            } catch (Throwable t) {
                Log.w(TAG, "logcat reader error: " + t);
            }
            try {
                Thread.sleep(2000L);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void handleLogLine(String line) {
        Matcher m = MENU_PKG_PATTERN.matcher(line);
        if (m.find()) {
            lastMenuPkg = m.group(1);
            lastMenuPkgAt = SystemClock.elapsedRealtime();
        }
        if (line.indexOf("MENU_REQ") >= 0) {
            onMenuReqSignal();
            return;
        }
        // 桌面查询完快捷方式（count 出来了）→ 原生菜单马上就要显示/已显示
        if (line.indexOf("ShortcutMenuModel query result count") >= 0) {
            maybeScheduleTrigger();
        }
    }

    private void onMenuReqSignal() {
        try {
            if (!Cfg.get(ctx).slideEnabled) {
                Log.i(TAG, "slideEnabled=false, ignore MENU_REQ");
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "Cfg read failed: " + t);
        }
        pendingReqAt = SystemClock.elapsedRealtime();
        pendingX = lastTouchAt > 0 ? lastX : (getScreenW() / 2f);
        pendingY = lastTouchAt > 0 ? lastY : (getScreenH() / 2f);
        pendingMenu = true;
        triggerScheduled = false;
        Log.i(TAG, "MENU_REQ received, waiting launcher pkg/query");

        // 兜底：320ms 内没等到 "query result count" 日志的，用已有 package_name 触发
        final long reqAt = pendingReqAt;
        worker.execute(() -> {
            try {
                Thread.sleep(320L);
                if (pendingMenu && !triggerScheduled && pendingReqAt == reqAt) {
                    Log.i(TAG, "query result log timeout, fallback trigger by pkg log");
                    maybeScheduleTrigger();
                }
            } catch (Throwable ignored) {
            }
        });
    }

    /** 由 logcat 线程 / 兜底线程调用；条件满足且只调度一次。 */
    private void maybeScheduleTrigger() {
        if (!pendingMenu || triggerScheduled) return;
        String p = lastMenuPkg;
        long at = lastMenuPkgAt;
        if (p == null || at < pendingReqAt - 50L) return; // 包名还不是这次长按的
        triggerScheduled = true;
        pendingMenu = false;

        final String target = p;
        final float ax = pendingX, ay = pendingY;
        main.postDelayed(() -> beginForTarget(target, ax, ay), TRIGGER_DELAY_MS);
    }

    private float getScreenW() {
        return ctx.getResources().getDisplayMetrics().widthPixels;
    }

    private float getScreenH() {
        return ctx.getResources().getDisplayMetrics().heightPixels;
    }

    // -------------------------------------------------------------- 触发流程

    private void beginForTarget(String target, float anchorX, float anchorY) {
        try {
            if (sessionActive) {
                Log.i(TAG, "session already active, ignore new target");
                return;
            }
            if (!isInstalled(target)) {
                Log.i(TAG, "pkg not installed: " + target);
                return;
            }
            long wall = SystemClock.elapsedRealtime();
            synchronized (this) {
                if (target.equals(lastRequestPkg) && wall - lastRequestWall < DEDUP_MS) {
                    Log.i(TAG, "dedup request for " + target);
                    return;
                }
                lastRequestPkg = target;
                lastRequestWall = wall;
            }

            // ① 先关掉原生菜单（此刻焦点一定还在桌面；Activity 尚未启动，不会被误伤）
            injectBackAsync();
            long backAt = SystemClock.elapsedRealtime();

            // ② 后台准备菜单数据（快捷方式/图标），等 BACK 落地后再启动 Activity
            worker.execute(() -> {
                try {
                    MenuData data = buildMenuData(target);
                    long wait = BACK_LAND_MS - (SystemClock.elapsedRealtime() - backAt);
                    if (wait < 0) wait = 0;
                    main.postDelayed(() -> startSession(target, anchorX, anchorY, data), wait);
                } catch (Throwable t) {
                    Log.w(TAG, "menu prepare failed: " + t);
                }
            });
        } catch (Throwable t) {
            Log.w(TAG, "beginForTarget failed: " + t);
        }
    }

    private boolean isInstalled(String p) {
        try {
            return ctx.getPackageManager().getApplicationInfo(p, 0) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    // -------------------------------------------------------------- 菜单数据

    private static final class MenuData {
        int[] actions;
        ArrayList<String> labels = new ArrayList<>();
        ArrayList<String> shortcutIds = new ArrayList<>();
        ArrayList<Bitmap> icons = new ArrayList<>();
    }

    private MenuData buildMenuData(String target) {
        MenuData d = new MenuData();
        PackageManager pm = ctx.getPackageManager();
        LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
        int densityDpi = ctx.getResources().getDisplayMetrics().densityDpi;

        // 1) App 快捷方式（QQ 扫一扫 / 相机 自拍 等）
        try {
            if (la != null) {
                LauncherApps.ShortcutQuery q = new LauncherApps.ShortcutQuery();
                q.setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC
                        | LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST
                        | LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED);
                q.setPackage(target);
                List<ShortcutInfo> sis = la.getShortcuts(q, Process.myUserHandle());
                Log.i(TAG, "shortcuts(" + target + ") count=" + (sis == null ? -1 : sis.size()));
                if (sis != null) {
                    for (ShortcutInfo si : sis) {
                        if (d.labels.size() >= MAX_SHORTCUTS) break;
                        CharSequence lab = si.getShortLabel();
                        if (lab == null || lab.toString().trim().isEmpty()) lab = si.getLongLabel();
                        if (lab == null || lab.toString().trim().isEmpty()) continue;
                        Drawable dr = null;
                        try {
                            dr = la.getShortcutBadgedIconDrawable(si, densityDpi);
                        } catch (Throwable ignored) {}
                        if (dr == null) {
                            try { dr = pm.getApplicationIcon(target); } catch (Throwable ignored) {}
                        }
                        d.labels.add(lab.toString());
                        d.shortcutIds.add(si.getId());
                        d.icons.add(drawableToBitmap(dr, ICON_PX));
                    }
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "getShortcuts failed: " + t);
        }

        // 2) 顶部图标操作行：应用信息 +（第三方）卸载
        boolean systemApp = false;
        try {
            ApplicationInfo ai = pm.getApplicationInfo(target, 0);
            systemApp = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                    && (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0;
        } catch (Throwable ignored) {}
        if (systemApp) {
            d.actions = new int[] { QuickMenuContract.KIND_APP_INFO };
        } else {
            d.actions = new int[] { QuickMenuContract.KIND_APP_INFO, QuickMenuContract.KIND_UNINSTALL };
        }
        return d;
    }

    private static Bitmap drawableToBitmap(Drawable d, int sizePx) {
        if (d == null) return null;
        try {
            Bitmap bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(bmp);
            d.setBounds(0, 0, sizePx, sizePx);
            d.draw(c);
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    // -------------------------------------------------------------- 会话启动

    private void startSession(String target, float anchorX, float anchorY, MenuData data) {
        if (sessionActive) return;
        sessionSeq++;
        final int seq = sessionSeq;
        token = java.util.UUID.randomUUID().toString();
        pkg = target;
        activityReady = false;
        sessionActive = true;
        synchronized (pending) {
            pending.clear();
            // 如果用户已经抬手（Activity 冷启动比抬手慢），补一条 UP 让 Activity 正常收尾
            if (lastTouchAt > 0 && lastAction == MotionEvent.ACTION_UP) {
                pending.add(new TouchEv(MotionEvent.ACTION_UP, lastX, lastY));
            }
        }
        try {
            Intent it = new Intent();
            it.setComponent(new ComponentName(QuickMenuContract.PKG_SELF, QuickMenuContract.CLS_QUICK_MENU));
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION
                    | Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS | Intent.FLAG_ACTIVITY_NO_USER_ACTION);
            it.putExtra(QuickMenuContract.EXTRA_TOKEN, token);
            it.putExtra(QuickMenuContract.EXTRA_PKG, pkg);
            it.putExtra(QuickMenuContract.EXTRA_X, anchorX);
            it.putExtra(QuickMenuContract.EXTRA_Y, anchorY);
            it.putExtra(QuickMenuContract.EXTRA_ACTIONS, data.actions);
            it.putStringArrayListExtra(QuickMenuContract.EXTRA_LABELS, data.labels);
            it.putStringArrayListExtra(QuickMenuContract.EXTRA_SHORTCUT_IDS, data.shortcutIds);
            it.putParcelableArrayListExtra(QuickMenuContract.EXTRA_ICONS,
                    new ArrayList<Bitmap>(data.icons));
            ctx.startActivity(it);
            Log.i(TAG, "session#" + seq + " started pkg=" + target + " shortcuts=" + data.labels.size()
                    + " actions=" + data.actions.length
                    + " anchor=" + (int) anchorX + "," + (int) anchorY);
        } catch (Throwable t) {
            Log.w(TAG, "startActivity failed: " + t);
            sessionActive = false;
            token = null;
            return;
        }

        final String tok = token;
        main.postDelayed(() -> {
            if (sessionActive && tok.equals(token) && !activityReady) {
                Log.w(TAG, "session timeout before ready, reset");
                cleanup();
            }
        }, SESSION_TIMEOUT_MS);
    }

    private void cleanup() {
        sessionActive = false;
        activityReady = false;
        token = null;
        synchronized (pending) { pending.clear(); }
    }

    // -------------------------------------------------------------- 控制广播（来自 Activity）

    private final BroadcastReceiver controlReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            try {
                String tok = intent.getStringExtra(QuickMenuContract.EXTRA_TOKEN);
                String op = intent.getStringExtra(QuickMenuContract.EXTRA_OP);
                if (tok == null || op == null) return;
                if (!sessionActive || token == null || !token.equals(tok)) {
                    Log.i(TAG, "ignore control op=" + op + " (stale token)");
                    return;
                }
                Log.i(TAG, "control op=" + op);
                switch (op) {
                    case QuickMenuContract.OP_READY: {
                        activityReady = true;
                        List<TouchEv> copy;
                        synchronized (pending) {
                            copy = new ArrayList<>(pending);
                            pending.clear();
                        }
                        for (TouchEv ev : copy) broadcastTouch(ev.action, ev.x, ev.y);
                        break;
                    }
                    case QuickMenuContract.OP_DISMISS: {
                        cleanup();
                        break;
                    }
                    case QuickMenuContract.OP_SHORTCUT: {
                        String sid = intent.getStringExtra(QuickMenuContract.EXTRA_SHORTCUT_ID);
                        launchShortcut(pkg, sid);
                        cleanup();
                        break;
                    }
                    case QuickMenuContract.OP_ACTION: {
                        int kind = intent.getIntExtra(QuickMenuContract.EXTRA_KIND, -1);
                        launchSystemAction(pkg, kind);
                        cleanup();
                        break;
                    }
                    case QuickMenuContract.OP_KEEP: {
                        // 新版流程不需要：Activity 启动时已是可聚焦/可触摸态
                        break;
                    }
                    default:
                        Log.i(TAG, "unknown op=" + op);
                }
            } catch (Throwable t) {
                Log.w(TAG, "control receive failed: " + t);
            }
        }
    };

    // -------------------------------------------------------------- 注入 BACK / 执行动作

    /** 异步注入一次 BACK（此时焦点一定在桌面，原生菜单刚弹出）。 */
    private void injectBackAsync() {
        try {
            Object im = ctx.getSystemService("input");
            if (im != null) {
                Method m = im.getClass().getMethod("injectInputEvent", android.view.InputEvent.class, int.class);
                m.setAccessible(true);
                long now = SystemClock.uptimeMillis();
                KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_BACK, 0);
                KeyEvent up = new KeyEvent(now, now + 10, KeyEvent.ACTION_UP, KeyEvent.KEYCODE_BACK, 0);
                m.invoke(im, down, 0);
                m.invoke(im, up, 0);
                Log.i(TAG, "injectBack via InputManager async sent");
                return;
            }
            Log.w(TAG, "getSystemService(input) returned null, fallback Instrumentation");
        } catch (Throwable t) {
            Log.w(TAG, "InputManager inject failed: " + t);
        }
        try {
            Thread t = new Thread(() -> {
                try {
                    new Instrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK);
                    Log.i(TAG, "injectBack via Instrumentation sent");
                } catch (Throwable e) {
                    Log.w(TAG, "Instrumentation inject failed: " + e);
                }
            }, "HH-inject-back");
            t.setDaemon(true);
            t.start();
        } catch (Throwable t) {
            Log.w(TAG, "injectBack fallback failed: " + t);
        }
    }

    private void launchShortcut(String target, String shortcutId) {
        try {
            LauncherApps la = (LauncherApps) ctx.getSystemService(Context.LAUNCHER_APPS_SERVICE);
            if (la != null && shortcutId != null && !shortcutId.isEmpty()) {
                la.startShortcut(target, shortcutId, null, null, Process.myUserHandle());
                Log.i(TAG, "startShortcut ok pkg=" + target + " id=" + shortcutId);
                return;
            }
        } catch (Throwable t) {
            Log.w(TAG, "startShortcut failed: " + t);
        }
        try {
            Intent it = ctx.getPackageManager().getLaunchIntentForPackage(target);
            if (it != null) {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                ctx.startActivity(it);
                Log.i(TAG, "fallback launchIntent ok pkg=" + target);
            }
        } catch (Throwable t) {
            Log.w(TAG, "fallback launch failed: " + t);
        }
    }

    private void launchSystemAction(String target, int kind) {
        try {
            Intent it;
            if (kind == QuickMenuContract.KIND_UNINSTALL) {
                it = new Intent(Intent.ACTION_UNINSTALL_PACKAGE, Uri.parse("package:" + target));
            } else {
                it = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.parse("package:" + target));
            }
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(it);
            Log.i(TAG, "system action kind=" + kind + " pkg=" + target);
        } catch (Throwable t) {
            Log.w(TAG, "system action failed: " + t);
        }
    }
}
