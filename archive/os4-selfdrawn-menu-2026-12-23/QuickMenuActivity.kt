package io.github.zpan2327.hyperhand

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.Color as AColor
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.util.Log
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import top.yukonga.miuix.kmp.basic.Text
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * OS4 方案 A：自绘的 OS4 Glass 风格快捷菜单（长按图标 → 滑选/点选）。
 *
 * <p>视觉参考澎湃 OS4 原生长按菜单（hold.png）与 Miuix 0.9.5 GlassPopup 的公开规格
 * （24dp 圆角、44~48dp 行高、20dp 水平内边距、15dp 按压圆角、0.5dp 分隔线、
 * 边缘高光描边 + 投影 + 背景模糊）。</p>
 *
 * <p>交互数据来自 SystemUI 的 [Os4ShortcutMenuHost]：</p>
 * <ul>
 *   <li>原始长按手势还在桌面窗口里，Activity 收不到，由 host 通过广播转发坐标；</li>
 *   <li>抬手后 host 注入 BACK 关闭原生菜单并通知 [QuickMenuContract.ACTION_INTERACTIVE]，
 *       之后 Activity 自己处理点击/按住滑动；</li>
 *   <li>选中动作通过 [QuickMenuContract.ACTION_CONTROL] 回给 host 执行。</li>
 * </ul>
 */
class QuickMenuActivity : ComponentActivity() {

    private var token: String = ""
    private var pkg: String = ""
    private var actions: IntArray = IntArray(0)
    private val rows = ArrayList<ShortcutRow>()

    // 状态（Compose 读取）
    private var interactive by mutableStateOf(false)
    private var target by mutableIntStateOf(-1)

    // 几何（px）
    private var density = 3f
    private var panelX = 0f
    private var panelY = 0f
    private var panelW = 0f
    private var panelH = 0f
    private var padV = 0f
    private var actionRowH = 0f
    private var dividerBlockH = 0f
    private var rowH = 0f

    private var downX = 0f
    private var downY = 0f
    private var moved = false
    private var isFinishingByUs = false
    private var sentClose = false
    private var waitingInteractive = false

