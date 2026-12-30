package io.github.zpan2327.hyperhand.theme

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import io.github.zpan2327.hyperhand.Haptics

/**
 * 页面滚动到顶 / 底时的边界震动（触顶 / 触底）。
 *
 * 行为对齐系统「设置」列表边界回弹：当手指在列表已经到顶后继续下拉
 * （`available.y > 0`），或到底后继续上推（`available.y < 0`），触发一次
 * [Haptics.rebound]；同一次手势内同一端只触发一次，换方向或重新按下后重新武装。
 */
private class ScrollEdgeHapticConnection(
    private val haptics: Haptics,
) : NestedScrollConnection {
    private var topFired = false
    private var bottomFired = false

    fun rearm() {
        topFired = false
        bottomFired = false
    }

    override fun onPostScroll(
        consumed: Offset,
        available: Offset,
        source: NestedScrollSource,
    ): Offset {
        if (source == NestedScrollSource.UserInput) {
            // 内容真正被滚动（离开边界）后重新武装对应的一端。
            if (consumed.y > 0.5f) bottomFired = false
            if (consumed.y < -0.5f) topFired = false
            if (available.y > 0.5f && !topFired) {
                topFired = true
                haptics.rebound()
            }
            if (available.y < -0.5f && !bottomFired) {
                bottomFired = true
                haptics.rebound()
            }
        }
        return Offset.Zero
    }
}

/**
 * 给滚动容器（LazyColumn / verticalScroll）加「触顶 / 触底」边界震动。
 *
 * 用法：`val edgeHaptic = rememberScrollEdgeHaptic()`，然后
 * `Modifier.verticalScroll(...).then(edgeHaptic)`。
 */
@Composable
fun rememberScrollEdgeHaptic(): Modifier {
    val context = LocalContext.current
    val haptics = remember(context) { Haptics.get(context) }
    val connection = remember(haptics) { ScrollEdgeHapticConnection(haptics) }
    return remember(connection) {
        Modifier
            .pointerInput(connection) {
                awaitEachGesture {
                    awaitFirstDown(
                        requireUnconsumed = false,
                        pass = PointerEventPass.Initial,
                    )
                    connection.rearm()
                }
            }
            .nestedScroll(connection)
    }
}
