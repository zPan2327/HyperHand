# 阶段 1 · 源码审计（HyperHand UI 迁移）

> 审计基线：3.4.8 / versionCode 30408，对应 GitHub `main` 最新提交 `f225c0f Release 3.4.8`（2026-11-29）。
> 全部结论来自**实际源码阅读**，不以 README 或历史文档为据。凡与 README 不一致处，以源码为准并单独标注。

---

## 1. 页面清单与真实实现方式

| # | 页面 / 组件 | 文件 | 行数 | 实现方式 | 证据 |
|---|---|---|---|---|---|
| 1 | 应用外壳（三页 + 折叠标题栏 + 悬浮底栏） | `module/.../MainActivity.java` | 1272 | **原生 View**（`FrameLayout` + `ComponentActivity.setContentView`） | `setContentView(buildShell())` :185 |
| 2 | 概览页 | `module/.../OverviewPage.java` | 257 | **原生 View**（`LinearLayout` / `FrameLayout` / `TextView`） | `Ui.page()` + `page.column.addView` |
| 2a | └ 状态卡（模块已激活） | `glass/.../dialogs/StatusCardHost.kt` | ~150 | **Compose**（`AbstractComposeView` 桥 + miuix `Card` Tilt） | `OverviewPage.statusCard()` 里 `new StatusCardHost(c)` |
| 3 | 设置页 | `module/.../SettingsPage.java` | 950 | **原生 View**，约 60 个配置项 | `page.add(Ui.section(...))` |
| 3a | └ 下拉选择浮层 | `glass/.../dialogs/MiuixDropdownHost.kt` | — | **Compose** 桥（miuix `OverlayDropdownPopup`） | `Ui.choiceDropdown` → `MainActivity.showDropdown` |
| 3b | └ 数值滚轮选择 | `glass/.../dialogs/MiuixNumberPickerHost.kt` | — | **Compose** 桥（miuix `OverlayDialog` + 自复制 `LocalNumberPicker`） | `Ui.numericPicker` → `showNumberPicker` |
| 3c | └ 重启作用域对话框 | `glass/.../dialogs/RestartScopeDialogHost.kt` | — | **Compose** 桥（miuix `OverlayDialog`） | `dialogHost.show(...)` |
| 3d | └ 长文本信息框 | `glass/.../dialogs/InfoDialogHost.kt` | — | **Compose** 桥 | `Ui.infoDialog` → `showInfoDialog` |
| 4 | 关于页 | `module/.../AboutPage.java` | 858 | **原生 View** + 自绘渐变/玻璃字/水印 | `AboutPage.Root extends FrameLayout` :89 |
| 5 | 折叠标题栏（每页一条） | `module/.../TopBar.java` | 381 | **原生 View 自绘**（`Canvas` + `RenderNode`/`RenderEffect` 模糊） | `canvas.drawRenderNode(blurNode)` :288 |
| 6 | 横滑分页 | `module/.../PagePager.java` | 525 | **原生 ViewGroup 自写**（临界阻尼弹簧） | `computeScroll()` :436 |
| 7 | 悬浮液态玻璃底栏 | `glass/.../glass/HyperGlassBarView.kt` | ~250 | **Compose** 内容 + `AbstractComposeView` 桥 | `class HyperGlassBarView : AbstractComposeView` :40 |
| 7a | └ 玻璃渲染本体 | `glass/.../liquidglass/*.kt`（8 个文件） | ~1700 | **Compose + AGSL**（已成熟，勿重写） | `IosLiquidGlassNavigationBar`（internal） |
| 7b | └ 普通 View 采样器 | `glass/.../glass/ViewBackdrop.kt` | 172 | **Compose `Backdrop` 接口的自定义实现**（把 View 渲染进位图） | `class ViewBackdrop : Backdrop` :35 |
| 8 | 关于页「引用」二级页 | `glass/.../credits/CreditsActivity.kt` | — | **纯 Compose**（`setContent`） | — |
| 9 | 按键映射首页 | `glass/.../smartkey/SmartKeyActivity.kt` | — | **纯 Compose + Miuix** | 继承 `SkActivity` |
| 10 | 规则状态页 | `glass/.../smartkey/SkStatusActivity.kt` | — | **纯 Compose + Miuix** | 同上 |
| 11 | 规则编辑页 | `glass/.../smartkey/SkEditRuleActivity.kt` | 224 | **纯 Compose + Miuix** | 同上 |
| 12 | 应用选择器 | `glass/.../smartkey/SkAppPickerActivity.kt` | — | **纯 Compose + Miuix** | 同上 |
| 13 | 条件选择器 | `glass/.../smartkey/SkConditionPickerActivity.kt` | — | **纯 Compose + Miuix** | 同上 |
| 14 | 按键自检（无界面） | `module/.../smartkey/SkSelfTestActivity.java` | — | 无 UI，只打 logcat | `finish()` 立即结束 |

**结论（与 README 的差异）**

README 写的是「设置页与主页是原生 View，智能按键映射的各页面用 Compose + Miuix，两者都通过原生 Activity 承载」—— 这条**准确但不完整**：它没提**液态玻璃底栏本身已经是 Compose**，也没提 5 个 `*Host.kt` 桥接层和状态卡已经是 Compose。
即：项目现状是 **「Compose 岛 + 原生 View 主体」**，而不是「原生项目」或「Compose 项目」。
`SkActivity` 的注释说明按键映射各页被刻意做成**独立 Activity**，为的是拿到系统窗口转场动画 —— 这个结构在迁移后必须保留，不要合并成单 Activity 内的 NavHost（会丢掉逐帧一致的转场）。

---

## 2. 已有 Compose 组件清单（可直接复用）

