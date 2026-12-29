package io.github.zpan2327.hyperhand

import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import org.lsposed.hiddenapibypass.HiddenApiBypass

/**
 * 运行时切换 Manifest 的 `enableOnBackInvokedCallback` 开关（预测性返回手势）。
 *
 * 平台只通过隐藏方法 `ApplicationInfo.setEnableOnBackInvokedCallback(boolean)` 暴露该开关，
 * 因此沿用 Miuix 示例 / SonyPods 同一套 [HiddenApiBypass] 豁免。新创建的 Activity 才会
 * 读取到新值——调用方在设置页切换后需要 `recreate()` 当前 Activity。
 */
object PredictiveBack {
    private const val EXEMPTION =
        "Landroid/content/pm/ApplicationInfo;->setEnableOnBackInvokedCallback"

    fun sync(context: Context) {
        apply(context.applicationInfo, context)
    }

    fun apply(info: ApplicationInfo, context: Context) {
        apply(info, io.github.zpan2327.hyperhand.theme.ThemePrefs.predictiveBack(context))
    }

    @SuppressLint("PrivateApi")
    fun apply(applicationInfo: ApplicationInfo, enabled: Boolean) {
        try {
            HiddenApiBypass.addHiddenApiExemptions(EXEMPTION)
            val method = ApplicationInfo::class.java.getDeclaredMethod(
                "setEnableOnBackInvokedCallback",
                Boolean::class.javaPrimitiveType,
            )
            method.isAccessible = true
            method.invoke(applicationInfo, enabled)
            android.util.Log.d("HHBack", "setEnableOnBackInvokedCallback($enabled) ok")
        } catch (t: Throwable) {
            // 隐藏方法不可用时保留平台默认行为，不影响其他功能。
            android.util.Log.w("HHBack", "setEnableOnBackInvokedCallback($enabled) failed", t)
        }
    }
}
