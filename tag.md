# HyperHand 3.5.0

`versionCode 30500` · 可直接覆盖 3.4.x

这一版主要做澎湃 OS 4 的快捷菜单不松手滑选，顺带把模块 App 界面卡的问题处理了。

澎湃 OS 4 把桌面换成了 Flutter（Dart + Rust），原来挂在 Java 类上的桌面 Hook 基本全失效。所以 OS4 这条滑选是重写的：不再自绘菜单，而是直接接管弹出来的原生菜单。OS3 桌面还是 Java，继续走原来的 Hook 路径，模块内部按系统版本分流，两条路径互不混用。

## 本次改动

- **OS4 原生菜单同触摸滑选**：长按图标弹出原生菜单后手指不用松开，直接滑进列表项或顶部按钮。经过的位置会有高亮和回弹震动（沿用原来设置页那记震动），松手时在目标处回放一次原生 tap，动作由桌面菜单自己的点击逻辑执行。菜单的外观、模糊、圆角和关闭动画都保留原生效果。
- **顶栏与菜单项的反馈**：顶部按钮支持分段高亮和切换震动，按钮数、各行高度优先读桌面 `ShortcutMenuGetXController` 里的实际列表，折行的长文案行（行高 60）和「添加小部件」行大概能对齐，但个别特殊菜单样式可能还会有点偏差。面板宽度按原生实际固定的 200dp 计算，不再用 `calcAdaptiveMenuWidth` 的文案估算宽度。
- **滑选手势与图标交互**：
  - 朝菜单方向滑走滑选；往远离菜单的方向滑（菜单在上方时往 x 轴下方拖，在下方时往 x 轴上方拖）判给桌面原生拖图标，松手不会把图标卡在半路；
  - 菜单开着时再点一下原来那个图标，会关掉菜单并直接打开 App，和旧版习惯一致；
  - 高亮切换改成固定窗口内移动子 View，不再有顶栏和菜单项之间的滑动/变形动画；滑出面板、关闭菜单都会清掉高亮，应该不会残留填充色了。
- **纯顶栏菜单**：像指南针、下载管理这类没有快捷菜单项、只有一排顶部按钮的图标，之前一横滑就把菜单关掉了，这版也能正常往顶栏滑。
- **版本自适应 + 失败关闭**：
  - Dart / Rust 目标函数地址优先从 `libapp.so`、`libapp_launcher.so` 的 `.gnu_debugdata` 里运行时解析，再核对函数入口指令形状；静态 RVA 只作带精确字节校验的兜底。符号解析不到、候选不唯一或入口对不上就直接拒绝安装该 hook，不乱写跳板。
  - SystemUI 侧注入点击连续失败 3 次会熔断，同时关闭 native 接管，避免半接管状态把桌面搞乱；回设置页重新开关一次「快捷菜单滑选」可以复位。整个过程在菜单关闭或超时后会自动退出接管。
- **App 界面卡顿修复**：修了三处一直空转的东西——液态底栏的 `while` 帧循环在没用到位置参数时仍在跑，改成 `snapshotFlow`；关于页渐变背景的动画循环在 Pager 预加载的其他页里也会跑，加了当前页判断；底栏还去掉了实时读取手机倾角的陀螺仪回调。之前桌面菜单滑选本身就不卡，卡的多半是模块 App 界面，这次应该顺很多。另外提一句：自己编译测试时别装 debug 包，`debuggable=true` 会让 ART 只跑解释器，界面会非常卡；日常用 release（或本地 `fast`）包就行。
- **撤掉自绘菜单**：之前那条自绘 Glass 菜单 / `QuickMenuActivity` 的路线已经不用了，代码归档在 `archive/os4-selfdrawn-menu-2026-12-23/`，设置页的预览入口也删了。

## 参考与灵感来源

这次调研了不少在澎湃 OS 4 上折腾桌面的开源项目，思路上的借鉴挺多。代码基本是按本项目结构自己写的（解压库除外），各仓库许可证不同，这里把参考点和边界说清楚：

