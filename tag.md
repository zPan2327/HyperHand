# HyperHand 3.5.1

`versionCode 30501` · 与 3.5.0 同签名，可直接覆盖安装

这版是稳定性修复：解决澎湃 OS 4 / Android 17 上桌面反复 SIGSEGV 的问题，并修复快捷菜单滑选运行一段时间后失效。

## 重点改动

- **修复桌面崩溃循环（#2）**：native 探针不再无条件遍历旧版桌面的静态符号表并解引用 `base + va`（旧 VA 在新桌面 `libapp.so` 里落入 `PT_LOAD` 间的 `PROT_NONE` 空洞会直接 `SIGSEGV`）。静态符号表 dump 与 dart magic 扫描默认关闭（`debug.hh.sym=1` 才执行），所有读取前经 `/proc/self/maps` 校验整段可读。
- **移除三处静态 RVA 回退**：`Workspace._showShortcutMenu` / `ShortcutMenuHelper.hideOverlay`、`on_motion_event_v2`、Dart 几何探针四个函数全部只认运行时 `.gnu_debugdata` 解析结果；解析不到或目标不可读直接 fail-closed 跳过。
- **修复滑选运行一段时间后失效**：SystemUI 侧 `Os4NativeMenuHost` 的 logcat 读取线程在子进程退出 / EOF 后改为自动重连，并补上 attach / EOF 日志，不再静默变聋。

## 已知限制

- 主要在小米 14（澎湃 OS4，桌面 `8.01.03.343`）上测过。**菜单项数和顶栏按钮数的内存偏移目前写死**，换桌面小版本后偏移可能变，行高可能偏；发现对不上就先关掉「快捷菜单滑选」。
- 若桌面升级后 `libapp.so` / `libapp_launcher.so` 不再提供 `.gnu_debugdata` 或目标符号变化，对应 hook 会 fail-closed 不安装（不再用旧地址硬装）。

升级后请在「概览」页重启三个作用域（或重启手机），否则桌面和 SystemUI 跑的还是旧代码。
