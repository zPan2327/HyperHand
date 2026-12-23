# 已废弃：OS4 自绘 Glass 快捷菜单（方案 A，2026-12-23 归档）

按用户 2026-12-23 的方向调整，HyperHand 彻底放弃自绘菜单与 `QuickMenuActivity`，
改为直接扩展 Launcher 原生快捷菜单。以下文件从构建中移除并归档保留：

- `QuickMenuActivity.kt`：自绘 Compose 玻璃菜单 Activity
- `QuickMenu.kt`：Compose 菜单面板与 `QuickMenuData`
- `QuickMenuContract.java`：SystemUI host ↔ Activity 的广播契约
- `Os4ShortcutMenuHost.java`：SystemUI 侧调度（日志解析、BACK 注入、动作执行）
- `styles.xml`：`Theme.HyperHand.QuickOverlay`

备注：旧实现保留了可用的工程经验（单点冷 hook `Workspace._showShortcutMenu`、
Rust 日志取包名、SystemUI InputManager 注入），新方向会复用这些已验证能力。
