package io.github.zpan2327.hyperhand

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import top.yukonga.miuix.kmp.basic.DropdownItem
import top.yukonga.miuix.kmp.basic.DropdownEntry
import top.yukonga.miuix.kmp.basic.DropdownDefaults
import top.yukonga.miuix.kmp.popup.OverlayDropdownPopup
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp

/**
 * Compose 版组件层 —— 与 [Ui] 逐条对齐。
 *
 * 每处度量都能在 `Ui.java` 里找到出处。**三处刻意保留的非 miuix 行为**（迁移时不要"顺手改正"）：
 * 1. 分组标题内边距 16dp（不是 miuix 的 14dp），保证内容线在 28dp；
 * 2. 开关行只有开关本身可点，行标题与空白区不触发切换；
 * 3. 行与行之间不画分隔线。
 */

// ---------------------------------------------------------------- 文本

/**
 * 统一文本入口。对应 `Ui.text(...)`：`includeFontPadding = false`（Compose 1.6 起
 * `PlatformTextStyle` 默认就是 false），行高显式给出，避免多行摘要比原生高 1~2dp。
 */
@Composable
fun HyperTextLabel(
    text: String,
    color: Color,
    size: TextUnit,
    weight: FontWeight = HyperWeight.regular,
    lineHeight: TextUnit = HyperLineHeight.text16,
    modifier: Modifier = Modifier,
    textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE,
) {
    BasicText(
        text = text,
        style = TextStyle(
            color = color,
            fontSize = size,
            fontWeight = weight,
            lineHeight = lineHeight,
            textAlign = textAlign ?: TextAlign.Unspecified,
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = modifier,
    )
}

// ---------------------------------------------------------------- 基础行

/** 行外壳：minHeight 56dp、左右 16dp、上下 10dp，垂直居中（对应 `Ui.rowShell`）。 */
@Composable
fun HyperRowShell(
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = HyperDimens.rowMinH)
            .padding(horizontal = HyperDimens.rowPadH, vertical = HyperDimens.rowPadV),
        verticalAlignment = Alignment.CenterVertically,
        content = content,
    )
}

