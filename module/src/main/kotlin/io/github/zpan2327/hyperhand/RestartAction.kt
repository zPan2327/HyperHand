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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.TextButton
import top.yukonga.miuix.kmp.window.WindowDialog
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
 * 重启作用域对话框 —— **三个作用域**，与 `META-INF/xposed/scope.list` 一一对应：
 * 系统框架（system_server）/ 系统界面 / 小米桌面。
 *
 * 之前这里只写了一个笼统的「重启」按钮，没有作用域选择，看起来就只剩两个作用域。
 * 现在按旧 `MainActivity.restartScopes()` 的语义恢复：勾选后按下面的优先级执行
 * （system 优先，其次 sysui+home，再次单选）。
 */
@Composable
fun RestartConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: (Set<String>) -> Unit,
) {
    var system by remember { mutableStateOf(true) }
    var sysui by remember { mutableStateOf(true) }
    var home by remember { mutableStateOf(true) }

    WindowDialog(
        show = true,
        title = stringResource(R.string.main_041),
        summary = stringResource(R.string.main_042),
        onDismissRequest = onDismiss,
        onDismissFinished = {},
    ) {
        Column(Modifier.fillMaxWidth()) {
            ScopeRow(
                label = stringResource(R.string.main_005),
                checked = system,
                onCheckedChange = { system = it },
            )
            ScopeRow(
                label = stringResource(R.string.main_006),
                checked = sysui,
                onCheckedChange = { sysui = it },
            )
            ScopeRow(
                label = stringResource(R.string.main_007),
                checked = home,
                onCheckedChange = { home = it },
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                TextButton(
                    text = stringResource(android.R.string.cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                TextButton(
                    text = stringResource(R.string.main_043),
                    modifier = Modifier.weight(1f),
                    onClick = {
                        val picked = buildSet {
                            if (system) add("system")
                            if (sysui) add("com.android.systemui")
                            if (home) add("com.miui.home")
                        }
                        onConfirm(picked)
                    },
                )
            }
        }
    }
}

/** 作用域勾选行：miuix `Checkbox` + 标题。 */
@Composable
private fun ScopeRow(
    label: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = { onCheckedChange(!checked) })
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(
            state = if (checked) ToggleableState.On else ToggleableState.Off,
            onClick = { onCheckedChange(!checked) },
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = label,
            fontSize = 16.sp,
            color = MiuixTheme.colorScheme.onSurface,
        )
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
