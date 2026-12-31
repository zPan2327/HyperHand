# HyperHand 3.6.2

`versionCode 30602` · 仅支持 HyperOS 3 / 4 · 与历史版本同签名，可直接覆盖安装

## 更新内容

1. 新增「模块已激活」严格四条件判定：系统为 HyperOS 3 / 4、框架为 libxposed API 102、模块在 LSPosed 中已启用、`system` / `com.android.systemui` / `com.miui.home` 三个作用域全部勾选并生效。
2. 未激活时概览功能卡与设置页分区自动置灰不可点击（「个性化」「日志」除外）。
3. 设置页新增「日志」：支持导出诊断 zip 与清除日志，滚动日志保留 7 天。
4. 主题页新增「极黑模式」：深色模式下背景统一为纯黑 `#000000`。
5. 概览「系统版本」改为显示完整 HyperOS 版本号（如 `4.0.2.0.XNCCNXM.D02`），「安装时间」改为「编译时间」。
6. 修复冷启动先显示未激活再变已激活、设置页置灰后排版重叠；优化主题页预览、顶栏模糊与边界震动，概览统计卡点击直达设置对应分区。

## 适配与测试环境

- 适配系统：HyperOS 3 / HyperOS 4（Android 16 / 17），需支持 libxposed API 102 的框架（Vector / 新版 LSPosed）
- 测试机型：Xiaomi 14（23127PN0CC / `houji`）
- 测试系统：HyperOS 4 `4.0.2.0.XNCCNXM.D02`（Android 17）、HyperOS 3 `OS3.0.305.0.WNCCNXM`（Android 16）
- 测试桌面：HyperOS 4 系统桌面 `RELEASE-8.01.03.343-261102-12071722-R`、HyperOS 3 系统桌面 `RELEASE-7.50.06.2581-09282057`
- 作用域：`system`、`com.android.systemui`、`com.miui.home`
- 升级后请在概览页右上角菜单点「全部重启」，或重启手机
