// libapp_launcher.so 目标函数的无符号表回退解析。
//
// 主路径是 runtime_resolver.cpp 从 .gnu_debugdata 按符号名解析；若桌面更新后不再带
// 调试符号、或符号名变化，这里按「入口指令形状 + 被调函数引用 PlatformScene 日志字面量」
// 做一次保守匹配：必须全库唯一命中，否则返回 0（fail-closed，由调用方跳过安装）。
#ifndef HH_SHAPE_RESOLVER_H
#define HH_SHAPE_RESOLVER_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// 返回 libapp_launcher.so 内 on_motion_event_v2 的 RVA（相对 ELF 最小 PT_LOAD 基址）；
// 找不到唯一候选返回 0。
uint32_t hh_resolve_launcher_touch_shape(void);

#ifdef __cplusplus
}
#endif

#endif // HH_SHAPE_RESOLVER_H
