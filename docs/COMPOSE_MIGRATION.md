# 从原生 View 迁移到 Compose —— 实施方案

> 目标：把设置 App（概览 / 设置 / 关于 + 折叠标题栏 + 横滑分页）整体改为 Compose 实现，
> **像素级保持现有样式与手感不变**，Xposed hook 层（`HyperHand` / `ShortcutSlide` / `SkEngine` 等）完全不动。
>
> 基线版本：3.4.8（30408）

---

## 0. 先纠正一个前提

`Ui.java` 的类注释写得很明确：

> 组件层：全部按 compose-miuix-ui/miuix 的规格手写原生 View，**没有 AndroidX / Compose**，
> 构建链只要 javac + aapt2。

也就是说，现在的界面**并不依赖 miuix 库**，而是把 miuix 的规格抄成了手绘 View。
这个区别决定了迁移策略完全不同：

| 情况 | 举例 | 迁移做法 |
|---|---|---|
| 已经是真 miuix（Compose） | 状态卡 `StatusCardHost`、下拉 `MiuixDropdownHost`、数字选择器、信息框、重启对话框、液态底栏 | 去掉 `AbstractComposeView` 桥，直接在 Compose 树里调用 |
| 规格照抄 miuix、但**有意偏离** | `Ui.section` 的 padding、`MiuixSlider` 的轨道/圆钮、行内不画分隔线、开关行只有开关可点 | 必须逐条翻译旧代码，**不能**直接换成 miuix 组件 |
| 规格照抄 miuix、无偏离 | `Card` 16dp 圆角 / 56dp 行高 / 17sp+14sp 两行文本 / `Switch` 49×28 | 可以直接用 miuix `Card` / `Switch`，但仍建议先用自绘对齐再过一遍 |
| 纯自研逻辑 | squircle 圆角、折叠标题栏、`PagePager` 弹簧、rubber band | 移植算法，不是"找替代组件" |

**结论：迁移的主要工作量不是"换成 miuix 组件"，而是"把手绘的绘制代码翻译成 Compose 的布局与 DrawScope"。**

---

## 1. 现状盘点

| 文件 | 行数 | 性质 | 处置 |
|---|---|---|---|
| `MainActivity.java` | 1272 | 原生壳 + 3 页装配 + insets + 对话框桥 | **重写**为 Compose 壳 |
| `Ui.java` | 1062 | 手绘组件层（Card / Row / Switch / Button / Page） | **拆分重写**，删除 |
| `Theme.java` | 334 | 视觉 token | **转** `HyperTheme.kt`，删除 |
| `Squircle.java` | 180 | 连续曲率圆角路径 | **1:1 移植** `SquircleShape.kt` |
| `Icons.java` | 315 | 21 个 Material Symbols path + 960 viewport | **移植**为 `ImageVector` |
| `TopBar.java` | 381 | Canvas 折叠标题栏 + RenderNode 模糊 | **重写**为 Composable |
| `PagePager.java` | 525 | 自写 ViewPager + 临界阻尼弹簧 | **删除**，换 `HorizontalPager` |
| `PageHost.java` | ~60 | 页面 + 顶栏容器 | 内联进页面 |
| `OverviewPage.java` | 257 | 概览页 | **重写** |
| `SettingsPage.java` | 950 | 设置页（约 60 个配置项） | **重写**（最大一块） |
| `AboutPage.java` | 858 | 关于页（渐变 / 水印 / 玻璃字 / 调试页） | **重写**（次难） |
| `MiuixBg/MiuixCheckbox/MiuixSlider/MiuixScrollView/MiuixDialog` | 427+?+?+546+? | 手绘 miuix 控件 | **删除**（改用 miuix 或 Compose 原生） |
| `GlassBar.java` | 478 | 已废弃的旧玻璃栏 | **删除** |
| `glass/dialogs/*Host.kt`（5 个） | — | Compose→View 桥 | **删除**，直接 Compose |
| `glass/HyperGlassBarView.kt` | ~250 | Compose 玻璃栏的 View 外壳 | **保留**，但改为直接调 `LiquidGlassNavigationBar` |
| `glass/liquidglass/*`（8 个） | ~1700 | Compose 液态玻璃 | **不动** |
| `glass/smartkey/*` | ~3000 | 按键映射全 Compose | **不动** |
| `Cfg/Lang/Haptics/BlurBg/TopShade/Recognizer/Hooks/HyperHand/ShortcutSlide` | — | 逻辑与 hook | **不动** |

