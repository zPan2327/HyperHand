package io.github.zpan2327.hyperhand

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import top.yukonga.miuix.kmp.basic.Checkbox
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.state.ToggleableState
import top.yukonga.miuix.kmp.basic.Text
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.window.WindowDialog
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.glass.GlassDialog
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.TextButton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * 「重启作用域」的共享实现 —— 设置页与概览页共用一套，避免两处各写一遍导致文案或兜底不一致。
 *
 * 流程与旧 `MainActivity.doRestart()` 完全一致：
 * 1. 先 `hasRoot()`（后台，首次会等授权框，最多 10s）；
 * 2. **没有 root 直接中止**：既不 killall，也不发 reload —— 这条是两个不同失败分支的关键区别；
 * 3. 有 root 才执行 `killall systemui; killall home; sleep 1; input keyevent 3`；
 * 4. 命令本身失败（权限已给、环境问题）才发 `reload` 让系统界面自行重启兜底。
 */
suspend fun performScopeRestart(
    context: Context,
    scopes: Set<String>,
    onStatus: (String) -> Unit,
) {
    if (scopes.isEmpty()) {
        onStatus(context.getString(R.string.main_008))
        toast(context, context.getString(R.string.main_008))
        return
    }
    onStatus(context.getString(R.string.main_061))

    val hasRoot = withContext(Dispatchers.IO) { RootShell.hasRoot() }
    if (!hasRoot) {
        // 【未授权 root 不允许重启】直接中止，不 killall、不发 reload。
        onStatus(
            context.getString(R.string.main_062) + context.getString(R.string.main_063),
        )
        toast(context, context.getString(R.string.main_064))
        return
    }

    // 与旧 MainActivity.restartScopeNow() 一致：
    //   system  -> killall system_server（连带 zygote/应用一起重启，不必再单独 kill）
    //   sysui   -> killall com.android.systemui + 回桌面
    //   home    -> killall com.miui.home + 回桌面
    //   sysui+home 两条同时勾 -> 合成一条命令
    val system = scopes.contains("system")
    val sysui = scopes.contains("com.android.systemui")
    val home = scopes.contains("com.miui.home")
    val cmd = when {
        system -> "killall system_server"
        sysui && home ->
            "killall com.android.systemui; killall com.miui.home; sleep 1; input keyevent 3"
        sysui -> "killall com.android.systemui; sleep 1; input keyevent 3"
        home -> "killall com.miui.home; sleep 1; input keyevent 3"
        else -> return
    }
    if (system) {
        // system_server 一死，本进程通常会被回收，下面的成功回调多数执行不到。
        onStatus(context.getString(R.string.main_047))
        toast(context, context.getString(R.string.main_049))
    } else {
        onStatus(context.getString(R.string.main_048))
    }

    val err = withContext(Dispatchers.IO) { RootShell.su(cmd, if (system) 15_000L else 25_000L) }

    if (err == null) {
        onStatus(context.getString(R.string.main_065) + context.getString(R.string.main_066))
        toast(context, context.getString(R.string.main_067))
    } else {
        // 已确认有 root、命令本身失败才发 reload 让系统界面自行重启兜底。
        if (!system) {
            runCatching {
                context.sendBroadcast(
                    Intent(HyperHand.ACTION_SET).apply {
                        setPackage("com.android.systemui")
                        putExtra(Cfg.K_ACTION, "reload")
                    },
                )
            }
        }
        onStatus(context.getString(R.string.main_068) + err + context.getString(R.string.main_069))
        toast(context, context.getString(R.string.main_070))
    }
}