    private data class ShortcutRow(val label: String, val id: String, val icon: Bitmap?)

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent == null) return
            val tok = intent.getStringExtra(QuickMenuContract.EXTRA_TOKEN) ?: return
            if (tok != token) return
            when (intent.action) {
                QuickMenuContract.ACTION_TOUCH -> {
                    val act = intent.getIntExtra(QuickMenuContract.EXTRA_TOUCH_ACTION, -1)
                    val x = intent.getFloatExtra(QuickMenuContract.EXTRA_X, 0f)
                    val y = intent.getFloatExtra(QuickMenuContract.EXTRA_Y, 0f)
                    handleExternalTouch(act, x, y)
                }
                QuickMenuContract.ACTION_INTERACTIVE -> {
                    Log.i(TAG, "interactive granted")
                    interactive = true
                    try {
                        window.clearFlags(WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE)
                    } catch (t: Throwable) {
                        Log.w(TAG, "clear NOT_FOCUSABLE failed: $t")
                    }
                }
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dm = resources.displayMetrics
        density = dm.density
        token = intent?.getStringExtra(QuickMenuContract.EXTRA_TOKEN) ?: ""
        pkg = intent?.getStringExtra(QuickMenuContract.EXTRA_PKG) ?: ""
        actions = intent?.getIntArrayExtra(QuickMenuContract.EXTRA_ACTIONS) ?: IntArray(0)
        val labels = intent?.getStringArrayListExtra(QuickMenuContract.EXTRA_LABELS) ?: ArrayList()
        val ids = intent?.getStringArrayListExtra(QuickMenuContract.EXTRA_SHORTCUT_IDS) ?: ArrayList()
        val icons = intent?.getParcelableArrayListExtra(
            QuickMenuContract.EXTRA_ICONS, Bitmap::class.java
        ) ?: ArrayList()
        for (i in labels.indices) {
            rows.add(ShortcutRow(labels[i], ids.getOrElse(i) { "" }, icons.getOrNull(i)))
        }
        val anchorX = intent?.getFloatExtra(QuickMenuContract.EXTRA_X, dm.widthPixels / 2f) ?: (dm.widthPixels / 2f)
        val anchorY = intent?.getFloatExtra(QuickMenuContract.EXTRA_Y, dm.heightPixels / 2f) ?: (dm.heightPixels / 2f)
        downX = anchorX
        downY = anchorY

        setupWindow()
        computeGeometry(anchorX, anchorY, dm.widthPixels.toFloat(), dm.heightPixels.toFloat())

        try {
            registerReceiver(
                receiver,
                IntentFilter().apply {
                    addAction(QuickMenuContract.ACTION_TOUCH)
                    addAction(QuickMenuContract.ACTION_INTERACTIVE)
                },
                Context.RECEIVER_EXPORTED,
            )
        } catch (t: Throwable) {
            Log.w(TAG, "registerReceiver failed: $t")
        }

        if (token.isEmpty() || pkg.isEmpty()) {
            Log.w(TAG, "missing token/pkg, finish")
            finishNoAnim()
            return
        }

        setContent {
            HyperTheme {
                OverlayContent()
            }
        }
        // DecorView 装好后再设置窗口模糊（之前直接 setBackgroundBlurRadius 会 NPE）
        window.decorView.post {
            try {
                window.setBackgroundBlurRadius((64 * density).toInt())
            } catch (t: Throwable) {
                Log.w(TAG, "blur radius failed: $t")
            }
        }
        // 通知 host：可以开始倾倒长按期间缓存的触摸事件了
        window.decorView.post { sendControl(QuickMenuContract.OP_READY) }
        Log.i(TAG, "created pkg=$pkg actions=${actions.size} rows=${rows.size} panel=$panelX,$panelY ${panelW}x$panelH")
    }

    private fun setupWindow() {
        try {
            window.setBackgroundDrawable(ColorDrawable(AColor.TRANSPARENT))
            window.addFlags(WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN)
            window.setDimAmount(0f)
            window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        } catch (t: Throwable) {
            Log.w(TAG, "setupWindow failed: $t")
        }
    }

    private fun computeGeometry(anchorX: Float, anchorY: Float, screenW: Float, screenH: Float) {
        padV = 8f * density
        actionRowH = 56f * density
        dividerBlockH = 17f * density
        rowH = 48f * density
        panelW = 232f * density
        val hasActions = actions.isNotEmpty()
        val hasRows = rows.isNotEmpty()
        panelH = padV * 2f +
            (if (hasActions) actionRowH else 0f) +
            (if (hasActions && hasRows) dividerBlockH else 0f) +
            rows.size * rowH

        val margin = 10f * density
        val statusTop = getSystemDimen("status_bar_height", (36f * density).toInt()).toFloat() + margin
        val navBottom = (40f * density)

        // 原生菜单：弹出在图标上方，左缘大致对齐图标左边；放不下则放到下方
        var x = anchorX - 40f * density
        var y = anchorY - 34f * density - panelH
        if (y < statusTop) y = anchorY + 40f * density
        if (y + panelH > screenH - navBottom) y = (screenH - navBottom - panelH).coerceAtLeast(statusTop)
        x = x.coerceIn(margin, (screenW - panelW - margin).coerceAtLeast(margin))
        panelX = x
        panelY = y
    }

    private fun getSystemDimen(name: String, def: Int): Int {
        val id = resources.getIdentifier(name, "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else def
    }

    /** 命中：返回 -1 无；行下标 0..n-1；顶部图标操作用 1000+i。 */
    private fun hitTarget(x: Float, y: Float): Int {
        val relX = x - panelX
        val relY = y - panelY
        if (relX < 0f || relY < 0f || relX > panelW || relY > panelH) return -1
        var cy = padV
        if (actions.isNotEmpty()) {
            if (relY >= cy && relY < cy + actionRowH) {
                val slot = (relX / (panelW / actions.size.coerceAtLeast(1)))
                val idx = slot.toInt().coerceIn(0, actions.size - 1)
                return 1000 + idx
            }
            cy += actionRowH
        }
        if (actions.isNotEmpty() && rows.isNotEmpty()) cy += dividerBlockH
        if (rows.isNotEmpty()) {
            val ry = relY - cy
            if (ry >= 0f && ry < rows.size * rowH) {
                return (ry / rowH).toInt().coerceIn(0, rows.size - 1)
            }
        }
        return -1
    }

    // ------------------------------------------------------------ 外部（原始长按手势）触摸

    private fun handleExternalTouch(action: Int, x: Float, y: Float) {
        when (action) {
            MotionEvent.ACTION_DOWN -> {
                downX = x; downY = y; moved = false; target = -1
            }
            MotionEvent.ACTION_MOVE -> {
                if (!moved && hypot((x - downX).toDouble(), (y - downY).toDouble()) > 8.0 * density) {
                    moved = true
                }
                if (moved) target = hitTarget(x, y)
            }
            MotionEvent.ACTION_UP -> {
                val t = hitTarget(x, y)
                target = t
                if (moved) {
                    if (t >= 0) commit(t) else dismiss()
                } else {
                    keepAndInteract()
                }
            }
            MotionEvent.ACTION_CANCEL -> keepAndInteract()
        }
    }

    private fun keepAndInteract() {
        // 新版流程：Activity 启动时已是可聚焦/可触摸态，长按手指抬起后菜单直接保持可交互
        target = -1
    }

    private fun commit(t: Int) {
        if (isFinishingByUs) return
        isFinishingByUs = true
        sentClose = true
        if (t >= 1000) {
            val kind = actions.getOrNull(t - 1000)
            if (kind != null) {
                sendControl(QuickMenuContract.OP_ACTION, kind = kind)
            } else {
                sendControl(QuickMenuContract.OP_DISMISS)
            }
        } else {
            val row = rows.getOrNull(t)
            if (row != null) {
                sendControl(QuickMenuContract.OP_SHORTCUT, shortcutId = row.id)
            } else {
                sendControl(QuickMenuContract.OP_DISMISS)
            }
        }
        finishNoAnim()
    }

    private fun dismiss() {
        if (isFinishingByUs) return
        isFinishingByUs = true
        sentClose = true
        sendControl(QuickMenuContract.OP_DISMISS)
        finishNoAnim()
    }

    private fun finishNoAnim() {
        finish()
        try {
            overridePendingTransition(0, 0)
        } catch (_: Throwable) {
        }
    }

    private fun sendControl(op: String, kind: Int = -1, shortcutId: String? = null) {
        try {
            val i = Intent(QuickMenuContract.ACTION_CONTROL)
            i.setPackage(QuickMenuContract.PKG_SYSTEMUI)
            i.putExtra(QuickMenuContract.EXTRA_TOKEN, token)
            i.putExtra(QuickMenuContract.EXTRA_OP, op)
            if (kind >= 0) i.putExtra(QuickMenuContract.EXTRA_KIND, kind)
            if (shortcutId != null) i.putExtra(QuickMenuContract.EXTRA_SHORTCUT_ID, shortcutId)
            sendBroadcast(i)
        } catch (t: Throwable) {
            Log.w(TAG, "sendControl($op) failed: $t")
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(receiver)
        } catch (_: Throwable) {
        }
        if (!sentClose && token.isNotEmpty()) {
            sendControl(QuickMenuContract.OP_DISMISS)
        }
        super.onDestroy()
    }

    // ------------------------------------------------------------ Compose UI

    @Composable
    private fun OverlayContent() {
        val colors = hyperColors
        val night = colors.night

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0x24000000))
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val start = hitTarget(down.position.x, down.position.y)
                        val outside = start < 0
                        target = if (outside) -1 else start
                        var last = start
                        while (true) {
                            val ev = awaitPointerEvent(PointerEventPass.Initial)
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            val t = hitTarget(ch.position.x, ch.position.y)
                            if (ch.pressed) {
                                target = if (outside) -1 else t
                                last = t
                                ch.consume()
                            } else {
                                if (outside) {
                                    dismiss()
                                } else if (last >= 0) {
                                    commit(last)
                                } else {
                                    target = -1
                                }
                                break
                            }
                        }
                    }
                },
        ) {
            val dx = with(LocalDensity.current) { panelX.toDp() }
            val dy = with(LocalDensity.current) { panelY.toDp() }
            val w = with(LocalDensity.current) { panelW.toDp() }
            val h = with(LocalDensity.current) { panelH.toDp() }
            GlassPanel(
                night = night,
                modifier = Modifier
                    .absoluteOffset { IntOffset(panelX.roundToInt(), panelY.roundToInt()) }
                    .size(w, h),
            )
        }

        BackHandler(enabled = true) { dismiss() }
    }

    @Composable
    private fun GlassPanel(night: Boolean, modifier: Modifier = Modifier) {
        val shape = RoundedCornerShape(24.dp)
        val panelBg = if (night) Color(0xC92B2B2D) else Color(0xC9F4F4F4)
        val topGlow = if (night) Color(0x2EFFFFFF) else Color(0x99FFFFFF)
        val borderColor = if (night) Color(0x2EFFFFFF) else Color(0xA6FFFFFF)
        val ink = if (night) Color(0xE6FFFFFF) else Color(0xE6000000)
        val divider = if (night) Color(0x26FFFFFF) else Color(0x1F000000)
        val pressed = if (night) Color(0x1FFFFFFF) else Color(0x14000000)
        val density = LocalDensity.current

        Box(
            modifier = modifier
                .shadow(
                    elevation = 22.dp,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.30f),
                    spotColor = Color.Black.copy(alpha = 0.34f),
                )
                .background(panelBg, shape)
                .background(
                    Brush.verticalGradient(listOf(topGlow, Color.Transparent)),
                    shape,
                )
                .border(0.7.dp, borderColor, shape)
                .clip(shape)
                .padding(vertical = with(density) { padV.toDp() }),
        ) {
            Column(Modifier.fillMaxSize()) {
                if (actions.isNotEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { actionRowH.toDp() }),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        actions.forEachIndexed { i, kind ->
                            val t = 1000 + i
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(15.dp))
                                    .background(if (target == t) pressed else Color.Transparent),
                                contentAlignment = Alignment.Center,
                            ) {
                                ActionGlyph(kind = kind, tint = ink, size = 24.dp)
                            }
                        }
                    }
                }
                if (actions.isNotEmpty() && rows.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { dividerBlockH.toDp() }),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .padding(horizontal = 16.dp)
                                .fillMaxWidth()
                                .height(0.6.dp)
                                .background(divider),
                        )
                    }
                }
                rows.forEachIndexed { idx, row ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(with(density) { rowH.toDp() })
                            .padding(horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape(15.dp))
                                .background(if (target == idx) pressed else Color.Transparent)
                                .padding(horizontal = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            val bmp = remember(row.icon) { row.icon?.asImageBitmap() }
                            if (bmp != null) {
                                Image(
                                    bitmap = bmp,
                                    contentDescription = null,
                                    modifier = Modifier.size(30.dp).clip(CircleShape),
                                )
                            } else {
                                Box(
                                    Modifier
                                        .size(30.dp)
                                        .clip(CircleShape)
                                        .background(pressed),
                                )
                            }
                            Spacer(Modifier.width(12.dp))
                            Text(
                                text = row.label,
                                color = ink,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun ActionGlyph(kind: Int, tint: Color, size: androidx.compose.ui.unit.Dp) {
        androidx.compose.foundation.Canvas(Modifier.size(size)) {
            val w = this.size.width
            val h = this.size.height
            val sw = w * 0.075f
            val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
            if (kind == QuickMenuContract.KIND_UNINSTALL) {
                // 垃圾桶：盖线 + 提手 + 桶身 + 两条内线
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.20f, h * 0.27f),
                    androidx.compose.ui.geometry.Offset(w * 0.80f, h * 0.27f), sw, StrokeCap.Round)
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.40f, h * 0.18f),
                    androidx.compose.ui.geometry.Offset(w * 0.60f, h * 0.18f), sw, StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = androidx.compose.ui.geometry.Offset(w * 0.28f, h * 0.34f),
                    size = androidx.compose.ui.geometry.Size(w * 0.44f, h * 0.50f),
                    cornerRadius = androidx.compose.ui.geometry.CornerRadius(w * 0.07f, w * 0.07f),
                    style = stroke,
                )
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.43f, h * 0.44f),
                    androidx.compose.ui.geometry.Offset(w * 0.43f, h * 0.72f), sw, StrokeCap.Round)
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.57f, h * 0.44f),
                    androidx.compose.ui.geometry.Offset(w * 0.57f, h * 0.72f), sw, StrokeCap.Round)
            } else {
                // 应用信息：圆圈 + i 的点与竖线
                drawCircle(
                    color = tint,
                    radius = w * 0.40f,
                    center = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.5f),
                    style = stroke,
                )
                drawCircle(
                    color = tint,
                    radius = w * 0.05f,
                    center = androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.33f),
                )
                drawLine(tint, androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.46f),
                    androidx.compose.ui.geometry.Offset(w * 0.5f, h * 0.69f), sw, StrokeCap.Round)
            }
        }
    }

    companion object {
        private const val TAG = "HyperHandQuickMenu"
    }
}