需要重写的 UI 代码约 **5000 行 Java**，预计产出 **2500–3000 行 Kotlin**（Compose 更紧凑）。

---

## 2. 目标结构

```
:module  (application, 加 kotlin + compose 插件)
  ├─ hook/            HyperHand, ShortcutSlide, SmartKey hook …（原封不动）
  ├─ data/            Cfg, Lang（原封不动）
  ├─ MainActivity.kt  ← 只做 setContent { HyperHandApp() }
  └─ compose/
       ├─ HyperTheme.kt        token 全量映射（颜色/字号/间距/shape）
       ├─ SquircleShape.kt     连续曲率圆角
       ├─ HyperIcons.kt        21 个 ImageVector
       ├─ component/
       │    ├─ Card.kt         卡片（含 squircle + 按压 scaled）
       │    ├─ Row.kt          SwitchRow / ValueRow / ChoiceRow / NavRow
       │    ├─ Title.kt        SectionTitle / CardSection / LargeTitle
       │    └─ Button.kt       Primary / Secondary / Ghost
       ├─ shell/
       │    ├─ HyperHandApp.kt      Scaffold：pager + topbar + 玻璃底栏
       │    ├─ CollapsingTopBar.kt  折叠标题栏 + 模糊
       │    └─ GlassNavBar.kt       底栏与 pager 联动
       └─ page/
            ├─ OverviewPage.kt
            ├─ SettingsPage.kt
            └─ AboutPage.kt
```

**为什么把 Compose 直接放进 `:module` 而不是新建 `:ui` 库：**
`Cfg` / `Lang` / `Haptics` / `Icons` 目前都是 package-private（无 `public` 修饰）。
Kotlin 跨模块访问 Java 包私有成员会编译失败，要么把十几个类全部 `public` 化，要么新建 `:core` 反转移依赖方向。
**同模块同包最省事**，迁移完成后再考虑拆模块（届时可见性也一并有动力整理）。

代价：`:module` 会带上 kotlin-stdlib（约 1.5MB dex）。作者自己在 `build.gradle.kts` 里记录过冷启动数据
（debug 1320ms / fast 421ms），再扩大 Compose 面会进一步增加首帧成本 —— 这是唯一需要权衡的点，见 §6。

---

## 3. 五期路线（每期可独立验收、可回滚）

### P0 · 地基（不改任何现有行为）
1. `module/build.gradle.kts` 加 `org.jetbrains.kotlin.android` + `org.jetbrains.kotlin.plugin.compose`；
   `settings.gradle.kts` 的 `pluginManagement.plugins` 加同名插件版本 2.4.21。
2. 落地 `HyperTheme.kt` / `SquircleShape.kt` / `HyperIcons.kt` / `component/*`。
3. 新增 `ComposePreviewActivity`（独立入口，不改 `MainActivity`），把 §4 的对照表逐项渲染成一页，
   真机与现有设置页并排截图比对。

**验收**：预览页与现有页在同一屏幕密度下截图 diff，颜色/字号/间距/圆角完全一致。

### P1 · 页面逐个替换（可用 AndroidView 混合过渡）
按 简→繁 顺序：`About` → `Overview` → `Settings`。
过渡期允许 `MainActivity` 里某一页用 `ComposeView` 替换原有 `LinearLayout`：
```java
ComposeView cv = new ComposeView(this);
cv.setContent(() -> { AboutPageKt.AboutPage(pal, cfg); return Unit.INSTANCE; });
```
`PagePager` 的横滑照常工作（`ComposeView` 是普通 View，`MiuixScrollView` 的坑消失前先这样过渡）。

**验收**：每页替换后与原页逐屏截图比对；滚动、折叠标题栏、开关联动全部正常。

### P2 · 外壳替换（决定性收益）
`MainActivity` 改成 Kotlin，`setContent { HyperHandApp() }`；
`PagePager` → `HorizontalPager`，`TopBar` → `CollapsingTopBar`。

这一步之后：
- 删掉 `PagePager.java`（525 行自写弹簧）和 `MiuixScrollView.java`（546 行 rubber band）——
  Compose 的 `PagerDefaults.flingBehavior` + miuix `overScroll` 直接给出作者当初手搓的物理参数；
- `PagePager` 注释里那条"想真正复刻 LSPosed 手感只能上 Compose HorizontalPager，但三页是 Android View，
  塞进 AndroidView 会让 pager 收不到横滑手势"的限制**彻底消失**；
