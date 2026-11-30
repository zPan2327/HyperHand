package io.github.zpan2327.hyperhand

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Compose 组件的样式对照页 —— 迁移期专用，**不是产品界面**，不影响现有任何入口。
 *
 * 用途：把 `Ui.java` 里那批手绘控件的 Compose 版本集中渲染一屏，装到同一台机器上
 * 与现有设置页（`MainActivity` → 设置）并排截图比对，确认颜色 / 字号 / 间距 / 圆角一致
 * 之后再开始逐页替换。
 *
 * 启动方式：
 * ```
 * adb shell am start -n io.github.zpan2327.hyperhand/.HyperPreviewActivity
 * ```
 * 迁移完成后连同本文件一起删除。
 */
class HyperPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        setContent {
            HyperTheme { PreviewContent() }
        }
    }
}

@Composable
private fun PreviewContent() {
    val colors = hyperColors
    val scroll = rememberScrollState()
    var switch1 by remember { mutableStateOf(true) }
    var switch2 by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(colors.bg)
            .systemBarsPadding(),
    ) {
        HyperPage(scroll) {
            // ---------------------------------------------------------- 分组标题 + 行
            HyperSectionTitle("分组标题 SmallTitle")

            HyperCard {
                HyperSwitchRow(
                    title = "单手模式增强",
                    summary = "底部下滑触发，参数见下方",
                    checked = switch1,
                    onCheckedChange = { switch1 = it },
                )
                HyperSwitchRow(
                    title = "快捷菜单滑选",
                    summary = "长按图标后不松手直接滑到目标项",
                    checked = switch2,
                    onCheckedChange = { switch2 = it },
                )
                HyperValueRow(
                    title = "触发区高度",
                    summary = "底部可识别的区域高度",
                    value = "56",
                    unit = "dp",
                    onClick = {},
                )
                HyperChoiceRow(
                    title = "触发模式",
                    summary = "自然 / 灵敏 / 防误触",
                    selectedText = "标准",
                    onClick = {},
                )
                HyperNavRow(
                    title = "智能按键映射",
                    summary = "把音量键映射成媒体与音量动作",
                    iconKind = Icons.BOLT,
                    onClick = {},
                )
                HyperNavRow(
                    title = "纯文字行（无图标）",
                    summary = "对应 actionRow",
                    endText = "3.4.8",
                    onClick = {},
                )
            }

            HyperCardGap()

            // ---------------------------------------------------------- 信息卡
            HyperSectionTitle("信息卡 InfoCard")

            HyperCard {
                HyperCardSection("卡内分段标题")
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 16.dp),
                ) {
                    HyperInfoText(
                        label = "机型",
                        value = "Xiaomi 14",
                        modifier = Modifier.weight(1f),
                        gapAfter = false,
                    )
                    HyperInfoText(
                        label = "系统",
                        value = "HyperOS 3 · Android 16",
                        modifier = Modifier.weight(1f),
                        gapAfter = false,
                    )
                }
                HyperInfoText(
                    label = "模块版本",
                    value = "3.4.8(30408)",
                    modifier = Modifier.padding(horizontal = 16.dp),
                    gapAfter = false,
                )
                HyperBlock("说明块：14sp、行距 4dp、左右 16dp、上 10dp 下 14dp，用于长段落说明文字。")
            }

            HyperCardGap()

            // ---------------------------------------------------------- 强调块 + 按钮
            HyperSectionTitle("强调块与按钮")

            HyperCard {
                HyperHintBlock(
                    text = "强调块：浅色底、圆角 10dp、左右 16dp，用于校准提示这类信息。",
                    accent = colors.primary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    HyperPrimaryButton(
                        text = "主按钮",
                        modifier = Modifier.weight(1f),
                        onClick = {},
                    )
                    HyperSecondaryButton(
                        text = "次按钮",
                        modifier = Modifier.weight(1f),
                        onClick = {},
                    )
                }
            }

            HyperCardGap()

            // ---------------------------------------------------------- 禁用态
            HyperSectionTitle("禁用态（整行 50% 透明度）")

            HyperCard {
                HyperSwitchRow(
                    title = "被总开关关闭的行",
                    summary = "标题、摘要与开关一起降到 50%",
                    checked = false,
                    onCheckedChange = {},
                    enabled = false,
                )
                HyperValueRow(
                    title = "被禁用的数值行",
                    summary = null,
                    value = "24",
                    unit = "dp",
                    enabled = false,
                    onClick = {},
                )
            }

            HyperBlock(
                "对照要点：颜色取 Theme.colors，字号取 T_*，间距取 PAGE/CARD_GAP/CARD_RADIUS/" +
                    "ROW_MIN_H/ROW_PAD_H，圆角为 squircle（非 RoundedCornerShape）。" +
                    "若逐项截图一致，即可开始逐页替换。",
            )
        }
    }
}