| 组件 | 位置 | 复用方式 |
|---|---|---|
| 液态玻璃底栏 | `liquidglass/LiquidGlassNavigationBar.kt` 的 `IosLiquidGlassNavigationBar`（internal） | 提升可见性 → 直接 Composable 调用，去掉 `HyperGlassBarView` 桥 |
| 透镜/折射/色散 | `liquidglass/Lens.kt`、`Vibrancy.kt`、`InnerShadow.kt`、`InteractiveHighlight.kt` | **原样保留**，不改一行 |
| 阻尼拖拽动画 | `liquidglass/DampedDragAnimation.kt` | 原样保留 |
| Backdrop 合成 | `liquidglass/CombinedBackdrop.kt` | 原样保留 |
| 玻璃栏 View 桥 | `glass/HyperGlassBarView.kt` | 迁移后删除（其 API 语义平移到 Composable 参数） |
| Compose `Backdrop` 采样（普通 View） | `glass/ViewBackdrop.kt` | 全 Compose 后由 miuix `LayerBackdrop` 取代（见 §5） |
| 按键映射 UI 组件 | `smartkey/ui/SkRows.kt`(705)、`UiHelpers.kt`(323)、`SkHaptics.kt`、`ConditionPicker.kt` | **直接复用**：`SkSectionTitle`、`SkRows` 已是 miuix 规范的通用行组件 |
| 按键映射页面 | `smartkey/ui/HomeScreen.kt`(378)、`EditRuleScreen.kt`(396)、`AppPickerScreen.kt`(338)、`StatusScreen.kt` | **不改**，只调整入口（见 §7） |
| 按键映射数据层 | `smartkey/data/RuleRepository.kt`(245)、`AppCatalog.kt`(296)、`RuleModel.kt`、`ModuleStatus.kt` | **不改**，作为现有 Repository 直接给 ViewModel 用 |
| 触感宿主 | `SkHaptics.kt`（`ProvideSkHaptics` / `rememberSkHaptics`） | 扩展到全局，替代 `Ui.ctxHaptic` |
| Miuix 主题用法范式 | `SkActivity.kt` 的 `setContent { MiuixTheme(...) }` | 作为统一 Theme 的参照写法 |

---

## 3. 需要迁移的 Java View 与 XML

### 3.1 需要重写的 View 类（UI 层，共 ~5000 行）

| 文件 | 行数 | 处置 |
|---|---|---|
| `MainActivity.java` | 1272 | 拆为 `MainActivity.kt`（壳）+ `ShellScreen.kt`（pager/topbar/nav）+ `MainViewModel.kt` |
| `Ui.java` | 1062 | 拆为 `component/*.kt`，删除 |
| `SettingsPage.java` | 950 | → `SettingsScreen.kt` |
| `AboutPage.java` | 858 | → `AboutScreen.kt`（渐变/水印/玻璃字用 `Canvas` + `Brush` 重画） |
| `PagePager.java` | 525 | → `HorizontalPager`，删除 |
| `MiuixScrollView.java` | 546 | → `overScrollVertical()` / Compose 默认 overscroll，删除 |
| `GlassBar.java` | 478 | **已废弃**（`MainActivity` 用的是 `HyperGlassBarView`），直接删除 |
| `MiuixBg.java` / `MiuixCheckbox.java` / `MiuixSlider.java` | 427 / — / — | 删除，改用 miuix 组件或自绘 Composable |
| `MiuixDialog.java` | — | 删除，改用 miuix `OverlayDialog` |
| `TopBar.java` | 381 | → `CollapsingTopBar.kt`（`graphicsLayer` + `renderEffect`） |
| `Theme.java` | 334 | → `HyperTheme.kt`（**色值运行时读 `Theme.colors()`**，见 §6 注） |
| `Squircle.java` | 180 | → `SquircleShape.kt`（1:1 移植） |
| `Icons.java` | 315 | → `HyperIcons.kt`（读 `Icons.PATHS` 转 `ImageVector`） |
| `OverviewPage.java` | 257 | → `OverviewScreen.kt` |
| `PageHost.java` | ~60 | 内联（Compose 里页与顶栏同属一个 `Box`） |

### 3.2 XML

**没有任何 layout XML**。`res/` 下只有：

```
module: drawable/ic_launcher_bg.xml, drawable/ic_launcher_fg.xml,
        mipmap-anydpi-v26/ic_launcher.xml, ic_launcher_round.xml,
        values/strings.xml, values-en/, values-b+zh+Hant/
glass:  values/strings.xml, values-en/, values-b+zh+Hant/
```

`Ui.java` 注释亦确认「构建链只要 javac + aapt2，没有 AndroidX / Compose」。
→ **迁移不涉及任何 layout XML 改造**，只需把 `values*/strings.xml` 继续用 `stringResource` 读取（三语已齐备）。

---

## 4. `glass` 模块改造方案

### 4.1 底栏：桥 → Composable

现状：`HyperGlassBarView : AbstractComposeView` 把 `IosLiquidGlassNavigationBar` 包成一个 View，
`MainActivity` 用 `FrameLayout.LayoutParams` 摆它，并通过 7 个 setter 驱动（`select` / `setPagePosition` /
`setSelectedImmediate` / `setBottomRoom` / `setAccentColor` / `setDarkMode` / `setBackdropSource`）。

改造：
1. `IosLiquidGlassNavigationBar` 由 `internal` 提升为 module 内可见（或加一个 `HyperGlassNavBar` 公开包装）；
2. 7 个 setter 全部变成 Composable **参数**：
   `items` / `selectedIndex` / `onItemClick` / `position`（跟手）/ `bottomPadding`（`bottomRoom`）/ `accent` / `isDark` / `backdrop`；
3. 删除 `HyperGlassBarView.kt`；
4. `onContentScrolled()` 这条「强制重画」信号在 Compose 里自然消失 —— 底栏与内容在同一棵树上，
   内容变化会正常触发 draw 阶段（原实现是因为宿主 `invalidate()` 外层 View、Compose 那张
   `AndroidComposeView` 仍是脏的干净状态，才需要手动踢一脚）。

**风险**：`LiquidGlassNavigationBar.kt` 里对 `bottomPadding` / 重画信号的注释都提到「嵌入普通 View 时」的特殊处理。
改纯 Compose 后这些分支应取「Compose 原生」那一侧，但**必须逐条核对**，不能直接把 View 侧参数硬套。