- 底栏跟手：`pager.currentPageOffsetFraction` 直接驱动，不再需要 `onPageScrolled(following)` 那套状态机。

**验收**：横滑手感、吸附、边界硬止、底栏指示器跟手、折叠标题栏模糊重录全部对齐旧版。

### P3 · 清理
删 `Ui.java` / `Theme.java` / `Squircle.java` / `Icons.java` / `Miuix*`（5 个）/ `GlassBar.java` /
`glass/dialogs/*Host.kt`（5 个）/ `PageHost.java`。
`MiuixDialog.java`（原生 Dialog 仿制品）也删掉 —— 确认/信息框全部走 miuix `OverlayDialog`。

### P4 · 收尾
- 把 `HyperGlassBarView` 的 Java 门面去掉，`GlassNavBar` 直接组合 `LiquidGlassNavigationBar`；
- 评估拆分 `:ui` 模块（此时可见性整理有动力）；
- 三语 `strings.xml` 全部走 `stringResource`，`Lang` 只负责 locale 包装。

---

## 4. 样式守恒清单（逐项对照，不许"凭感觉"）

### 4.1 颜色（`Theme.colors()`）

| token | Light | Dark | Compose |
|---|---|---|---|
| bg | `#F7F7F7` | `#000000` | `pageBackground` |
| card | `#FFFFFF` | `#242424` | `surfaceContainer` |
| cardGlass | `#A9FFFFFF` | `#17FFFFFF` | 关于页半透明卡 |
| title | `#000000` | `#F2F2F2` | `onSurface` |
| summary | `#99000000` | `#80FFFFFF` | `onSurfaceVariantSummary` |
| section | `#8C93B0` | `#787E96` | `onBackgroundVariant` |
| chevron | `#66000000` | `#66FFFFFF` | `onSurfaceVariantActions` |
| primary | `#3482FF` | `#277AF7` | `primary` |
| fill | `#F0F0F0` | `#434343` | `secondaryVariant` |
| secondary | `#E6E6E6` | `#505050` | `secondary` |
| success / successBg | `#36D167` / `#DFFAE4` | `#5BD07E` / `#16301F` | 状态卡 |
| warnBg / onWarn | `#EAF2FF` / `#2C6FD8` | `#2B3B54` / `#7FB4FF` | — |
| barBg | `#F2F7F7F7` | `#E6000000` | 顶栏 |
| glassTint/Pill/Border/Shadow | `#6BFFFFFF` / `#8CFFFFFF` / `#8CFFFFFF` / `#1A000000` | `#3DFFFFFF` / `#1FFFFFFF` / `#33FFFFFF` / `#66000000` | 底栏 |

### 4.2 字号 / 字重（`Theme.T_*`，逐条对应 miuix `TextStyles.kt`）

| token | sp | 字重 | 用途 |
|---|---|---|---|
| DISPLAY | 32 | Normal | 折叠大标题 |
| TITLE | 24 | — | title2 |
| HERO | 20 | Medium | 折叠后小标题 |
| STAT | 24 | Bold | 概览数值 |
| ROW | 17 | Medium | 行标题 |
| BODY | 16 | Normal | body1 |
| SUM | 14 | Normal | 摘要 / 行尾值 |
| SECTION | 14 | Bold | 分组标题 |
| CAP | 13 | Normal | footnote |
| TAB | 11 | Normal | 底栏 |

字体族：`sans-serif` / `sans-serif-medium` / `sans-serif:600` / `sans-serif:700` / `sans-serif:800`（字标）。
Compose 用 `FontFamily.Default` + `FontWeight` 即等价（HyperOS 上都会落到 MiSans / RobotoFlex 可变字体）。

### 4.3 间距（dp）

`PAGE 12` · `CARD_GAP 12` · `CARD_RADIUS 16` · `ROW_MIN_H 56` · `ROW_PAD_H 16` · `TITLE_PAD 26` ·
`BAR_H 52` · `HEADER_BLOCK 76`

### 4.4 必须照抄的 5 处「刻意偏离」

1. **分组标题内边距是 16dp，不是 miuix 的 14dp**
   `Ui.section` 注释：容器 12 + 16 = 28dp，与行标题内容线对齐；原来 14dp（26dp）时"肉眼能看出分组标题比下面行文字略靠左"。
   → 用 miuix `SmallTitle` 会退回 28dp 缩进的旧问题，必须自定义。
