<div align="center">

# HyperHand

**[简体中文](README.md)｜[English](README_EN.md)**

**A system enhancement module for HyperOS 3 / 4: one-handed mode enhancement · launcher menu slide-select · volume key mapping**

[![HyperOS](https://img.shields.io/badge/HyperOS-3%20%2F%204-FF6900)](#requirements)
[![Android](https://img.shields.io/badge/Android-16%20%2F%2017-3DDC84?logo=android&logoColor=white)](#requirements)
[![libxposed API](https://img.shields.io/badge/libxposed%20API-102-orange)](#requirements)
[![License](https://img.shields.io/badge/License-MIT-blue)](LICENSE)

</div>

## Overview

HyperHand is an LSPosed module for Xiaomi **HyperOS 3 / 4**. It only changes the trigger and interaction
layer: no system files are modified and no APK is replaced, so disabling the module restores the original
behaviour. It supports the new HyperOS 4 launcher; other devices and OS builds are not guaranteed to work.
Please report issues on [Issues](https://github.com/zPan2327/HyperHand/issues).

## Features

- **One-handed mode enhancement**: enlarges the native 25dp bottom trigger zone and makes it configurable;
  natural / sensitive / anti-mistouch presets; dual-path detection for both fast flicks and slow drags;
  blurred-wallpaper background; swipe down on the blurred area to open notifications / control centre and
  exit automatically; adjustable shrink / restore animation duration and curve; the bottom zone is reserved
  for one-handed mode instead of stealing page scrolling.
- **Launcher menu slide-select**: after long-pressing an icon, keep your finger down and slide to a menu
  item; lift to select. Works whether the menu opens above or below the icon, with a pressed state and the
  same haptic as the system.
- **Volume key mapping**: map volume up / down short, long, double and repeat presses to next / previous /
  play / pause / volume up / volume down, etc. Rules can require conditions such as foreground app, playback
  state, screen lock or charging, can be limited to an active time range (all day / day / night / custom,
  with day and night following local sunrise and sunset), and use three priority levels (high / medium / low).
- **Activation check & gating**: shows "Module active" only when the system is HyperOS 3 / 4, the framework
  is libxposed API 102, the module is enabled, and all three scopes `system`, `com.android.systemui` and
  `com.miui.home` are selected and running. While inactive, settings other than Personalisation and Logs
  are greyed out and disabled.
- **Appearance & logs**: light / dark / follow system / aurora / pure black; default and iOS liquid-glass
  bottom bars; predictive back and edge-swipe back; Simplified Chinese / Traditional Chinese / English;
  built-in log export and clear (7-day rolling retention).

## Screenshots

| Overview | One-handed mode · Slide-select | Volume key mapping |
|---|---|---|
| ![Overview](docs/screenshots/overview-light.png) | ![One-handed and slide-select settings](docs/screenshots/slide-light.png) | ![New key-mapping rule](docs/screenshots/keymap-light.png) |

### Demos (recorded on a real device; the black dot shows the finger touch)

| One-handed mode | Launcher menu slide-select |
|---|---|
| ![One-handed mode](docs/screenshots/onehand-demo.gif) | ![Launcher menu slide-select](docs/screenshots/slide-demo.gif) |

## Requirements

| Item | Requirement |
|---|---|
| System | **HyperOS 3 / HyperOS 4** (Android 16 / 17); any other system shows a red "Unsupported system" card |
| Framework | A framework supporting **libxposed API 102** (Vector 2.x / recent LSPosed); LSPosed 1.9.x (API 101) is not supported |
| Scopes | All three required: `system` (key mapping), `com.android.systemui` (one-handed mode), `com.miui.home` (launcher slide-select & gesture arbitration) |
| Root | Not needed for daily use; required only for "Restart scopes" and reading the LSPosed config |
| Tested device | Xiaomi 14 (`houji` / 23127PN0CC) |
| Tested systems | HyperOS 4 `4.0.2.0.XNCCNXM.D02` (Android 17); HyperOS 3 `OS3.0.305.0.WNCCNXM` (Android 16) |
| Tested launcher | HyperOS 4 launcher `RELEASE-8.01.03.343-261102-12071722-R`; HyperOS 3 launcher `RELEASE-7.50.06.2581-09282057` |

> Other Xiaomi / Redmi devices should work in principle, but different system class or method names make
> the hooks fail silently (without crashing). Foldables and tablets are untested.

## Installation

1. Download `HyperHand.apk` from [Releases](https://github.com/zPan2327/HyperHand/releases) and install it
   (same signing key as previous releases, so it upgrades in place).
2. Enable **HyperHand** in Vector / LSPosed and **select all three scopes**:
   `system`, `com.android.systemui`, `com.miui.home`.
3. Restart system framework / System UI / Launcher (or simply reboot), then open the app: a green
   "Module active" card means it is ready.

After upgrading the module, restart the three scopes from the top-right menu on the Overview page, or reboot.

## Documentation

- [docs/USAGE_EN.md](docs/USAGE_EN.md) — usage guide: how to use the three features, settings, FAQ, restore & uninstall ([简体中文](docs/USAGE.md))
- [docs/可配置参数.md](docs/可配置参数.md) — full parameter table, adb tuning and tips (Chinese)
- [docs/构建与目录结构.md](docs/构建与目录结构.md) — build, directory layout, module declaration and release flow (Chinese)
- [CHANGELOG.md](CHANGELOG.md) — version history · [tag.md](tag.md) — current release notes

## Credits

UI and implementation are based on these open-source projects — thanks to their authors:

[Miuix](https://github.com/compose-miuix-ui/miuix) ·
[AndroidLiquidGlass](https://github.com/Kyant0/AndroidLiquidGlass) ·
[LiquidDemo](https://github.com/zPan2327/LiquidDemo) ·
[KernelSU](https://github.com/tiann/KernelSU) ·
[SonyPods](https://github.com/Mercury000/SonyPods) ·
[libxposed API](https://github.com/libxposed/api)

## License

[MIT](LICENSE) © 2026 zPan2327

> This is a personal research project, not affiliated with Xiaomi or LSPosed. Modifying system behaviour
> carries risk; evaluate it yourself and keep a backup.