### 4.2 Backdrop：`ViewBackdrop` → `LayerBackdrop`

现状：`ViewBackdrop : Backdrop`，用 `source.draw(softwareCanvas)` 把普通 View 渲染进复用位图，
再用 `drawImage` 贴到正确偏移。为了不卡，做了 3 层优化（只抓玻璃层而非整屏、同帧多请求共用位图、
`Choreographer` 下一帧失效），并且踩满了坐标坑（padding translate 方向、downscale 换算、越界透明→黑）。

全 Compose 后：页面内容本身就是 Compose 图层，可以直接用 miuix 的 `LayerBackdrop`
（`graphicsLayer.record { }` 录制），**真实采样内容、无需位图中转、无 Choreographer 失效**。

**API 已确认存在**（`javap` 反查 `miuix-blur-android:0.9.4-rc01` 的 `classes.jar`）：

```kotlin
val backdrop = rememberLayerBackdrop()   // top.yukonga.miuix.kmp.blur，录制 Compose 图层
Modifier.layerBackdrop(backdrop)         // 挂在被采样的内容上，内容即被录进 graphicsLayer
Modifier.drawBackdrop(backdrop, …)       // 画玻璃；IosLiquidGlassNavigationBar 内部已调用
```

`LayerBackdrop : Backdrop`，构造为 `(GraphicsLayer, onDraw: ContentDrawScope.() -> Unit)`，
`isCoordinatesDependent = true` —— **与 `ViewBackdrop` 实现同一个接口、同一套坐标语义**，
所以底栏那一侧（`IosLiquidGlassNavigationBar`、`Lens`、`Vibrancy`…）**一行都不用改**，
只把 `backdrop` 实例换掉。

**但这一步必须按以下顺序验证，不能想当然替换**：
1. 先做最小 demo：一屏可滚动列表 + 玻璃胶囊，确认 `LayerBackdrop` 的采样坐标语义
   （`downscaleFactor`、effects padding、`recordBackdrop` 前的 translate）与 `ViewBackdrop` 的推导一致；
2. 复测三个已修复的真机问题：**拖动放大时选中项上下冒黑弧线**（`fallbackColor` 铺底那条注释）、
   **玻璃里出现头顶那行文字的折射**（坐标整体偏一个 padding）、**滚动时玻璃停在上一帧**；
3. 只有三项都通过才删除 `ViewBackdrop.kt`。

**红线**：绝不允许用「静态模糊位图」或「半透明蒙层」代替采样 —— 折射与色散必须来自真实内容。

### 4.3 硬约束（实测）：采样方式必须与页面技术栈配套

四种组合全部试过，只有两种能跑：

| 组合 | 结果 |
|---|---|
| View 页面 + `ViewBackdrop` | ✅ 现状（3.4.8） |
| **Compose 页面 + `ViewBackdrop`** | ❌ **崩溃**：`Software rendering doesn't support RuntimeShader`。`ViewBackdrop` 用 `contentHost.draw(softwareCanvas)` 把整页画进软件位图，页面里的 Compose `GraphicsLayer` / miuix RuntimeShader 在软件画布上直接抛异常（`HighlightDrawingKt.drawHighlight`） |
| Compose 页面 + `LayerBackdrop` | ✅ 玻璃验证页 / 新入口 |
| **Compose 外壳 + `AndroidView` 包旧 View + `LayerBackdrop`** | ❌ **采样不到**：胶囊正后方放一块 300×96dp 的粉色原生 `TextView`，玻璃里完全映不出粉色（映的还是 Compose 内容的模糊）。`layerBackdrop` 只录 Compose 绘制内容，`AndroidView` 的 `View.draw` 不进图层 |

**结论：迁移必须「整套替换」，不能新旧混在同一棵树里。**

因此落地方式改为：**新入口 `HyperHandActivity`（全 Compose）与旧 `MainActivity`（全 View）并存**，
各自自洽、各自可跑；新入口逐页补齐后，再把 manifest 的 LAUNCHER 切过去、删掉旧入口。

这也解释了项目原作者为什么一直没动这三个页面 —— 不是没时间，是这个组合在技术上不成立。

### 4.4 无需改动

`Lens` / `Vibrancy` / `InnerShadow` / `InteractiveHighlight` / `DampedDragAnimation` / `CombinedBackdrop` /
`smartkey/*` / `credits/*` 全部原样保留。

---

## 5. Gradle 依赖改造方案

### 5.1 现状

| 项 | 值 | 处置 |
|---|---|---|
| Gradle | 9.7.1（wrapper） | **不动** |
| AGP | 9.4.1 | **不动** |
| Kotlin | 2.4.21（由 compose plugin 版本推断） | **不动** |
| Compose Compiler | `org.jetbrains.kotlin.plugin.compose` 2.4.21 | `:module` 新增应用（已做） |
| Miuix | `top.yukonga.miuix.kmp:*:0.9.4-rc01`（ui / preference / blur / icons） | **不升级** |
| compose-bom | `2026.09.00` | 不动 |
| `:module` → `:glass` | `implementation(project(":glass"))` | 不动 |
| libxposed | `compileOnly(files("libs/api-102.jar"))` | **不动**（不得进 dex） |
| lifecycle | 传递依赖已含 `lifecycle-viewmodel` / `runtime-compose`（缓存内可见） | **不新增依赖**，ViewModel 用 `ViewModelProvider` 手动取 |

### 5.2 关键发现：AGP 9 内置 Kotlin 编译

`:glass` 的 `plugins {}` 里**并没有** `org.jetbrains.kotlin.android`，却编译 Kotlin 源码 ——
说明 AGP 9.4.1 走的是内置 Kotlin 编译（built-in Kotlin）。
因此 `:module` 只需两处改动（已落地并验证通过）：

```kotlin
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
}
android {
    buildFeatures { compose = true }
}
```

**不要**再加 `org.jetbrains.kotlin.android`，会与内置 Kotlin 冲突。

### 5.3 必须守住的不变量