2. **开关行只有开关本身可点**，行标题和空白区不触发切换（`Ui.switchRow` 注释强调过）。
   → miuix 的 `SwitchPreference` / `BasicComponent` 默认整行可点，直接用会改行为。
3. **行与行之间不画分隔线**（miuix 与 HyperOS 设置页都没有）。
4. **数值行右侧值限宽 42% 屏宽**（`Ui.valueRow`：`setMaxWidth(screenWidth * 0.42f)`）。
5. **`MiuixSlider` 是修正版**：轨道固定 4dp、圆钮固定 20dp，28dp 只作触摸区高。
   旧实现把 28dp 当轨道厚度导致"比例完全失真"，**不要**换回 miuix 默认样式而不核对。

### 4.5 squircle（最容易漏的样式差异）

`Squircle.java` 是逐行移植 miuix 的 `SquirclePath.kt`：角块 = 半径 × `1.1`，控制柄 = `0.643`，
用两段三次贝塞尔拼超椭圆（曲率连续 G2）。

**Compose 的 `RoundedCornerShape` 是 1/4 圆弧，不是超椭圆** —— 16dp 以上的大圆角（卡片、对话框、按钮）
肉眼可辨。必须移植成 `Shape`：

```kotlin
class SquircleShape(private val radius: Dp) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val r = with(density) { radius.toPx() }
        val tile = min(r * 1.1f, min(size.width, size.height) * 0.5f)
        if (tile <= 0f) return Outline.Rectangle(Rect(Offset.Zero, size))
        val handle = tile * (1f - 0.643f)
        val p = Path().apply {
            moveTo(tile, 0f); lineTo(size.width - tile, 0f)
            cubicTo(size.width - handle, 0f, size.width, handle, size.width, tile)
            lineTo(size.width, size.height - tile)
            cubicTo(size.width, size.height - handle, size.width - handle, size.height, size.width - tile, size.height)
            lineTo(tile, size.height)
            cubicTo(handle, size.height, 0f, size.height - handle, 0f, size.height - tile)
            lineTo(0f, tile)
            cubicTo(0f, handle, handle, 0f, tile, 0f)
            close()
        }
        return Outline.Generic(p)
    }
}
```

### 4.6 文本行高

`Ui.text` 统一 `setIncludeFontPadding(false)`；摘要额外 `setLineSpacing(extra = 2dp, mult = 1f)`，
`infoText` 用 2dp、`block` 用 4dp。
Compose 里 `Text` 必须显式给 `lineHeight` 与 `LineHeightStyle(Trim.None, Top)`，
否则行盒高度会与原版差 1–2dp（多行摘要处累积可见）。

### 4.7 按压反馈（三套并存，别混用）

| 场景 | 原实现 | Compose 做法 |
|---|---|---|
| 可点卡片 | `RippleDrawable(0x0D000000)` + `pressScale 0.965 / 90ms 进 170ms 出` | `Modifier.scale` + `indication` |
| 列表行 / 按钮 | `RippleDrawable` + `tapFeedback`（轻/重两档触感） | 同上 + `Haptics.tick()/click()` |
| 状态卡 | miuix `Card(pressFeedbackType = Tilt)` | 保持 miuix |
| 开关 | 自绘三组弹簧 `(438.6, 0.99)` `(987, 0.7)` `(987, 0.6)` | miuix `Switch`（同源） |

### 4.8 手势契约

- 横滑：`|dx| > touchSlop && |dx| > |dy| * 1.4`，纵向一律放行；
- **边界硬止**，不做橡皮筋（作者明确要求，`moveBy` 里 `coerceIn(0f, last)`）；
- 一次手势只翻一页（对应 `PagerSnapDistance.atMost(1)`，正是 `HorizontalPager` 默认值）；
- 吸附弹簧 `k = 400`、ζ=1.0 = `StiffnessMediumLow` + `DampingRatioNoBouncy`；
- 代码切页 = 初速 0 的临界阻尼弹簧（≈250ms），不是固定时长 tween。

---

## 5. 九个坑与对策

1. **RuntimeShader 崩溃**（已踩过）
   `OverviewPage` 注释：给滚动容器的**直接子 View** 关裁剪会让 Compose 宿主落到软件画布上，
   miuix squircle 的 RuntimeShader 直接抛异常。P1 混合期务必保留这条纪律。

