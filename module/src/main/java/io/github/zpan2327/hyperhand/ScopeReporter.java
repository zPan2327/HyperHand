package io.github.zpan2327.hyperhand;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import io.github.libxposed.api.XposedModule;

/**
 * Hook 进程内的作用域运行状态上报器（轻量、只读、不写 Settings.Global）。
 *
 * 概览「模块已激活」要求：HyperOS 3/4 + LSPosed API 102 环境 + 模块已启用 + 三个作用域
 * （system / com.android.systemui / com.miui.home）全部勾选并生效。
 * 桌面进程没有写 Settings.Global 的权限，因此改为用定向广播把各进程真实的
 * {@link XposedModule#getApiVersion()}、框架名、pid 上报给 App；App 端只统计本次开机后
 * 近期收到的报告，避免旧心跳残留误判「已激活」。
 *
 * 查询广播 ACTION_QUERY 要求发送方持有本模块 signature 权限 {@link HyperHand#PERMISSION_CONTROL}，
 * 第三方无法伪造查询触发；每 10s 也会周期上报一次兜底。
 */
final class ScopeReporter {
    static final String ACTION_REPORT = "io.github.zpan2327.hyperhand.action.SCOPE_REPORT";
    static final String ACTION_QUERY = "io.github.zpan2327.hyperhand.action.QUERY_SCOPES";

    private static boolean sStarted = false;
    private static String sScope = "";
    private static int sApi = -1;
    private static String sFw = "";

    private ScopeReporter() {}

    static synchronized void start(XposedModule module, String scope) {
        if (sStarted) return;
        sStarted = true;
        sScope = scope;
        try {
            sApi = module.getApiVersion();
            Object fw = module.getFrameworkName();
            sFw = fw == null ? "" : String.valueOf(fw);
        } catch (Throwable t) {
            sApi = -1;
            sFw = "";
        }
        android.util.Log.i(HyperHand.TAG, "scope reporter start: " + sScope + " api=" + sApi + " fw=" + sFw);

        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable periodic = new Runnable() {
            @Override
            public void run() {
                try {
                    sendReport();
                } catch (Throwable ignored) {
                }
                handler.postDelayed(this, 10000L);
            }
        };
        handler.postDelayed(periodic, 1200L);

        final Runnable regTask = new Runnable() {
            int tries = 0;

            @Override
            public void run() {
                try {
                    Context ctx = Hooks.currentApplication();
                    if (ctx == null && tries++ < 80) {
                        handler.postDelayed(this, 700L);
                        return;
                    }
                    if (ctx == null) return;
                    Context app = ctx.getApplicationContext();
                    if (app == null) app = ctx;

                    final BroadcastReceiver receiver = new BroadcastReceiver() {
                        @Override
                        public void onReceive(Context context, Intent intent) {
                            try {
                                sendReport();
                            } catch (Throwable ignored) {
                            }
                        }
                    };
                    IntentFilter filter = new IntentFilter(ACTION_QUERY);
                    if (Build.VERSION.SDK_INT >= 33) {
                        app.registerReceiver(receiver, filter, HyperHand.PERMISSION_CONTROL, handler,
                                Context.RECEIVER_EXPORTED);
                    } else {
                        app.registerReceiver(receiver, filter, HyperHand.PERMISSION_CONTROL, handler);
                    }
                    sendReport();
                } catch (Throwable t) {
                    android.util.Log.w(HyperHand.TAG, "scope reporter register failed: " + t);
                }
            }
        };
        handler.postDelayed(regTask, 1000L);
    }

    private static void sendReport() {
        Context ctx = Hooks.currentApplication();
        if (ctx == null) return;
        Context app = ctx.getApplicationContext();
        if (app == null) app = ctx;
        long now = System.currentTimeMillis();
        Intent intent = new Intent(ACTION_REPORT).setPackage("io.github.zpan2327.hyperhand");
        intent.putExtra("scope", sScope);
        intent.putExtra("api", sApi);
        intent.putExtra("fw", sFw);
        intent.putExtra("pid", android.os.Process.myPid());
        intent.putExtra("boot", now - android.os.SystemClock.elapsedRealtime());
        intent.putExtra("ts", now);
        app.sendBroadcast(intent);
    }
}
