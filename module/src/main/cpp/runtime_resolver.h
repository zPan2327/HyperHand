// 运行时符号解析（Phase 1 / P0）：从 APK 内 libapp.so / libapp_launcher.so 的
// .gnu_debugdata（XZ 压缩的迷你 ELF 符号表）按符号名解析目标函数地址，
// 取代纯硬编码 RVA —— 桌面升级后符号名通常不变、地址会漂移。
//
// 只解析地址；入口合法性校验由各安装点用内存字节做（fail-closed）。
#ifndef HH_RUNTIME_RESOLVER_H
#define HH_RUNTIME_RESOLVER_H

#include <stddef.h>
#include <stdint.h>

struct HhRuntimeTargets {
    int ready;                              // 1 = debugdata 解析完成
    uint32_t showShortcutMenu;              // libapp.so VA（相对 base）
    uint32_t hideShortcutMenuOverlay;       // ShortcutMenuHelper.hideOverlay（菜单关闭）
    uint32_t calcAdaptiveMenuWidth;
    uint32_t getVisualHeight;
    uint32_t calcShortcutMenuPositionAtPoint;
    uint32_t calcPositionInfo;
    uint32_t motionV2Rva;                   // libapp_launcher.so RVA
    uint32_t motionV2Size;
};

// 线程安全（内部 pthread_once）：解析一次，失败结果也会缓存。
// 可在任意线程首次调用（会读 APK / 解压，耗时约百毫秒级）。
const HhRuntimeTargets *hh_runtime_resolve_once(void);

// 读取本进程 base.apk 中 stored 的 lib 条目到堆缓冲区（调用方 free）。
// 失败返回 nullptr；供形状回退解析器（shape_resolver.cpp）复用。
uint8_t *hh_read_apk_entry(const char *entry_name, size_t *out_size);

#endif