/** 两行内容：标题 17sp Medium + 摘要 14sp，摘要与标题间距 3dp（对应 `Ui.twoLine`）。 */
@Composable
fun HyperTwoLine(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    titleColor: Color? = null,
) {
    val c = hyperColors
    Column(modifier = modifier) {
        HyperTextLabel(
            text = title,
            color = titleColor ?: c.title,
            size = HyperText.row,
            weight = HyperWeight.medium,
            lineHeight = HyperLineHeight.row,
        )
        if (!summary.isNullOrEmpty()) {
            HyperTextLabel(
                text = summary,
                color = c.summary,
                size = HyperText.sum,
                lineHeight = HyperLineHeight.summary,
                modifier = Modifier.padding(top = 3.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 卡片

/**
 * miuix Card：16dp squircle 底，无内边距（行自己带 16dp）。对应 `Ui.card`。
 *
 * 用 `background(shape=)` 而不是 `clip(shape)`：原生侧卡片的裁剪是
 * `setClipToOutline(true)`，而 `Squircle.D.getOutline` 给的是**普通圆角矩形**
 * —— 也就是说「背景是超椭圆、裁剪按圆角矩形」。这里保持同样的分工。
 */
@Composable
fun HyperCard(
    modifier: Modifier = Modifier,
    glass: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = hyperColors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(color = if (glass) c.cardGlass else c.card, shape = HyperShapes.card),
        content = content,
    )
}

// ---------------------------------------------------------------- 标题

/**
 * 页面级分组标题：14sp Bold + padding(16, 14, 16, 6)。
 * 外层已有 12dp 页边距 → 文字起点 28dp，与行标题同一条内容线（对应 `Ui.section`）。
 */
@Composable
fun HyperSectionTitle(text: String, modifier: Modifier = Modifier) {
    val c = hyperColors
    HyperTextLabel(
        text = text,
        color = c.section,
        size = HyperText.section,
        weight = HyperWeight.bold,
        lineHeight = HyperLineHeight.section,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp),
    )
}

/** 卡内分段标题：padding(16, 16, 16, 4)，与卡内行文字左边界对齐（对应 `Ui.cardSection`）。 */
@Composable
fun HyperCardSection(text: String, modifier: Modifier = Modifier) {
    val c = hyperColors
    HyperTextLabel(
        text = text,
        color = c.section,
        size = HyperText.section,
        weight = HyperWeight.bold,
        lineHeight = HyperLineHeight.section,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp),
    )
}

// ---------------------------------------------------------------- 按压

/**
 * 可点区域的按压反馈 + 触感（对应 `Ui.rowRipple` / `Ui.tapFeedback` / `Ui.pressScale`）。
 *
 * 原生侧用的是 `RippleDrawable`（水波扩散）。这里不引 `material-ripple`：用一个静态按压色
 * 叠加，静态帧的色值两者一致（亮色 `#0D000000` / 暗色 `#14FFFFFF`），只有扩散动画不同。
 * 若要完全一致，把 [indication] 换成 `ripple(color = …)` 即可（需加
 * `androidx.compose.material:material-ripple` 依赖）。
 *
 * @param light true = 最轻一档触感（列表行），false = 实一点（按钮）
 * @param pressScale 按下缩小到该比例，null 表示不缩放
 */
fun Modifier.hyperPressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    light: Boolean = true,
    pressScale: Float? = null,
    shape: Shape? = null,
): Modifier = composed {
    val context = LocalContext.current
    val colors = hyperColors
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val overlay = if (colors.night) Color.White.copy(alpha = 0.08f) else Color.Black.copy(alpha = 0.05f)

    val scale by animateFloatAsState(
        targetValue = if (pressScale != null && pressed) pressScale else 1f,
        animationSpec = tween(durationMillis = if (pressed) 90 else 170),
        label = "hyperPressScale",
    )

    var m = this
    if (pressScale != null) {
        m = m.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    }
    if (shape != null) {
        m = m.clip(shape)
    }
    m = m.drawWithContent {
        drawContent()
        if (pressed && enabled) {
            drawRect(color = overlay)
        }
    }
    m.clickable(
        enabled = enabled,
        interactionSource = source,
        indication = null,
    ) {
        val h = Haptics.get(context)
        if (light) h.tick() else h.click()
        onClick()
    }
}

// ---------------------------------------------------------------- 开关

/**
 * Miuix Switch，自绘（对应 `Ui.SwitchView`）：49 × 28dp 轨道、20dp 圆钮（关 4 / 开 25）、
 * 按下圆钮放大 1.127。
 *
 * 三组弹簧照搬 miuix 原值：轨道色 `spring(438.6, 0.99)`、圆钮位移 `spring(987, 0.7)`、
 * 按压缩放 `spring(987, 0.6)`。Compose 的 `spring()` 与原生侧手写的半隐式欧拉积分
 * 是同一个物理模型，参数相同即手感相同。
 */
@Composable
fun HyperSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val colors = hyperColors
    val context = LocalContext.current
    val track = remember { Animatable(if (checked) 1f else 0f) }
    val press = remember { Animatable(0f) }

    LaunchedEffect(checked) {
        track.animateTo(
            targetValue = if (checked) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.99f, stiffness = 438.6f),
        )
    }

    val offColor = if (colors.night) Color(0xFF505050) else Color(0xFFE6E6E6)
    val trackColor = lerp(offColor, colors.primary, track.value.coerceIn(0f, 1f))

    Canvas(
        modifier = modifier
            .size(49.dp, 28.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        press.animateTo(1f, spring(dampingRatio = 0.6f, stiffness = 987f))
                        tryAwaitRelease()
                        press.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 987f))
                    },
                    onTap = {
                        // 澎湃 OS 的 SWITCH 效果：一记短促的"嗒"，不是转子嗡鸣。
                        Haptics.get(context).toggle()
                        onCheckedChange(!checked)
                    },
                )
            },
    ) {
        val w = size.width
        val h = size.height
        val t = track.value.coerceIn(0f, 1f)
        drawRoundRect(color = trackColor, cornerRadius = CornerRadius(h / 2f, h / 2f))

        val thumb = 20.dp.toPx() * (1f + 0.127f * press.value.coerceIn(0f, 1f))
        val left = 4.dp.toPx() + t * (w - 8.dp.toPx() - thumb)
        val cy = h / 2f
        drawCircle(
            color = Color(0x1F000000),
            radius = thumb / 2f,
            center = Offset(left + thumb / 2f, cy + 1.2.dp.toPx()),
        )
        drawCircle(
            color = Color.White,
            radius = thumb / 2f,
            center = Offset(left + thumb / 2f, cy),
        )
    }
}

