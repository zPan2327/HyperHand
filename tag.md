# HyperHand 3.5.0

`versionCode 30500` · 与 3.4.x 同签名，可直接覆盖安装

这版主要补上澎湃 OS 4 的原生快捷菜单不松手滑选，顺带修了模块 App 界面卡的问题。全面兼容澎湃 OS 4 的 Rust 桌面（Rust + Flutter 实现的桌面不再走原来的 Java Hook，改为直接接管原生菜单，不自绘），同时保留适配 OS3 的全部功能（OS3 桌面仍是 Java 实现，继续走原来的 Java Hook 路径，原有功能不受影响）。

## 重点改动

- **OS4 原生菜单滑选**：长按弹出原生菜单后手指不用松，直接滑到菜单项或顶部按钮，经过高亮 + 回弹震动，松手回放一次原生 tap，动作由桌面菜单自己执行。样式、模糊、圆角和动画全部保留原生，自绘菜单方案已撤下归档。
- **手势与交互补齐**：顶栏高亮和震动按真实按钮数分段；行高按实际菜单行计算，折行和「添加小部件」行大概能对齐；只有顶部按钮的图标（指南针、下载管理等）也能滑顶栏；区分滑选和反方向拖图标；菜单开着再点一下原图标会关菜单并打开 App。
- **自适应与保护**：hook 地址优先从 `.gnu_debugdata` 运行时解析并校验入口形状，对不上或候选不唯一就拒绝安装；SystemUI 注入连续失败 3 次自动熔断并关闭 native 接管，重新开关一次滑选设置可复位。
- **App 卡顿修复**：修掉液态底栏空转帧循环、关于页在预加载页也在跑的动画循环，去掉底栏实时陀螺仪采样，应该顺不少。自己编译别装 debug 包，`debuggable=true` 会让 ART 只走解释器导致界面卡，日常用 release 或 `fast` 包。

## 参考与灵感来源

- **[MyInjector](https://github.com/5ec1cff/MyInjector)**（未附 LICENSE）：`.gnu_debugdata` 运行时解析符号与 fail-closed 思路、同一次触摸接管的手势范式。只借鉴思路，未拷代码。
- **[HyperMax](https://github.com/LDS-XiaoYe/HyperMax)**（AGPL-3.0）：Native Hook 分层、多候选拒装与 safe mode 设计，以及原生菜单可在 native 层改的结论。仅概念参考。
- **[HyperGO](https://github.com/EggFine/HyperGO)**（GPL-3.0）：`SafeModeFuse` 熔断思路（连续失败退回原逻辑）。
- **[HyperOS4SwipeGate](https://github.com/PzHown/HyperOS4SwipeGate)**（MIT，`SEMANTIC_RESOLVER`）：多候选默认失败、序言/特征消歧的解析原则。
- **HyperLight**：OS4 Flutter 桌面通过 native 库进桌面进程的路线参考。
- 解压 `.gnu_debugdata` 内置了 [XZ Embedded](https://tukaani.org/xz/embedded.html)（0BSD）；界面与框架引用（miuix、AndroidLiquidGlass、SonyPods、libxposed 等）见关于页「引用」。

## 已知限制

- 主要在小米 14（澎湃 OS4，桌面 `8.01.03.343`）上测过。函数地址能自适应小版本，但**菜单项数和顶栏按钮数的内存偏移目前写死**，换桌面小版本后偏移可能变，行高可能偏、极端时松手也许点错项——发现对不上就先关掉「快捷菜单滑选」。
- OS3 沿用原 `ShortcutSlide`，这版没拿各个 OS3 小版本重新回归，能不能用可能要看桌面类名有没有变；非 480dpi / 平板 / 折叠屏机型高亮位置也可能有偏差。

升级后请在「概览」页重启三个作用域（或重启手机），否则桌面和 SystemUI 跑的还是旧代码。
