package io.github.zpan2327.hyperhand.credits

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import io.github.zpan2327.hyperhand.glass.R
import io.github.zpan2327.hyperhand.smartkey.ui.CardGap
import io.github.zpan2327.hyperhand.smartkey.ui.SmartKeyScaffold
import io.github.zpan2327.hyperhand.smartkey.ui.SmartKeyScaffoldContent
import io.github.zpan2327.hyperhand.smartkey.ui.rememberSkHaptics
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

/**
 * 「引用与致谢」二级页面（关于页 → 引用）。
 *
 * 原来是一段塞在对话框里的长文；现在作为主导航栈中的一个页面，与主题页、按键映射各页
 * 共用同一套 Miuix 转场动画。顶部一张说明卡，中间一张列表卡逐项列出源码里实际引用到的
 * 项目（见 [Projects]），每一行点击打开对应仓库。
 */
@Composable
fun CreditsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberSkHaptics()
    SmartKeyScaffold(
        title = stringResource(R.string.cr_title),
        largeTitle = stringResource(R.string.cr_title),
        // 说明文字放回卡片里，不在大标题下直接铺一段文字。
        subtitle = "",
        onBack = onBack,
    ) { padding, behavior ->
        SmartKeyScaffoldContent(padding, behavior) {
            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = stringResource(R.string.cr_intro),
                    style = MiuixTheme.textStyles.body2,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                )
            }

            CardGap()

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Projects.forEach { p ->
                    ArrowPreference(
                        title = stringResource(p.titleRes),
                        summary = stringResource(p.summaryRes),
                        onClick = {
                            haptics.tick()
                            openRepository(context, p.url)
                        },
                    )
                }
            }
        }
    }
}

/** 在浏览器里打开仓库；没有任何应用能处理时给一条提示，不让页面崩掉。 */
private fun openRepository(context: android.content.Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
    } catch (t: Throwable) {
        Toast.makeText(context, R.string.cr_no_browser, Toast.LENGTH_SHORT).show()
    }
}

private class Project(
    val url: String,
    val titleRes: Int,
    val summaryRes: Int,
)

/**
 * 源码里实际引用到的开源项目。
 *
 * 清单来源：原关于页长文（5 项）+ 代码与 README 里出现过的仓库地址。
 * 其中 LiquidDemo 是底栏渲染实现（`io.github.zpan2327.liquidglass`）的来源，
 * 原长文里漏掉了，这里补上；顺序按在界面里出现的先后。
 */
private val Projects = listOf(
    Project(
        "https://github.com/compose-miuix-ui/miuix",
        R.string.cr_miuix_title, R.string.cr_miuix_summary,
    ),
    Project(
        "https://github.com/Kyant0/AndroidLiquidGlass",
        R.string.cr_liquidglass_title, R.string.cr_liquidglass_summary,
    ),
    Project(
        "https://github.com/zPan2327/LiquidDemo",
        R.string.cr_liquiddemo_title, R.string.cr_liquiddemo_summary,
    ),
    Project(
        "https://github.com/Mercury000/SonyPods",
        R.string.cr_sonypods_title, R.string.cr_sonypods_summary,
    ),
    Project(
        "https://github.com/tiann/KernelSU",
        R.string.cr_kernelsu_title, R.string.cr_kernelsu_summary,
    ),
    Project(
        "https://github.com/libxposed/api",
        R.string.cr_libxposed_title, R.string.cr_libxposed_summary,
    ),
)
