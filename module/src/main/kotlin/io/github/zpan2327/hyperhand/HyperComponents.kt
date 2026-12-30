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
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.SmallTitle
import top.yukonga.miuix.kmp.basic.Button
import top.yukonga.miuix.kmp.basic.ButtonDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.glass.GlassCard
import top.yukonga.miuix.kmp.glass.GlassCardDefaults
import top.yukonga.miuix.kmp.glass.GlassDialogButton
import top.yukonga.miuix.kmp.glass.GlassDialogButtonRole
import top.yukonga.miuix.kmp.glass.GlassDropdownPreference
import top.yukonga.miuix.kmp.preference.ArrowPreference
import top.yukonga.miuix.kmp.preference.OverlayDropdownPreference
import top.yukonga.miuix.kmp.preference.SwitchPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
    // 走 miuix 的 Text（字体族/字距/行高默认值都来自 MiuixTheme），
    // 不再用 BasicText + 手写 TextStyle。
    Text(
        text = text,
        modifier = modifier,
        color = color,
        fontSize = size,
        fontWeight = weight,
        lineHeight = lineHeight,
        textAlign = textAlign ?: TextAlign.Start,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
    )
}

// ---------------------------------------------------------------- 基础行

// ---------------------------------------------------------------- 卡片

/**
 * OS4 分组卡片：miuix [GlassCard]（20dp 超椭圆 + 半透明玻璃填充），
 * 配合页面渐变背景与顶栏/底栏玻璃，形成 OS4 的 Glass Component 层次。
 */
@Composable
fun HyperCard(
    modifier: Modifier = Modifier,
    glass: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val c = hyperColors
    val colors = if (glass) {
        GlassCardDefaults.colors(color = c.cardGlass)
    } else {
        GlassCardDefaults.colors()
    }
    GlassCard(
        modifier = modifier.fillMaxWidth(),
        cornerRadius = 20.dp,
        colors = colors,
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
    // miuix 原生 SmallTitle（SonyPods 的分组标题就是它，insideMargin 用同一组值）。
    SmallTitle(
        text = text,
        modifier = modifier.fillMaxWidth(),
        // SmallTitle 默认取 primary（会变成蓝色）；分组标题要用次级文字色。
        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        insideMargin = PaddingValues(start = 14.dp, top = 14.dp, end = 28.dp, bottom = 6.dp),
    )
}

/** 卡内分段标题：padding(16, 16, 16, 4)，与卡内行文字左边界对齐（对应 `Ui.cardSection`）。 */
@Composable
fun HyperCardSection(text: String, modifier: Modifier = Modifier) {
    SmallTitle(
        text = text,
        modifier = modifier.fillMaxWidth(),
        textColor = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        insideMargin = PaddingValues(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 4.dp),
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
 * @param haptic false = 不发自定义触感（对齐 SonyPods：它的 IconButton/TextButton
 *   全工程零 Haptics 调用，点击安静）。true 时沿用旧版 Ui.java 的按钮/行触感。
 * @param pressScale 按下缩小到该比例，null 表示不缩放
 */
fun Modifier.hyperPressable(
    onClick: () -> Unit,
    enabled: Boolean = true,
    light: Boolean = true,
    haptic: Boolean = true,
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
        if (haptic) {
            val h = Haptics.get(context)
            if (light) h.tick() else h.click()
        }
        onClick()
    }
}

// ---------------------------------------------------------------- 触感

/** 取主界面的澎湃触感单例；宿主 View 由 `HyperHandActivity` 的 `ProvideSkHaptics` 统一挂载。 */
@Composable
fun rememberHyperHaptics(): Haptics {
    val context = LocalContext.current
    return remember(context) { Haptics.get(context) }
}

// ---------------------------------------------------------------- 开关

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
    val haptics = rememberHyperHaptics()
    // miuix 原生 SwitchPreference：整行可点、开关/禁用态都由库负责；触感由澎湃引擎补上。
    SwitchPreference(
        title = title,
        summary = summary.orEmpty(),
        checked = checked,
        onCheckedChange = { on ->
            haptics.toggle()
            onCheckedChange(on)
        },
        modifier = modifier,
        enabled = enabled,
    )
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
    val shown = if (unit.isNullOrEmpty()) value else "$value $unit"
    val haptics = rememberHyperHaptics()
    // miuix 原生 BasicComponent：行 + 右侧自定义 endActions（SonyPods 的数值行同款写法）。
    BasicComponent(
        title = title,
        summary = summary.orEmpty(),
        enabled = enabled,
        modifier = modifier,
        endActions = {
            Text(
                text = shown,
                fontSize = MiuixTheme.textStyles.body2.fontSize,
                color = MiuixTheme.colorScheme.onSurfaceVariantActions,
            )
            Spacer(Modifier.width(6.dp))
            HyperArrowUpDown(tint = MiuixTheme.colorScheme.onSurfaceVariantActions)
        },
        onClick = {
            haptics.tick()
            onClick()
        },
    )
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
    // miuix 原生 ArrowPreference：行、摘要、右侧箭头、按压缩放都由库负责。
    val haptics = rememberHyperHaptics()
    ArrowPreference(
        title = title,
        summary = summary.orEmpty(),
        modifier = modifier,
        endActions = if (!endText.isNullOrEmpty()) {
            {
                Text(
                    text = endText,
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantActions,
                )
            }
        } else {
            {}
        },
        onClick = {
            haptics.tick()
            onClick?.invoke()
        },
    )
}

// ---------------------------------------------------------------- 信息块

// ---------------------------------------------------------------- 按钮

/** OS4 Glass 对话框同款胶囊按钮（primary 角色）：用于重启作用域等主操作。 */
@Composable
fun HyperPrimaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val haptics = rememberHyperHaptics()
    GlassDialogButton(
        onClick = {
            haptics.clickPrimary()
            onClick()
        },
        modifier = modifier,
        enabled = enabled,
        role = GlassDialogButtonRole.Primary,
    ) {
        Text(text = text, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    }
}

/** OS4 Glass 对话框同款胶囊按钮（普通角色）：次级操作。 */
@Composable
fun HyperSecondaryButton(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    contentColor: Color? = null,
    onClick: () -> Unit,
) {
    val haptics = rememberHyperHaptics()
    GlassDialogButton(
        onClick = {
            haptics.click()
            onClick()
        },
        modifier = modifier,
        enabled = enabled,
        role = GlassDialogButtonRole.Normal,
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            color = contentColor ?: Color.Unspecified,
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
    // OS4 Glass：miuix-glass 的下拉 preference（玻璃弹层 + 玻璃行）；没有 backdrop 时退回普通弹层。
    // 展开由 miuix 走 LocalHapticFeedback（HyperTheme 已映射到澎湃触感），选择项在这里补 tick。
    val haptics = rememberHyperHaptics()
    val onPick: (Int) -> Unit = { index ->
        haptics.tick()
        onSelect(index)
    }
    val backdrop = LocalHyperBackdrop.current
    if (backdrop != null) {
        GlassDropdownPreference(
            title = title,
            summary = summary,
            items = options,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onPick,
            backdrop = backdrop,
            modifier = modifier,
            enabled = enabled,
        )
    } else {
        OverlayDropdownPreference(
            title = title,
            summary = summary.orEmpty(),
            items = options,
            selectedIndex = selectedIndex,
            onSelectedIndexChange = onPick,
            modifier = modifier,
            enabled = enabled,
        )
    }
}