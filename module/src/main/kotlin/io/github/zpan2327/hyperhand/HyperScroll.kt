package io.github.zpan2327.hyperhand

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import top.yukonga.miuix.kmp.basic.ScrollBehavior
import top.yukonga.miuix.kmp.utils.overScrollVertical

/**
 * 与 KernelSU 同款的顶栏 / 内容联动弹性过滚：
 * 配合 `LazyColumn(overscrollEffect = null)` 使用，滚动到边界后的剩余位移由
 * `overScrollVertical` 做弹簧位移，并把偏移写进 `TopAppBarState.overscrollOffset`，
 * 让玻璃顶栏的渐进模糊跟内容一起做弹性运动；同时 `scrollEndHaptic()` 才能收到
 * 未被 overscrollEffect 吃掉的边界余速，在甩到顶 / 底时触发触感。
 */
@Composable
fun Modifier.overScrollTopAppBar(scrollBehavior: ScrollBehavior): Modifier {
    val state = scrollBehavior.state
    val onOffsetChanged: (Float) -> Unit = remember(state) { { state.overscrollOffset = it } }
    return overScrollVertical(onOffsetChanged = onOffsetChanged)
}
