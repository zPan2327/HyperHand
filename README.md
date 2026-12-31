<div align="center">

# HyperHand

**[简体中文](README.md)｜[English](README_EN.md)**

**为 HyperOS 3 / 4 打造的系统增强模块：单手模式增强 · 桌面快捷菜单滑选 · 音量键映射**

[![HyperOS](https://img.shields.io/badge/HyperOS-3%20%2F%204-FF6900)](#支持环境)
[![Android](https://img.shields.io/badge/Android-16%20%2F%2017-3DDC84?logo=android&logoColor=white)](#支持环境)
[![libxposed API](https://img.shields.io/badge/libxposed%20API-102-orange)](#支持环境)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

</div>

## 简介

HyperHand 是面向小米 **HyperOS 3 / 4** 的 LSPosed 模块，只改「触发与交互」这一层：
不改系统文件、不替换 APK，停用模块即恢复原状。已适配 HyperOS 4 新桌面，不保证所有机型和系统版本可用，
遇到问题请到 [Issues](https://github.com/zPan2327/HyperHand/issues) 反馈。

### 动图演示（真机实录，黑点为手指触点）

| 单手模式增强 | 快捷菜单滑选 |
|---|---|
| ![单手模式增强](docs/screenshots/onehand-demo.gif) | ![快捷菜单滑选](docs/screenshots/slide-demo.gif) |

## 功能

- **单手模式增强**：把底部 25dp 的原生触发区放大并开放调节；自然 / 灵敏 / 防误触三档识别，
  快甩与慢拉双路径判定；模糊壁纸背景；在模糊区下滑可直接拉出通知 / 控制中心并自动退出；
  缩小与恢复动画的时长、曲线可调；触发区内优先单手模式，不抢页面滚动。
- **快捷菜单滑选**：桌面长按图标弹出菜单后不松手，直接滑到目标菜单项、抬手即选中；
  菜单在上方或下方都可用，图标不动，命中项有按压态与系统同款震动。
- **音量键映射**：把音量上 / 下键的短按、长按、双击、连按映射为下一首、上一首、播放 / 暂停、音量加 / 减等动作；
  可按前台应用、播放状态、锁屏、充电等条件生效，可选生效时间段（全天 / 仅白天 / 仅夜晚 / 自定义，昼夜按当地日出日落判断），
  优先级分高 / 中 / 低三档，其余情况照常走系统音量。
- **激活检测与门控**：仅当系统为 HyperOS 3 / 4、框架为 libxposed API 102、模块已启用、且
  `system` / `com.android.systemui` / `com.miui.home` 三个作用域全部勾选生效时显示「模块已激活」；
  未激活时除「个性化」「日志」外的设置项自动置灰不可点。
- **外观与日志**：浅色 / 深色 / 跟随系统 / 流光溢彩 / 极黑模式；默认与 iOS 液态玻璃两种底栏；
  预测性与横移返回手势；简体中文 / 繁體中文 / English；内置日志导出与清除（7 天滚动保留）。

## 截图

| 概览 | 单手模式增强 · 快捷菜单滑选 | 音量键映射 |
|---|---|---|
| ![概览](docs/screenshots/overview-light.png) | ![单手模式与滑选设置](docs/screenshots/slide-light.png) | ![新建按键映射规则](docs/screenshots/keymap-light.png) |


## 支持环境

| 项目 | 要求 |
|---|---|
| 系统 | **HyperOS 3 / HyperOS 4**（Android 16 / 17）；其他系统显示红色「不支持的系统」 |
| 框架 | 支持 **libxposed API 102** 的框架（Vector 2.x / 新版 LSPosed）；LSPosed 1.9.x（API 101）不可用 |
| 作用域 | 需全部勾选：`system`（按键映射）、`com.android.systemui`（单手模式）、`com.miui.home`（桌面滑选与手势互斥） |
| Root | 日常使用不需要；「重启作用域」与读取 LSPosed 配置需要 Root 授权 |
| 测试机型 | 小米 14（`houji` / 23127PN0CC） |
| 测试系统 | HyperOS 4 `4.0.2.0.XNCCNXM.D02`（Android 17）；HyperOS 3 `OS3.0.305.0.WNCCNXM`（Android 16） |
| 测试桌面 | HyperOS 4 系统桌面 `RELEASE-8.01.03.343-261102-12071722-R`；HyperOS 3 系统桌面 `RELEASE-7.50.06.2581-09282057` |

> 其他小米 / 红米机型理论上可用，但系统类名或方法名不同会让钩子静默失效（不会崩溃），请自行测试；
> 折叠屏与平板未验证。

## 安装

1. 从 [Releases](https://github.com/zPan2327/HyperHand/releases) 下载 `HyperHand.apk` 安装
   （与历史版本同签名，可直接覆盖升级）。
2. 在 Vector / LSPosed 中启用 **HyperHand**，并**勾选全部三个作用域**：
   `system`、`com.android.systemui`、`com.miui.home`。
3. 重启系统框架 / 系统界面 / 桌面（或直接重启手机），打开 App 看到绿色「模块已激活」即可使用。

升级模块后，可在「概览」页右上角菜单中重启三个作用域，或重启手机让新代码注入。

## 文档

- [docs/USAGE.md](docs/USAGE.md) — 使用说明：三个功能怎么用、设置项、常见问题、恢复与卸载（[English](docs/USAGE_EN.md)）
- [docs/可配置参数.md](docs/可配置参数.md) — 完整参数表、adb 调节方式与调参建议
- [docs/构建与目录结构.md](docs/构建与目录结构.md) — 构建方式、目录结构、模块声明与发布流程
- [CHANGELOG.md](CHANGELOG.md) — 历史版本变更 · [tag.md](tag.md) — 当前版本更新说明

## 引用与致谢

界面与实现参考了以下开源项目，感谢作者：

[Miuix](https://github.com/compose-miuix-ui/miuix) ·
[AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) ·
[LiquidDemo](https://github.com/zPan2327/LiquidDemo) ·
[KernelSU](https://github.com/tiann/KernelSU) ·
[SonyPods](https://github.com/Mercury000/SonyPods) ·
[libxposed API](https://github.com/libxposed/api)

## License

[MIT](LICENSE) © 2026 zPan2327

> 本项目为个人研究性质的系统增强模块，与小米、LSPosed 官方无关；修改系统行为存在风险，请自行评估并做好备份。
