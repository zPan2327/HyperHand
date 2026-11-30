package io.github.zpan2327.hyperhand

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import io.github.zpan2327.hyperhand.glass.HyperGlassNavBar
import io.github.zpan2327.hyperhand.glass.rememberHyperNavItems
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/**
 * 液态玻璃底栏的**全 Compose 验证页** —— 迁移期专用，不是产品界面。
 *
 * 这一页要回答的问题只有一个：把 `ViewBackdrop`（把普通 View 渲染进位图再采样）换成
 * miuix 的 `LayerBackdrop`（直接录 Compose 图层）之后，玻璃是否**仍然是真实采样**，
 * 以及 `ViewBackdrop` 注释里记录的三个真机坑是否复现：
 *
 * 1. **拖动放大时选中项上下冒黑弧线** —— 原因是位图越界区被采成透明、lens/色散按
 *    `half4(0)` 累加。Compose 图层录制不存在位图边界，理论上自然消失，需实测确认。
 * 2. **玻璃里出现头顶那行文字的折射（整张位图偏一个 padding）** —— 坐标语义问题。
 *    `LayerBackdrop` 由 miuix 自己算坐标，需确认与 `recordBackdrop` 前的 translate 一致。
 * 3. **滚动时玻璃僵在上一帧** —— 原来靠 `onContentScrolled()` 手动踢。全 Compose 后
 *    内容与底栏同一棵树，应当自动跟手，这一页就是用来验证「能否删掉那个信号」。
 *
 * 启动：
 * ```
 * adb shell am start -n io.github.zpan2327.hyperhand/.GlassPreviewActivity
 * ```
 * 验证通过后，把结论写回 docs/UI_AUDIT.md §4.2，并在阶段 4 删除本文件与 `ViewBackdrop.kt`。
 */
class GlassPreviewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        actionBar?.hide()
        setContent {
            HyperTheme { GlassPreview() }
        }
    }
}

@Composable
private fun GlassPreview() {
    val colors = hyperColors
    val scroll = rememberScrollState()
    // 录 Compose 图层：内容挂 layerBackdrop 之后，底栏的 lens / 色散采到的就是真实像素。
    val backdrop = rememberLayerBackdrop()
    var selected by remember { mutableIntStateOf(0) }
    val topInset = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()

    Box(Modifier.fillMaxSize().background(colors.bg)) {
        HyperPage(
            scrollState = scroll,
            // 关键：这一层被录进 backdrop.graphicsLayer，玻璃从这里取样。
            modifier = Modifier.layerBackdrop(backdrop),
            contentPadding = PaddingValues(top = topInset, bottom = 132.dp),
        ) {
            HyperSectionTitle("液态玻璃 · 真实采样验证")

            HyperCard {
                HyperBlock(
                    "判据一：把底栏胶囊拖到左边，折射带里应能看到「液态玻璃」这几个字被" +
                        "拉伸放大，而不是一团均匀的模糊。",
                )
                HyperBlock(
                    "判据二：按住某个 tab 不放，选中项上下不应出现黑色弧线（ViewBackdrop " +
                        "靠 fallbackColor 铺底才解决的坑）。",
                )
                HyperBlock(
                    "判据三：上下滚动本页，玻璃里的内容应逐帧跟着动，不能停在某一张静止的画面上。",
                )
            }

            HyperCardGap()

            // 彩色带：折射与色散在这种高饱和内容上最容易看出区别。
            HyperSectionTitle("色带（看折射与色散）")
            HyperCard {
                Row(Modifier.fillMaxWidth().padding(16.dp)) {
                    val swatches = listOf(
                        0xFFFF5A52, 0xFFFFB020, 0xFF36D167,
                        0xFF3482FF, 0xFF8B5CF6, 0xFFEC4899,
                    )
                    swatches.forEach { argb ->
                        Box(
                            Modifier
                                .padding(end = 8.dp)
                                .width(44.dp)
                                .height(72.dp)
                                .background(Color(argb.toInt()), HyperShapes.button),
                        )
                    }
                }
            }

            HyperCardGap()

            // 长列表：验证滚动跟手 + 长列表性能。
            HyperSectionTitle("长列表（滚动跟手）")
            HyperCard {
                repeat(14) { index ->
                    HyperValueRow(
                        title = "第 ${index + 1} 行",
                        summary = "滚动时观察底栏玻璃是否逐帧更新",
                        value = "${index + 1}",
                        unit = "项",
                        onClick = {},
                    )
                }
            }

            HyperCardGap()

            HyperCard {
                HyperBlock(
                    "如果三项判据全部通过，说明可以删除 ViewBackdrop.kt 与 HyperGlassBarView.kt，" +
                        "底栏改由 HyperGlassNavBar + rememberLayerBackdrop 直接驱动。",
                )
            }
        }

        // 判据四的关键：把一个**原生 View** 塞进 Compose 树（AndroidView），
        // 并且摆到玻璃胶囊正后方。如果玻璃里能映出这块粉色，说明 layerBackdrop 能采样
        // AndroidView 的内容 —— 那么「外壳先 Compose 化、三页暂用 AndroidView 包旧 View」
        // 这条渐进路径成立。如果映不出来（一片空白/底色），就必须三页同时迁移。
        AndroidView(
            factory = { ctx ->
                android.widget.TextView(ctx).apply {
                    text = "AndroidView 原生内容"
                    setTextColor(0xFF000000.toInt())
                    textSize = 20f
                    gravity = android.view.Gravity.CENTER
                    setBackgroundColor(0xFFEC4899.toInt())
                }
            },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
                .size(300.dp, 96.dp),
        )

        // 底栏：与桥的几何一致（左右 20dp 外边距、贴底），bottomPadding 交给组件按 inset 自算。
        HyperGlassNavBar(
            items = rememberHyperNavItems(),
            selectedIndex = selected,
            onItemClick = { selected = it },
            backdrop = backdrop,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        )
    }
}