/**
 * 重启作用域对话框 —— **SonyPods `RestartScopeDialog.kt` 的 1:1 移植**
 * （Mercury000/SonyPods，`app/src/main/java/dev/sonypods/ui/dialogs/RestartScopeDialog.kt`）。
 *
 * 逐处对齐：
 * - `WindowDialog`（独立窗口）+ 标题/摘要 —— 内容布局仍是 SonyPods 的 1:1；
 *   之前用 `OverlayDialog`，它的对话框宿主由 miuix `Scaffold` 提供（`LocalDialogStates`），
 *   而本对话框挂在 Activity 层、所有 Scaffold 之外，注册进空宿主 → **根本不渲染**；
 *   即便移进页面 Scaffold，同窗绘制又会被 Activity 层的液态底栏盖住（audit §13）。
 *   `WindowDialog` 是独立窗口，两个问题都不存在（与设置页数字选择器同一方案）。
 * - 每个作用域一行：整行 `RoundedCornerShape(12.dp)` 裁剪 + `Role.Checkbox` 语义，
 *   标题用 `textStyles.headline1`，**勾选框在右侧**（`ToggleableState(checked)`）；
 * - 底部两个 `TextButton`，确认键用 `textButtonColorsPrimary()`。
 *
 * 作用域与 `META-INF/xposed/scope.list` 一一对应：系统框架 / 系统界面 / 小米桌面。
 */
@Composable
fun RestartConfirmDialog(
    show: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
    backdrop: Backdrop? = null,
) {
    val defaultScopes = setOf("system", "com.android.systemui", "com.miui.home")
    // 默认三项全选（SonyPods 的做法：进入时默认全选）。
    var selected by remember { mutableStateOf(defaultScopes) }
    // 每次重新打开都回到全选；关闭后保留状态直到退出动画结束，避免收起时勾选跳变。
    androidx.compose.runtime.LaunchedEffect(show) {
        if (show) selected = defaultScopes
    }
    val glass = backdrop != null
    val title = stringResource(R.string.main_041)
    val summary = stringResource(R.string.main_042)

    val body: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            ScopeRow(
                label = stringResource(R.string.main_005),
                checked = "system" in selected,
                onClick = { selected = if ("system" in selected) selected - "system" else selected + "system" },
            )
            ScopeRow(
                label = stringResource(R.string.main_006),
                checked = "com.android.systemui" in selected,
                onClick = { selected = if ("com.android.systemui" in selected) selected - "com.android.systemui" else selected + "com.android.systemui" },
            )
            ScopeRow(
                label = stringResource(R.string.main_007),
                checked = "com.miui.home" in selected,
                onClick = { selected = if ("com.miui.home" in selected) selected - "com.miui.home" else selected + "com.miui.home" },
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (glass) {
                GlassDialogButton(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                ) { Text(stringResource(android.R.string.cancel)) }
                GlassDialogButton(
                    onClick = { onConfirm(selected) },
                    modifier = Modifier.weight(1f),
                    role = GlassDialogButtonRole.Primary,
                ) { Text(stringResource(R.string.main_043)) }
            } else {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                )
                TextButton(
                    text = stringResource(R.string.main_043),
                    onClick = { onConfirm(selected) },
                    modifier = Modifier.weight(1f),
                    colors = ButtonDefaults.textButtonColorsPrimary(),
                )
            }
        }
    }

    if (backdrop != null) {
        GlassDialog(
            show = show,
            onDismissRequest = onDismiss,
            backdrop = backdrop,
            title = title,
            summary = summary,
        ) { body() }
    } else {
        WindowDialog(
            show = show,
            title = title,
            summary = summary,
            onDismissRequest = onDismiss,
            onDismissFinished = {},
        ) { body() }
    }
}

/** SonyPods 的 `RestartScopeRow`：整行可点（Role.Checkbox），标题在左、勾选框在右。 */
@Composable
private fun ScopeRow(
    label: String,
    checked: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(role = Role.Checkbox, onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                color = MiuixTheme.colorScheme.onSurface,
                style = MiuixTheme.textStyles.headline1,
            )
        }
        Spacer(Modifier.width(12.dp))
        Checkbox(
            state = ToggleableState(checked),
            onClick = onClick,
        )
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
