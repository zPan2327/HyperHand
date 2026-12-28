// 可读映射校验 + 安全内存读取。
//
// 静态（离线）RVA 在新版桌面 libapp.so / libapp_launcher.so 上可能漂移到
// PT_LOAD 段之间的 PROT_NONE 空洞；直接解引用会触发 SIGSEGV 把整个进程带走。
// 任何「不是由运行时符号解析直接给出」或「来源不可信」的地址，在读取前都必须
// 先过这里：用 /proc/self/maps 确认 [addr, addr+len) 整段落在可读映射内。
#ifndef HH_SAFE_MEM_H
#define HH_SAFE_MEM_H

#include <stdbool.h>
#include <stddef.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// [addr, addr+len) 是否整段位于同一个可读（r--）映射内。
// addr 为 0、len 为 0 或地址回绕时返回 false。
bool hh_is_readable(uintptr_t addr, size_t len);

// 仅当目标可读时才拷贝到 out；不可读返回 false，不触发信号。
bool hh_safe_read(uintptr_t addr, void *out, size_t len);

#ifdef __cplusplus
}
#endif

#endif // HH_SAFE_MEM_H