`applicationId` / `namespace` / `minSdk 33` / `targetSdk 36` / `versionCode` 推导规则 /
`module/signing/hyperhand.keystore` 签名 / `META-INF/xposed/*` / `isMinifyEnabled = false` /
`assembleHyperHand` 产物路径 `module/out/HyperHand.apk` —— **全部不改**。

---

## 6. 迁移风险与回滚

| # | 风险 | 影响 | 对策 |
|---|---|---|---|
| 1 | `RuntimeShader` 软件画布崩溃 | miuix squircle / 玻璃着色器抛异常 → 界面崩 | 保留原纪律：**不给滚动容器的直接子 View 关裁剪**（`OverviewPage` 注释记录过） |
| 2 | 手绘「刻意偏离」被顺手改掉 | 样式肉眼可辨地变 | 迁移清单里固定 5 条偏离（§7.3），逐条核对 |
| 3 | squircle 被换成 `RoundedCornerShape` | 16dp 以上圆角轮廓变硬 | `SquircleShape` 已按 `1.1 / 0.643` 移植，禁止替换 |
| 4 | 顶栏模糊录错坐标系 | 模糊层整块透明或偏移 | `TopBar` 里按 `scrollY` 反向平移那段必须原样搬 |
| 5 | 横滑与纵向滚动抢手势 | 滚不动 / 翻错页 | P2 用 `HorizontalPager` 后重测 1.4 倍方向判据；`PagePager` 注释里有完整的踩坑史 |
| 6 | 底栏指示器「一帧飞过去卡三帧」 | 切页观感劣化 | 保留 `following` 语义：手势跟手、代码切页交给底栏自己的弹簧 |
| 7 | insets 顶部取并集 | 内容整体下移 12dp | 顶部只认 `systemBars｜displayCutout`；底部取四个并集 |
| 8 | 冷启动变慢 | `fast` 首帧 188ms → 预计 +50~100ms | 按需懒初始化；保留 `fast` 变体为分发渠道 |
| 9 | 状态与真实配置不同步 | 开关显示与实际不符 | 必须保留 `ContentObserver` 盯 `Settings.Global` 真实写入（保存走异步广播，读回是旧值） |
| 10 | 迁移中途无法真机对照 | 样式跑偏无法发现 | 每阶段保留 `ComposePreviewActivity` 对照页 + Git 回滚点 |

**回滚方案**：每阶段一个 Git 提交；`module/build.gradle.kts` 的两行插件是唯一构建改动，
删掉即回到「原生 UI + Compose 桥」的 3.4.8 状态；新增 Kotlin 文件全部在
`module/src/main/kotlin/` 下，删除目录即可完全恢复。

---

## 7. 与规格的两处偏差（已确认，非遗漏）

### 7.1 色值不在 Kotlin 里重抄

`HyperTheme.kt` 的 `hyperColors(context)` **直接读 `Theme.colors(context)`** 的字段，不在 Kotlin 里写死十六进制。
理由：迁移期两套界面并存，颜色只能有一个真源；否则 `Theme.java` 改一处、Kotlin 没改，就会出现两套样式。
Java 侧删除后，把 `hyperColors()` 内部换成常量即可，其余代码零改动。

### 7.2 保留 5 条「刻意偏离 miuix」的行为

迁移时**不得**「顺手改正」：

1. 分组标题内边距 **16dp**（miuix 是 14dp）—— 保证内容线在 28dp；
2. 开关行**只有开关可点**，行标题与空白区不触发（miuix `SwitchPreference` 整行可点）；
3. 行与行之间**不画分隔线**；
4. 数值行右侧值**限宽 42% 屏宽**；
5. `MiuixSlider` 是**修正版**：轨道 4dp / 圆钮 20dp，28dp 只作触摸区（旧实现把 28 当轨道厚度，比例失真）。

## 8. 阶段划分（按规格）

| 阶段 | 内容 | 状态 |
|---|---|---|
| 1 | 源码审计（本文档） | **已完成** |
| 2 | 基础架构：Compose 编译环境、统一 Theme、组件层、底栏 Composable 化、ViewModel | **已完成** |
| 3 | 页面迁移：概览 → 设置 → 关于（每页构建 + 真机验证） | **已完成**（三页齐） |
| 4 | 清理：删 Java View / XML / 桥接层 | 未开始 |
| 5 | 回归：功能 + 手感 + 主题 + 构建 + 覆盖安装 | 未开始 |

阶段 2 已落地（构建验证通过）：

- `module/build.gradle.kts`：+ compose 插件 + `buildFeatures.compose`；
- `HyperTheme.kt`：`HyperColors` / `HyperDimens` / `HyperText` / `HyperLineHeight` / `SquircleShape` / `HyperTheme`（内套 `MiuixTheme`）；
- `HyperIcons.kt`：`ImageVector` 桥（读 `Icons.PATHS`）；
- `HyperComponents.kt`：Card / SectionTitle / CardSection / RowShell / TwoLine / Switch（自绘三组 miuix 弹簧）/ SwitchRow / ValueRow / ChoiceRow / NavRow / InfoText / Block / HintBlock / 按钮 / Page / `hyperPressable`；
- `HyperPreviewActivity.kt`：样式对照页（迁移期专用，阶段 4 删除）。

## 9. 已修复的问题（迁移过程中发现）

| # | 现象 | 根因 | 修法 |
|---|---|---|---|
| 1 | Compose 图标只有方块底、里面空白 | `Icons.PATHS` 这批 Material Symbols 路径是 **SVG 坐标系（y ∈ [-960, 0]）**，原生 `Icons.draw()` 里有一句 `canvas.translate(0f, VB)` 把路径挪到 `0..960`；`ImageVector` 不做这一步 | `ImageVector.Builder.group(translationY = 960f) { addPath(...) }`。`ArrowUpDown` 是正向 0..16，**不能**一起加 |
| 2 | 状态卡右下角手形图标被切成直角 | miuix `Card` 会把内容裁在自己的圆角边界内；原设计是 96dp 图标向右下各溢出 22/24dp（`rightMargin = -22dp`） | 图标画到 `Card` **外面**（同一个 `Box` 的兄弟节点）。代价：Tilt 按压缩放时图标不跟着倾斜 |
| 3 | 新入口统计卡显示「已禁用」，旧版是「已启用」 | `OverviewViewModel` 的默认状态是 `enabled=false`，而新入口创建 VM 后从没推过配置 | `HyperHandActivity.pushState()` 读 `Cfg` + 心跳算状态，并注册 `ContentObserver` 盯 `Settings.Global` 真实写入 |

