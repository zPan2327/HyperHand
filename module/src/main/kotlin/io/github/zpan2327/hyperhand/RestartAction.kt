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
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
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
    onStatus: (String) -> Unit,
) {
    onStatus(context.getString(R.string.main_061))

    val hasRoot = withContext(Dispatchers.IO) { RootShell.hasRoot() }
    if (!hasRoot) {
        onStatus(
            context.getString(R.string.main_062) + context.getString(R.string.main_063),
        )
        toast(context, context.getString(R.string.main_064))
        return
    }

    val err = withContext(Dispatchers.IO) {
        RootShell.su(
            "killall com.android.systemui; killall com.miui.home; sleep 1; input keyevent 3",
            25_000L,
        )
    }

    if (err == null) {
        onStatus(context.getString(R.string.main_065) + context.getString(R.string.main_066))
        toast(context, context.getString(R.string.main_067))
    } else {
        runCatching {
            context.sendBroadcast(
                Intent(HyperHand.ACTION_SET).apply {
                    setPackage("com.android.systemui")
                    putExtra(Cfg.K_ACTION, "reload")
                },
            )
        }
        onStatus(
            context.getString(R.string.main_068) + err + context.getString(R.string.main_069),
        )
        toast(context, context.getString(R.string.main_070))
    }
}

/** 破坏性操作确认框（对应旧 `Ui.confirmDialog` 的 MiuixDialog：32dp 圆角、24dp 内边距、最大宽 420dp）。 */
@Composable
fun RestartConfirmDialog(
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val colors = hyperColors
    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 420.dp)
                .background(colors.card, SquircleShape(32.dp))
                .padding(24.dp),
        ) {
            HyperTextLabel(
                text = stringResource(R.string.main_041),
                color = colors.title,
                size = HyperText.hero,
                weight = HyperWeight.medium,
                lineHeight = 26.sp,
            )
            HyperTextLabel(
                text = stringResource(R.string.main_042),
                color = colors.summary,
                size = HyperText.sum,
                lineHeight = 19.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                HyperSecondaryButton(
                    text = stringResource(android.R.string.cancel),
                    modifier = Modifier.weight(1f),
                    onClick = onDismiss,
                )
                HyperPrimaryButton(
                    text = stringResource(R.string.main_043),
                    modifier = Modifier.weight(1f),
                    onClick = onConfirm,
                )
            }
        }
    }
}

private fun toast(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}