- **[5ec1cff/MyInjector](https://github.com/5ec1cff/MyInjector)**（仓库未附 LICENSE）
  - 运行时解析 `.gnu_debugdata`（XZ 压缩的精简 ELF 符号表）定位 `libapp.so` / `libapp_launcher.so` 函数地址，以及「对不上就不装」的 fail-closed 思路；
  - 「同一触摸接管」的手势范式（原手势收尾、继续收同一次物理触摸、悬停高亮、松手触发回调）也是看了它的文档和说明后定下来的。
  - 因为仓库没有 LICENSE，只参考了思路，没有复制它的代码。
- **[LDS-XiaoYe/HyperMax](https://github.com/LDS-XiaoYe/HyperMax)**（AGPL-3.0）
  - 它的 `NATIVE_HOOK_RUNTIME.md` 里关于 Native Hook 的分层（解析器只给地址不碰内存、trampoline 接管、运行时负责安装/校验/恢复）、候选不唯一即拒绝安装、safe mode 与恢复的设计，给了我们搭 `runtime_resolver` 和 fail-closed 的参考；
  - 也验证了 OS4 原生快捷菜单可以在 native 层改的事实（数量限制、已有入口、菜单模糊）。仅做概念参考，未直接拷代码。
- **[EggFine/HyperGO](https://github.com/EggFine/HyperGO)**（GPL-3.0-or-later）
  - `SafeModeFuse` 熔断思路：连续失败若干次自动停用模块干预、退回系统原逻辑。本次 SystemUI 注入失败 3 次熔断并关闭 native 接管的做法参考了这一点。
- **[PzHown/HyperOS4SwipeGate](https://github.com/PzHown/HyperOS4SwipeGate)**（MIT，`docs/SEMANTIC_RESOLVER.md`）
  - 符号解析器对多候选默认失败、精确特征/序言消歧的方法论，以及静态 profile 只做带校验兜底而不是首选的原则。
- **HyperLight**
  - 澎湃 OS 4 Flutter 桌面通过 native 库（`native_init`）进桌面进程做 Hook 的路线参考。
- **直接内置的开源代码**：[XZ Embedded](https://tukaani.org/xz/embedded.html)（0BSD，位于 `module/src/main/cpp/third_party/xz/`），用于解压 `.gnu_debugdata`。
- **原有的框架与 UI 参考**（关于页「引用」里也一直挂着）：[compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix)、[Kyant0/AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass)、[Mercury000/SonyPods](https://github.com/Mercury000/SonyPods)、[libxposed/api](https://github.com/libxposed/api) 等。

## 已知限制（装之前最好看一眼）

- **验证范围**：主要在小米 14（houji，澎湃 OS 4，桌面 `RELEASE-8.01.03.343-261102-12071722-R`）上实测。
  - 函数地址走运行时符号解析，换个桌面小版本大概率还能解析到、hook 装得上；
  - 但菜单项数、顶栏按钮数是从 `ShortcutMenuGetXController` 里按**写死的字段偏移**读的（比如字段表槽位、列表字段偏移），这些偏移不属于符号表。桌面换个小版本重新编译，偏移**很可能会变**——轻则行高算不准，重则把别的列表误当菜单项、高亮和注入位置跑偏。所以如果发现滑选高亮跟行对不上，建议先把设置里的「快捷菜单滑选」关掉，原生菜单本身不受影响。后面大概会再补一个元数据和面板高度的交叉校验，对不上就自动停用行注入。
- **OS3 适配**：OS3 沿用原来的 `ShortcutSlide` Java Hook，是按 OS3 某个桌面版本写的，这版没有拿各个 OS3 小版本重新回归。别的 OS3 小版本能不能滑大概要看类名/方法有没有变，找不到对应类时模块会跳过 Hook，不至于让桌面崩掉。
- **机型与屏幕形态**：高亮坐标和宽度按 480dpi + 桌面 `hyper_view_scale` 标定，面板宽也按固定 200dp 算。非直板 480dpi 机型、平板、折叠屏展开态或者横屏下，高亮位置可能多少有点偏。
- **特殊交互项**：动作靠回放普通 tap，菜单里需要长按、拖动才能触发的项目也许不适用。

## 升级说明

升级后请在「概览」页点右上角重启按钮，把 `system`、`com.android.systemui`、`com.miui.home` 三个作用域都重启一遍（或者直接重启手机），否则桌面和 SystemUI 里跑的还是旧代码。

与 3.4.x 使用同一签名（证书指纹 `912fa6bf…7a7a` 不变），可直接覆盖安装，不需要卸载。