---

---

## 10. 待补清单（新入口 `HyperHandActivity` 与旧入口的差距）

按影响从大到小排列。这些都是**已确认存在**的差异，不是推测：

| # | 缺口 | 现状 | 补齐方式 |
|---|---|---|---|
| 1 | ~~**重启作用域**~~ | ✅ **已补齐**（`RootShell` + 确认框 + 后台执行 + reload 兜底）；单作用域下拉（system_server 单独）仍未搬 | 剩余：`restartScopeNow()` 的三选一入口 |
| 2 | **顶栏条体模糊** | 只有 90% 不透明底色，缺那层 18dp 高斯 | 用同一个 `layerBackdrop` 或 `Modifier.blur` 补（原版 `RenderNode` + `RenderEffect`） |
| 3 | ~~**关于页 hero 玻璃透色**~~ | ✅ **已做（取色版）**：每 120ms 用同一套算法在 CPU 上算 hero 背后的颜色，字标/图标跟随。**仍差的**：原版是把背景**录下来模糊**当纹理填充，这里是纯色，没有那层模糊纹理 | 若要真纹理：`rememberGraphicsLayer().record{}` + `BlendMode.DstIn` 字形蒙版 |
| 4 | ~~**关于页背景 AGSL**~~ | ✅ **已做**：`MiuixBg.FRAG` 逐字搬进 `OS3_FRAG`，uniform 全对齐（uRadius=1 / uNoiseScale=1.5 / saturate 0.2/0.17 / light 0.1/0），`RuntimeShader` + `nativeCanvas` 直接画；fallback 保留 | — |
| 5 | **关于页隐藏调试页** | logo 连点 5 次的入口未接 | 端口 `showDebugPage()`（调试开关 / 运行状态 / 最近手势 / 快速操作） |
| 6 | ~~**概览页右上角重启按钮**~~ | ✅ **已补齐**（与设置页共用 `RestartAction.kt`） | — |
| 7 | **`HyperPreviewActivity` / `GlassPreviewActivity`** | 迁移期专用的对照页 | 阶段 4 删除 |
| 8 | **旧入口 `MainActivity` 全套** | 仍可运行、功能完整 | 阶段 4：补齐 1-2 项后，把 manifest 的 LAUNCHER 切到新入口，删除旧入口与其 View/桥接层 |

**当前可用状态**：新入口三页（概览 / 设置 / 关于）已全部 Compose 化，玻璃底栏真实采样，
横滑与折叠标题栏正常；旧入口保留完整功能作为兜底。两者签名一致，可共存安装。

---

## 11. 真机排查记录（2026-11-30）

用 `adb shell input` + `uiautomator dump` + `screenrecord` 抽帧在 Xiaomi 14 / HyperOS 3 上自查，结论如下。

### 11.1 底栏指示器不跟手（根因）

`pagerState.interactionSource.collectIsDraggedAsState()` 在 Pager 拖动时**恒为 false**
（`input motionevent` 分段按住截图：手指从 950 拖到 350，指示器整段钉在「概览」，
松手后才跳到目标）。因此 `position` 恒为 null，底栏永远走自己的弹簧。

改为 `pagerState.isScrollInProgress` + `currentPage + currentPageOffsetFraction` 后，
拖动过程中指示器连续跟随（同一组截图复测通过）。

### 11.2 设置页「有时点不动」（根因）

`HyperSwitch` 的可点区域 = **49×28dp 的开关本身**，行标题/摘要/空白区都不响应。
真机上手指落在行体上是常态，表现就是「点了没反应」。
（`uiautomator` 里这些行的 clickable 节点只有 147×84px 的开关，实测点击行标题后
`oh_tuner_blur_bg` 由 0 变 1，点击开关只切换一次 —— 说明事件没有被重复消费。）

现在 `HyperSwitchRow` 整行可点（与 miuix `SwitchPreference` 一致），开关自身仍保留
按压动画；两者不会重复触发（`detectTapGestures` 会消费 down）。

### 11.3 底栏底部让位

`IosLiquidGlassNavigationBar` 内部有 `if (navBottom != 0.dp) 8.dp + navBottom else 36.dp`
这条分支：insets 尚未到达时取 36dp，到达后换成 8dp + inset，条体位置会跳一次。
宿主改为显式传 `bottomPadding = max(bottomInset, 28dp) + 8dp`，消除该分支。

---

## 12. 对齐 SonyPods（2026-11-30 下午）

### 12.1 概览页 = HomePage.kt

`LazyColumn(12dp, spacedBy 12dp)` + `StatusGrid` + `SmallTitle` + `InfoCard`；
状态卡 136dp 图标 / offset(34,38) / 20sp SemiBold；统计卡 `Card(onClick)` + Tilt；
系统信息用 `MiuixTheme.textStyles.headline1/body2`。三态配色照抄 SonyPods。

### 12.2 关于页 = AboutPage.kt

`LazyColumn` + `LOGO_SPACER_KEY` 占位 + `Spacer(fillParentMaxHeight)` 锚定首屏底部；
hero 顶距 `contentTop + 40 + 52`、占位 `heroHeight + 52 + 40 + 126`（`onSizeChanged` 实测）；
`scrollProgress` 由占位 item 滚出比例驱动；`DeveloperCard` 18/14 内边距、56dp 头像、
19sp SemiBold、32sp 的 `›`；项目卡改成 `ArrowPreference`。

### 12.3 设置页行组件全部 miuix