/**
 * 开关行（对应 `Ui.switchRow`）。
 *
 * **只有右侧开关本身可点**：行标题、摘要、空白区都不触发切换（原生侧为此专门改过，
 * miuix 的 `SwitchPreference` 默认整行可点，直接换会改行为）。
 */
@Composable
fun HyperSwitchRow(
    title: String,
    summary: String?,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    HyperRowShell(
        modifier = modifier.hyperPressable(
            // 整行可点：miuix 的 `SwitchPreference` 就是整行切换。
            // 之前只有 49×28dp 的开关本身能点，实测在真机上「点行没反应」——
            // 开关自己的 pointerInput 会消费事件，所以两者不会重复触发。
            onClick = { onCheckedChange(!checked) },
            enabled = enabled,
            pressScale = null,
        ),
    ) {
        HyperTwoLine(title, summary, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        HyperSwitch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

// ---------------------------------------------------------------- 行尾箭头

/** 跳转类行用 ArrowRight：14 × 14dp，左边距 6dp（对应 `Ui.addChevron`）。 */
@Composable
private fun RowScope.ChevronEnd() {
    val c = hyperColors
    Spacer(Modifier.width(6.dp))
    HyperIcon(Icons.CHEVRON, 14.dp, c.chevron)
}

/** 选择类行用 ArrowUpDown：10 × 16dp，左边距 8dp（对应 `Ui.addDropdownArrow`）。 */
@Composable
private fun RowScope.DropdownArrowEnd() {
    val c = hyperColors
    Spacer(Modifier.width(8.dp))
    HyperArrowUpDown(tint = c.chevron)
}

// ---------------------------------------------------------------- 设置行

/**
 * 数值行：右侧当前值 + 双箭头，点行打开参数子页（对应 `Ui.valueRow`）。
 * 值文本限宽 42% 屏宽，避免长单位把标题挤成两行。
 */
@Composable
fun HyperValueRow(
    title: String,
    summary: String?,
    value: String,
    unit: String? = null,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = hyperColors
    val shown = if (unit.isNullOrEmpty()) value else "$value $unit"
    HyperRowShell(
        modifier = modifier
            .hyperPressable(onClick = onClick, enabled = enabled, pressScale = null)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
    ) {
        HyperTwoLine(title, summary, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        HyperTextLabel(
            text = shown,
            color = c.chevron,
            size = HyperText.sum,
            lineHeight = HyperLineHeight.summary,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(max = hyperValueMaxWidth()),
        )
        DropdownArrowEnd()
    }
}

/** 单选行：右侧显示当前选项文字（对应 `Ui.choiceRow`）。 */
@Composable
fun HyperChoiceRow(
    title: String,
    summary: String?,
    selectedText: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val c = hyperColors
    HyperRowShell(
        modifier = modifier
            .hyperPressable(onClick = onClick, enabled = enabled)
            .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
    ) {
        HyperTwoLine(title, summary, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        HyperTextLabel(
            text = selectedText,
            color = c.chevron,
            size = HyperText.sum,
            lineHeight = HyperLineHeight.summary,
            textAlign = TextAlign.End,
            modifier = Modifier.widthIn(max = hyperValueMaxWidth()),
        )
        DropdownArrowEnd()
    }
}

/** 操作 / 跳转行：可选图标方块 + 两行文字 + 可选行尾文字 + 右箭头（对应 `Ui.navRow`）。 */
@Composable
fun HyperNavRow(
    title: String,
    summary: String?,
    modifier: Modifier = Modifier,
    iconKind: Int = -1,
    iconTint: Color? = null,
    endText: String? = null,
    onClick: (() -> Unit)? = null,
) {
    val c = hyperColors
    val press = if (onClick != null) {
        Modifier.hyperPressable(onClick = onClick)
    } else {
        Modifier
    }
    HyperRowShell(modifier = modifier.then(press)) {
        if (iconKind >= 0) {
            HyperIconTile(iconKind, iconTint ?: c.primary)
            Spacer(Modifier.width(12.dp))
        }
        HyperTwoLine(title, summary, Modifier.weight(1f))
        if (!endText.isNullOrEmpty()) {
            Spacer(Modifier.width(8.dp))
            HyperTextLabel(
                text = endText,
                color = c.chevron,
                size = HyperText.sum,
                lineHeight = HyperLineHeight.summary,
            )
        }
        ChevronEnd()
    }
}

/** 圆角图标底 + 线性图标（对应 `Ui.iconTile`）：32dp、圆角 10dp、底色为强调色的 10%/20%。 */
@Composable
fun HyperIconTile(kind: Int, tint: Color, modifier: Modifier = Modifier) {
    val colors = hyperColors
    Box(
        modifier = modifier
            .size(32.dp)
            .background(
                color = tint.withAlpha(if (colors.night) 0.20f else 0.10f),
                shape = SquircleShape(10.dp),
            ),
        contentAlignment = Alignment.Center,
    ) {
        HyperIcon(kind, 18.dp, tint)
    }
}

// ---------------------------------------------------------------- 信息块

/**
 * SonyPods InfoText：标签 17sp Medium 在上、数值 14sp 在下，条目间距 24dp、无分隔线
 * （对应 `Ui.infoText` / `Ui.infoPair`）。
 */
@Composable
fun HyperInfoText(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    gapAfter: Boolean = true,
) {
    val c = hyperColors
    Column(modifier = modifier.padding(bottom = if (gapAfter) 24.dp else 0.dp)) {
        HyperTextLabel(
            text = label,
            color = c.title,
            size = HyperText.row,
            weight = HyperWeight.medium,
            lineHeight = HyperLineHeight.row,
        )
        HyperTextLabel(
            text = value,
            color = c.summary,
            size = HyperText.sum,
            lineHeight = HyperLineHeight.summary,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
}

/** 多行说明块：14sp、行距 4dp、padding(16, 10, 16, 14)（对应 `Ui.block`）。 */
@Composable
fun HyperBlock(text: String, modifier: Modifier = Modifier) {
    val c = hyperColors
    HyperTextLabel(
        text = text,
        color = c.summary,
        size = HyperText.sum,
        lineHeight = HyperLineHeight.summaryLoose,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 14.dp),
    )
}

/** 卡内强调块（浅色底）：圆角 10dp、高亮色 7%/16%、外边距(16, 2, 16, 14)（对应 `Ui.hintBlock`）。 */
@Composable
fun HyperHintBlock(
    text: String,
    accent: Color,
    modifier: Modifier = Modifier,
) {
    val colors = hyperColors
    HyperTextLabel(
        text = text,
        color = colors.summary,
        size = HyperText.sum,
        lineHeight = HyperLineHeight.summary,
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 2.dp, end = 16.dp, bottom = 14.dp)
            .background(
                color = accent.withAlpha(if (colors.night) 0.16f else 0.07f),
                shape = SquircleShape(10.dp),
            )
            .padding(horizontal = 12.dp, vertical = 10.dp),
    )
}

// ---------------------------------------------------------------- 按钮

/** miuix TextButton（primary）：primary 底 + onPrimary 字，16dp 圆角（对应 `Ui.primaryButton`）。 */
@Composable
fun HyperPrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = hyperColors
    Box(
        modifier = modifier
            .height(40.dp)
            .hyperPressable(
                onClick = onClick,
                enabled = enabled,
                light = false,
                pressScale = 0.965f,
                shape = HyperShapes.button,
            )
            .background(color = c.primary, shape = HyperShapes.button),
        contentAlignment = Alignment.Center,
    ) {
        HyperTextLabel(
            text = text,
            color = c.onPrimary,
            size = HyperText.row,
            weight = HyperWeight.medium,
            lineHeight = HyperLineHeight.row,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

/** miuix TextButton（普通）：secondaryVariant 底 + onSecondaryVariant 字（对应 `Ui.secondaryButton`）。 */
@Composable
fun HyperSecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val c = hyperColors
    Box(
        modifier = modifier
            .height(40.dp)
            .hyperPressable(
                onClick = onClick,
                enabled = enabled,
                light = false,
                pressScale = 0.965f,
                shape = HyperShapes.button,
            )
            .background(color = c.fill, shape = HyperShapes.button),
        contentAlignment = Alignment.Center,
    ) {
        HyperTextLabel(
            text = text,
            color = c.onFill,
            size = HyperText.row,
            weight = HyperWeight.medium,
            lineHeight = HyperLineHeight.row,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
    }
}

// ---------------------------------------------------------------- 页面

/**
 * 一页的骨架：滚动容器 + 12dp 页边距（对应 `Ui.page`）。
 *
 * 与原生 `MiuixScrollView` 的差别只有越界回弹：原生是自己实现的
 * `defaultParabolaScrollEasing`（起点 1:1、饱和在 20% 视口）。Compose 侧用
 * `verticalScroll` + miuix 的 overscroll 或默认的 stretch overscroll 替代，
 * 手感需要在真机上比对后决定（见 docs/COMPOSE_MIGRATION.md §5.6）。
 */
@Composable
fun HyperPage(
    scrollState: ScrollState,
    modifier: Modifier = Modifier,
    background: Color? = null,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = hyperColors
    val pad = hyperPagePadding()
    Column(
        modifier = modifier
            .fillMaxSize()
            .background(background ?: c.bg)
            .verticalScroll(scrollState)
            .padding(contentPadding)
            .padding(horizontal = pad),
        content = content,
    )
}

/** 页面级的竖向间距工具：卡片之间 12dp（对应 `Ui.cardLp`）。 */
@Composable
fun HyperCardGap() {
    Spacer(Modifier.height(HyperDimens.cardGap))
}

/**
 * 选择类行（对应旧 `Ui.choiceRow` + `choiceDropdown`）—— 点行弹 **MIUIX 的下拉浮层**，
 * 不是自造对话框。
 *
 * 这一点是「像不像」的关键：旧实现走的是 `MiuixDropdownHost` → `OverlayDropdownPopup`
 * （锚在行下方的浮层、背景压暗、勾选态、进出场动画全由库负责）。迁移时我图省事用了
 * `Dialog`（屏幕居中 + 全屏遮罩），位置、遮罩、动画三样都不一样，所以一眼就不像。
 *
 * `renderInRootScaffold = false`：用本地 Popup 而不是根 Scaffold，避免为新入口引入
 * 一个只为弹层存在的 Scaffold 层级；层级不够时再改成 true。
 */
@Composable
fun HyperDropdownRow(
    title: String,
    summary: String?,
    options: List<String>,
    selectedIndex: Int,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onSelect: (Int) -> Unit,
) {
    val c = hyperColors
    var expanded by remember { mutableStateOf(false) }

    Box {
        HyperRowShell(
            modifier = modifier
                .hyperPressable(
                    onClick = { if (enabled) expanded = true },
                    enabled = enabled,
                )
                .graphicsLayer { alpha = if (enabled) 1f else 0.5f },
        ) {
            HyperTwoLine(title, summary, Modifier.weight(1f))
            Spacer(Modifier.width(12.dp))
            HyperTextLabel(
                text = options.getOrElse(selectedIndex) { "" },
                color = c.chevron,
                size = HyperText.sum,
                lineHeight = HyperLineHeight.summary,
                textAlign = TextAlign.End,
                modifier = Modifier.widthIn(max = hyperValueMaxWidth()),
            )
            DropdownArrowEnd()
        }

        // 选项自带 MIUIX 的触感与选中态，不再叠加我们自己的震动。
        OverlayDropdownPopup(
            entries = listOf(
                DropdownEntry(
                    items = options.mapIndexed { index, label ->
                        DropdownItem(
                            text = label,
                            selected = index == selectedIndex,
                            onClick = {
                                expanded = false
                                onSelect(index)
                            },
                        )
                    },
                ),
            ),
            show = expanded,
            onDismiss = { expanded = false },
            onDismissFinished = {},
            maxHeight = 420.dp,
            dropdownColors = DropdownDefaults.dropdownColors(),
            renderInRootScaffold = false,
        )
    }
}
