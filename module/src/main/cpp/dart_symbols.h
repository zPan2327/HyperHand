// 从 libapp.so 的 .gnu_debugdata 符号表里提取的目标函数 VA。
//
// 提取方式（离线，PC 上，Python lzma 解压）：
//   1) llvm-readelf -S libapp.so | grep gnu_debugdata  取 offset/size
//   2) 切出该段 → lzma.decompress() → debugdata.elf
//   3) llvm-readelf --syms debugdata.elf | grep "目标类名.方法名"
//
// VA 是相对 libapp.so 加载基址的偏移（ELF vaddr，.text 从 0x910000 起）；
// 运行地址 = libapp_base + va。
//
// 【版本绑定】当前表来自：
//   com.miui.home RELEASE-8.01.03.343-261102-12071722-R
//   libapp.so 构建时间 2026-12-07 17:40（32733680 字节）
//   .gnu_debugdata @0x1e80108 size 0xb7594
// 桌面升级后 VA 会整体漂移，因此本表不再用于 hook 安装（安装只认运行时
// .gnu_debugdata 解析结果，解析不到直接 fail-closed 跳过），仅保留给
// debug.hh.sym=1 时的离线参考 dump；dump 读取前还会做可读映射校验。
#ifndef HYPERHAND_DART_SYMBOLS_H
#define HYPERHAND_DART_SYMBOLS_H

#include <stdint.h>

struct DartSymbol {
    const char *name;
    uint32_t va;
    uint32_t size;
};

// 桌面图标点击 / 长按 / 快捷菜单链路的关键函数（RELEASE-8.01.03.343）。
static const DartSymbol kDartSymbols[] = {
    // 图标点击启动
    {"AppIconRemoteClick.handleRemoteClick",        0x016d3ed8, 1244},
    {"AppIconRemoteClick.handlePreStartup",         0x016d17bc, 140},
    {"AppIconRemoteClick._handleFlutterPreStartup", 0x016d187c, 536},
    {"AppIconRemoteClick._doStartApp",              0x016d43b4, 88},
    {"sendIconClickSignal",                         0x009e7088, 160},
    {"DockStateManager.notifyDockLaunch",           0x009e5ee4, 320},
    // 长按 / 拖动（方案 A 只启用 Workspace._showShortcutMenu 一个）
    {"_CellScaleGestureContainerState._onBackgroundLongPress", 0x01477c98, 36},
    {"Workspace._showShortcutMenu",                  0x01763ddc, 588},
    {"ShortCutMenuWrapper._buildLongPressGestureDetector", 0x016ed80c, 160},
    {"HomeGetXController._handleMenuLongPress",      0x01cfa6a8, 636},
    // 菜单项触摸（仅记录用，绝不 hook）
    {"IconTitleAppShortcutMenuItemState._handleTapUp",   0x0142e5d4, 40},
    {"IconTitleAppShortcutMenuItemState._handleTapDown", 0x0142e6a0, 40},
    {"IconTitleAppShortcutMenuItemState._handleTapCancel",0x0142e50c, 36},
    {"ShortcutMenuLayerGetxController._handlePointerDown",0x0109752c, 40},
    // 快捷菜单
    {"ShortcutMenuGetXController.canShowShortcutMenu", 0x00e576f0, 536},
    {"ValidAppIconSizeShortcutMenu.onItemClick",      0x0183c21c, 444},
    // 桌面启动必调（仅记录）
    {"GridController.init",                          0x01daf6e4, 552},
};
static const int kDartSymbolCount =
    sizeof(kDartSymbols) / sizeof(kDartSymbols[0]);

#endif