| 原来（自绘） | 现在（miuix） |
|---|---|
| `HyperSwitchRow` → `HyperSwitch` + 行 clickable | `SwitchPreference` |
| `HyperDropdownRow` → `OverlayDropdownPopup` 手拼 | `OverlayDropdownPreference` |
| `HyperValueRow` | `BasicComponent` + `endActions` |
| `HyperNavRow` | `ArrowPreference` |
| `HyperSectionTitle` | `SmallTitle(textColor = onSurfaceVariantSummary)` |

### 12.4 顶栏

`Scaffold + SmallTopAppBar`；概览/设置 `titleAlwaysVisible = true`（页面内不再有大标题），
关于页标题随滚动淡入（hero 承担名称）。与 SonyPods 的 `AboutPage` 一致。

### 12.5 仍未复现：底栏漂移

模拟器 Pixel_4_API_35 上测：
- 反复点三个 tab 各 3 轮：tab 节点 y 恒为 2382..2550，零变化；
- 同一 tab 连点 5 次、来回复位 3 轮、滚动上下：底栏区域像素差 **0**；
- `motionevent` 按住横滑：指示块连续跟随，胶囊几何不变。

需要一条录像或更具体的现象描述才能定位。

---

## 13. 对话框官方化 + 底栏去掉外部驱动（2026-11-30 傍晚）

### 13.1 为什么之前"像手绘"

旧 `SettingsPage` / `RestartAction` 里的对话框与滚轮，是原作者按 miuix 规格**手写**的
（`MiuixDialog` + `LocalNumberPicker` + 自绘按钮），我迁移时按「样式守恒」原样搬了，
所以看起来是"仿 miuix"而不是 miuix。

现在全部换成官方组件：

| 位置 | 原来 | 现在 |
|---|---|---|
| 重启作用域确认 | `Dialog` + 自绘卡片 + `HyperPrimaryButton` | `WindowDialog` + `TextButton` |
| 数值选择 | `Dialog` + `LocalNumberPicker` | `WindowDialog` + `NumberPicker` + `TextButton` |

**为什么用 `WindowDialog` 而不是 `OverlayDialog`**：`OverlayDialog` 画在同一窗口内，
会被液态底栏盖住（实测按钮文字被胶囊遮住）；`WindowDialog` 是独立窗口，层级正确。

### 13.2 底栏"乱跳"的根因

本项目的 `LiquidGlassNavigationBar` 是从 Kyant0/AndroidLiquidGlass 的
`LiquidBottomTabs` 改的，但多了一个 **`position: Float?` 外部驱动通道**
（View 时代 `setPagePosition` 的遗留）。宿主每帧 `snapToValue(hostPosition)`，
pager 停下后又 `animateToValue(selectedIndex)` —— 两套驱动抢同一只 `Animatable`，
表现就是胶囊乱跳。

上游组件**没有**这个入口：只有 `selectedIndex` 入参 + `onTabSelected` 回调，
位置动画全部内部完成。本轮把 `position` 从组件、包装层、宿主三处删干净，
恢复成上游契约。复测：来回滑 3 轮后底栏区域像素零差异。

## 14. manager.apk / SonyPods 反编译实证（2026-12-01）

用户反馈「顶栏不像、底栏仍抽搐」后，对 LSPosed manager.apk（2.2.2/7954）做 jadx
反编译，并对照 SonyPods 源码，拿到了两条硬结论：

### 14.1 顶栏模糊 = 均匀 textureBlur 25dp + surface@0.8（不是渐进！）

链路：`y.java`（SmallTopAppBar 组合，标题淡入 `(t-0.35)/0.65`）→ `aq3.f`（模糊开关，
关=纯色 surface、开=Transparent）→ `vh2.J` → miuix `textureBlur`：

| 参数 | 反编译值 | 之前错误值 |
|---|---|---|
| 模糊 | textureBlur **均匀 25dp**（`rg2.J(f,0,150)` 夹取；dp×density） | progressiveBlur(64dp, 32dp, Top) |
| 混合层 | `BlendColorEntry(surface @ 0.8, SrcOver)`（mode=3 即 SrcOver） | 条体色 bg×0.52 |
| 噪点 | 0.0045（= BlurDefaults.NoiseCoefficient，同默认） | — |
| shape | RectangleShape（`ks(3).toString() == "RectangleShape"`） | 同 |
| 条体底色 | 模糊开启时 **Color.Transparent**（`st.g = Color(0)`） | bg×0.52 |

全 apk 无 `ProgressiveBlur`/`startFraction` 符号（toString 字符串会保留，可搜证）——
之前「上糊下清渐进」的配方是想当然，所以一直不像。

### 14.2 底栏 DampedDragAnimation（`j30.java`）与 SonyPods 逐值一致

弹簧：value spring(1,1000)、velocity spring(0.5,300)、press spring(1,1000)、
scaleX spring(0.6,250)、scaleY spring(0.7,250)；pressedScale = 78/56 = 1.3928572。
原语只有 `press()/release()/updateValue()`，**没有 externalValue/snapToValue 外部通道**。
高光 `vk`（BloomStroke）参数与 SonyPods `iosIndicatorSpecular` 完全相同。

结论：本项目此前的「帧轮询 position + isHeadingTo + selfGesturing + redrawSignal」
都是偏离参考的自创驱动，是抽搐根源。本轮全部删除，恢复 SonyPods 原版：
`selectedIndex`（宿主传 pager.settledPage）→ `LaunchedEffect` 一次性 `animateToValue`。

## 15. 四项回归修复（2026-12-01 下午）

1. **顶栏玻璃下的大标题"散射"**：实测灰块=大标题的模糊残影（25dp 均匀模糊 + surface@0.8
   把大块深色文字糊成灰板）。修复：`HyperPageHeading` 随 collapse **快速淡出**
   （alpha = 1-4t，约 13dp 滚动内归零，赶在触到玻璃前消失），由条体标题接力。
2. **概览页布局**：删"系统信息"分组标题；LazyColumn contentPadding 12→26dp，
   标题 startInset=0 —— 卡片边距与标题文字列对齐。