2. **`Creator` 与触摸竞争的消失与新生**
   旧 `MiuixScrollView` 在 `DOWN` 就消费触摸，导致 `PagePager` 收不到横滑 —— 这正是 `HorizontalPager` 能救场的点。
   但反过来：`HorizontalPager` 里的 `LazyColumn` 纵向滚动会与横滑抢手势，需要确认 `Pager` 默认的
   `userScrollEnabled` + `nestedScroll` 组合是否满足 §4.8 的 1.4 倍判据（Compose 用的是 touchSlop + 方向锁，行为接近但不完全相同，需真机验证）。

3. **折叠标题栏的模糊**
   旧实现用 `RenderNode` 录制本页内容 + `RenderEffect.createBlurEffect(18dp)`，
   且必须按 `scrollY` 反向平移（否则录到内容顶部空白）。
   Compose 里用 `rememberGraphicsLayer()` + `graphicsLayer.record { }` + `renderEffect`，
   同样要处理录制坐标系；`preDraw` 的 16ms 节流逻辑也要保留，否则 120Hz 下掉帧。

4. **底栏指示器跟手**
   旧版有 `following` 状态（手势跟手 / 代码切页不跟手）的精细区分，注释里说明过"一帧飞过去、卡三帧、再跳一下"。
   `HorizontalPager` 的 `currentPageOffsetFraction` 在手势与动画期间都会变，需要重新判定何时交给底栏自己的弹簧。

5. **insets**
   顶部只认 `systemBars | displayCutout`（小米 14 上 `mandatorySystemGestures.top` 是 170px ≠ 状态栏 134px，
   取并集会让内容整体下移 12dp）；底部取 `systemBars | displayCutout | systemGestures | mandatorySystemGestures` 并集
   （Android 15+ 手势导航下 `systemBars().bottom` 返回 0）。
   Compose 里用 `WindowInsets.systemBars` 等组合，**这条不能简化**。

6. **状态刷新机制**
   现在是命令式 `refresh()` / `dirty(sw)` / `applyEnabledStates()` —— 设置页 950 行里约 1/3 是这类手工同步。
   Compose 化后改为 `mutableStateOf` + `derivedStateOf`，这部分代码可以直接删除（**这是迁移最大的净收益**）。
   但 `ContentObserver`（监听 `Settings.Global` 真实写入）必须保留：保存走异步广播，App 发完立刻读会读到旧值。

7. **触感**
   `Haptics.get(context).tick()/click()/toggle()/clickPrimary()` 依赖真实 View 的 `performHapticFeedback`。
   Compose 里没有 View 句柄，需要用 `LocalView.current.performHapticFeedback(...)` 包一层，保持同一 flag。

8. **关于页的渐变 / 水印 / 玻璃字**
   `AboutPage` 有 `RadialGradient` + `LinearGradient` 背景、`GlassText`（`textureBlur(DstIn)`）、
   `computeBudget()` / `fillTail()` 的排版预算算法、`AppIcon` 的 Shader。
   这块在 Compose 里可以用 `Canvas` + `Brush` + `Path` 直接重画（`DrawScope` 与 `Canvas` API 几乎一一对应），
   但**不要**用 Compose 的 "gradient 卡片" 之类封装，会破坏现有叠层顺序。建议最后做。

9. **冷启动**
   作者实测：`debug` 1320ms / 首帧 720ms，`fast` 421ms / 188ms（差 2 倍，因为 debuggable 包被 ART 跳过 AOT）。
   全 Compose 化后 dex 会再涨，`fast` 包的首帧预计再 +50~100ms。
   若不可接受，可选：把设置页拆成按需加载的二级 Composable（懒初始化），或保留 `fast` 变体作为唯一分发渠道。

---

## 6. 验收方法

1. **静态对照**：同一台机器、同一亮度、浅/深两套主题，三页各滚到顶/中/底，共 18 张截图，像素 diff（允许 <2% 抗锯齿差异）。
2. **手感对照**：横滑（慢拖/快甩/边界）、折叠标题栏（滚动全程）、开关（三组弹簧）、下拉与数字选择器。
3. **功能回归**：约 60 个配置项的读写、`Settings.Global` 广播、重启作用域、三语切换、探测状态。
4. **构建**：`fast` 变体冷启动 `adb shell am start -W` 对比首帧时间。

---

## 7. 建议的落地顺序（一句话版）

先做**能并排截图比对的地基**（P0，不动现有代码），再按 **关于 → 概览 → 设置** 单页替换（P1，混合期可回滚），
最后一次性换掉外壳与分页（P2，删掉 1200 行手写物理动画），收尾清理（P3/P4）。