3. **底栏慢半拍**：新增 `position`（pager 连续位置）逐帧 `updateValue` 泵送 ——
   与手指拖拽同一原语，弹簧追目标的微滞后即阻尼跟手。selfGesturing/handoffPending
   保证同一时刻单一驱动（松手后等 pager 追上再接管，交接不反拉）。
4. **重启对话框不弹**：`OverlayDialog` 的宿主由 miuix Scaffold 提供（LocalDialogStates），
   对话框挂在 Activity 层、Scaffold 之外 → 注册进空宿主、永不渲染。改 `WindowDialog`
   （独立窗口，与设置页数字选择器同款），内容布局仍是 SonyPods 1:1。

## 16. 滑动手感：手势仲裁 + 逐层定位（2026-12-01 晚）

用户反馈「上下滚动和左右切页容易冲突，没有 LSP 的手感」。本轮把「手感」拆成三个
可量化指标（帧时间分布 / 翻页阈值 / 跟手比例）逐一实测，结论如下。

### 16.1 不是灵敏度，是方向仲裁

- 翻页阈值：LSP 与 HyperHand 完全一致（200px 不翻、300px 起翻）；
- 慢速拖动跟手：两边都是每帧 -50px 的 1:1；
- 真实差异：Compose 的 `scrollable` 在**首次超过 touch slop 的方向**上锁定、之后不再改判，
  斜滑时谁先摸到 slop 谁赢 → 想上下滚却横移一下，或想切页列表先滚一段。

LSPosed manager.apk 反编译 `kd2`/`od2`（`PagerSwipeElement`）证实它的做法是**每帧比较
`abs(dx) > abs(dy)`，水平严格占优才接管并 consume**。

修复（`HyperHandActivity.HyperPager`）：`userScrollEnabled = false`，自己用
`awaitPointerEvent` 做仲裁 —— 水平占优才建 `state.scroll { }` 会话逐帧 `scrollBy`，
垂直占优立刻退出、pager 全程不动。松手按手势起始页 ± 1 吸附（`PagerSnapDistance.atMost(1)`
同语义），快速轻扫按速度补一页。

### 16.2 帧时间：玻璃层的真实成本（A/B 实测，120Hz 屏）

| 配置 | 横滑 50th | 90th | 99th |
|---|---|---|---|
| 全开（改前） | 8ms | 19ms | 22ms |
| 关液态底栏 | 5ms | 15ms | 16ms |
| 关顶栏模糊 | 7ms | 15ms | 17ms |
| 两者都关 | 5ms | 6ms | 8ms |
| LSPosed 同场景 | 8ms | 9ms | 11ms |

结论：底栏液态玻璃 ≈4ms、顶栏+页面背板录制 ≈9ms。已落地的两项优化：
- 顶栏模糊 `downscaleFactor = 2`（25dp 大模糊看不出差别，模糊/混合像素量 1/4）；
- 设置页 `Column + verticalScroll` → `LazyColumn`（前者测量拿到无限高度约束，节点尺寸
  = 内容总高度，`layerBackdrop` 会把整个节点录进 GraphicsLayer）。

改后横滑 90th 16ms / 99th 18ms（仍有差距，剩余主要是页面卡片本身的绘制量，非玻璃层）。

### 16.3 踩坑记录

- `dispatchRawDelta` 不会建立滚动会话，松手后 Pager 按「没有进行中的滚动」重新 settle，
  拖 692px 仍弹回原页；必须用 `state.scroll { }` + Channel 喂 delta。
- `awaitEachGesture` 是受限 suspend scope，`join()` / `animateScrollToPage` 要另起协程。
- `layerBackdrop` 不能移到包含底栏的外层容器：底栏自身也在采样同一 backdrop，递归采样
  触发 RenderThread SIGSEGV（真机 tombstone）。

## 17. "傻快"的真凶：底栏指示器跟手（2026-12-01 深夜）

用户反馈「还是不像 LSP，有点傻快傻快的」。逐帧采集两边**底栏指示器**在横滑拖动中的位置：

| 帧 | HyperHand（x / 宽度） | LSPosed（x / 宽度） |
|---|---|---|
| 31 | 442 / 84 | 323 / 78 |
| 39 | 446 / 93 | 323 / 78 |
| 47 | 459 / 118 | 322 / 77 |
| 55 | 469 / 139 | 322 / 77 |
| 60 | 471 / 142 | 322 / 77 |

结论：**LSP 的底栏在整个拖动过程中纹丝不动**（x 抖动 ≤1px、宽度恒定），只在页面 settle
后才弹到新位置。我们的指示器逐帧跟着手指跑、还在做 84→142 的拉伸变形 ——
「手指一动底栏就窜过去」正是主观上"傻快/轻浮"的来源。此前几轮把"底栏慢半拍"
当成 bug 反复优化，方向完全相反：慢半拍才是 LSP 的行为。

修复：删掉 `HyperGlassNavBar(position = { pager.currentPage + offsetFraction })`
这条逐帧跟手通道，只保留 `selectedIndex = pagerState.settledPage`，
指示器归位交给组件内 `animateToValue`（press → spring(1,1000) → release，SonyPods 原版）。

其余已确认与 LSP 一致、不再改动的项：
- 横滑跟手比例严格 1:1（拖 300px，卡片右边缘 579→279，逐像素吻合）；
- 松手回弹轨迹逐帧同节奏（579→477→381→282 跟随、477→579 回弹）；
- 方向仲裁：横向严格占优才切页（`kd2/od2` 的 `|dx| > |dy|`）。

踩坑：`performFling` 需要 `state.scroll { with(flingBehavior) { performFling(v) } }`
才能编译，但在本工程里会让 58% 的拖动翻不了页；`decayAnimationSpec` 调大摩擦同样
翻不了页。翻页判定仍走明确的 `animateScrollToPage(target)`。
`state.dispatchRawDelta` 在 Pager 上实测不产生位移（返回 0），逐帧驱动只能用
`state.scroll { }` + Channel 喂 `scrollBy`。

## 18. 指示器刷新时机：过半即刷新（2026-12-01）

用户指出 LSP 的真实规则：**页面滑过 50% 就刷新指示器**，不等松手、也不等页面停稳。

这正好是 `PagerState.currentPage` 的语义（"离视口中心最近的一页"，过半即切换）。
之前用 `settledPage`（必须等 spring 尾巴彻底停住）导致指示器晚 5 帧（166ms）才动 ——
用户说的"慢半拍"。也曾试过"松手时回调目标页"，但那要求用户松手，不符合"过半即刷新"。

最终实现：`selectedIndex = pagerState.currentPage`。

真机验证（motionevent 分段拖动、不松手截图）：
- 拖 33%（400px）：指示器仍在原页，纹丝不动 ✓
- 拖 58%（700px）：指示器已到"设置"，且完全到位 ✓
- 松手后保持在该位置 ✓

另：页面吸附 spring 从默认 stiffness 400（≈433ms）调到 320（≈500ms），对齐 LSP 实测的
15 帧（500ms）翻页时长，缓解"唰一下就过去"的观感。

## 19. 点击底栏切页的时长（2026-12-01）

用户反馈「左右滑动速度现在很好，但点指示器切页还是很快」。

原因：只有手势松手的 `animateScrollToPage` 传了 `PageSnapSpec`（stiffness 320 ≈ 500ms），
点底栏的 `onItemClick` 和概览页"打开设置"仍用 Pager 默认（stiffness 400 ≈ 433ms）。

修复：把曲线提成文件级常量 `PageSnapSpec`，三处调用共用。

实测（30fps 逐帧 diff）：
- HyperHand 点底栏：040–054 共 15 帧 ≈ 500ms（改前 13 帧 ≈ 433ms）
- LSPosed 点底栏：036–046 共 11 帧 ≈ 366ms

注：LSP 的点击（366ms）其实比它的滑动（500ms）更快；这里按用户"点击也要慢下来"的
诉求统一成 500ms，若日后要严格对齐 LSP，点击可单独用 stiffness 450 左右。

## 20. 指示器"抽搐"：三套动画抢同一个 Animatable（2026-12-01）

用户反馈"指示器又开始抽搐了，概览↔关于最明显，像没同步或有多个判断机制"。判断完全正确。

一次点击 tab 实际触发了 **三次** 对同一个 `Animatable` 的动画：

1. `DampedDragAnimation.onDragStarted` → `updateValue(indexAt(按下位置))`
   （底栏没有 clickable，普通点击一直走这套拖动手势）
2. `onDragStopped` → 又 `updateValue(targetValue)`
3. semantics `onClick` → `activateTab` → `animateToValue(...)`

`Animatable` 内部有 `MutatorMutex`，后一次动画会取消前一次。于是指示器只有
"最后几帧"真正播出来 —— 跨两页时几乎就是瞬移，观感即抽搐。

修复（最小必要集）：
- 保留 `onDragStarted` 的 `updateValue`（它同时负责设置 `targetValue`，
  删掉会导致点击彻底失效 —— 一度踩过）；
- **删掉 `onDragStopped` 里的那次 `updateValue`**，只在「目标与显示值偏差 > 0.05」
  （拖动被边界夹住等）时才补一次；
- `valueAnimationSpec` 由 `spring(1f, 1000f)` 降到 `spring(1f, 400f)`：
  实测指示器跨两页移动由 2–3 帧（≈66ms）变为 16 帧（≈533ms），
  LSPosed 同场景为 12 帧（≈400ms）。

回归验证：横滑翻页、竖滑列表、点击 tab、底栏横向拖动均正常。

## 21. 指示器速度回滚（2026-12-01）

第 20 节为了"平滑"把指示器弹簧从 spring(1000) 降到 spring(400)，属于改错了对象：
用户要的是**页面慢、指示器快**（页面滑到位时指示器早已在那儿）。

抽搐的根因是"三套动画抢同一个 Animatable"，不是速度太快 —— 那个已单独修掉，
所以速度可以放回去。

最终分工：
- 指示器位移 `valueAnimationSpec = spring(1f, 1000f)`（干脆，约 200ms 到位）
- 页面吸附 `PageSnapSpec = spring(1f, 320f)`（约 500ms，与 LSPosed 实测一致）

实测一次点击：页面 15 帧（500ms）、底栏 15 帧（500ms，含 release 的缩放尾巴），
位移本身在 200ms 内完成 —— 表现为"指示器先到、页面后到"。

## 22. 概览页不刷新 / 关单手模式显示"模块未启用"（2026-12-01）

### 22.1 状态卡把"功能开关"当成了"模块启用"

`pushState()` 里的判定原来是：

```kotlin
val status = when {
    !cfg.enabled -> 0     // cfg.enabled = 单手模式增强（K_ENABLED 历史语义）
    alive > 0 -> 2
    else -> 1
}
```

`K_ENABLED = oh_tuner_enabled` 注释写着"总开关"，但它承载的是「单手模式增强」这个功能
开关。于是关掉单手模式，模块明明还在跑，状态卡却直接掉到 0（红）→ 显示"模块未启用"。

修复：是否在运行只看心跳（`alive > 0 → 2`，否则 1）。

### 22.2 概览页刷新依赖一条容易断的链路

原链路：设置页 `commit()` 只发 `ACTION_SET` 广播 → **SystemUI 里的模块**收到后
写 `Settings.Global`（HyperHand.java:1222）→ App 的 ContentObserver 触发 → pushState。

三个断点：
- 模块没运行/广播没送达 → `Settings.Global` 根本不更新；
- `Cfg.get()` 有 **800ms 缓存**，observer 回调里读到的可能是旧快照；
- 每次点击都要等整条链路走完，观感就是"有时刷、有时不刷"。

修复：
- 概览页的开关状态改读 `settingsVm.values`（StateFlow，设置页写入即时可见），
  不再依赖广播链路；
- observer 里先 `Cfg.invalidate()` 再 pushState。

真机验证：单手模式/滑选菜单各自开关，概览页对应卡片即时在"已启用/已禁用"间切换，
状态卡恒为"模块已激活"。
