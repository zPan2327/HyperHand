#ifndef HYPERHAND_LIBAPP_PROBE_H
#define HYPERHAND_LIBAPP_PROBE_H

#include <stdint.h>
#include <stddef.h>

// 探测 libapp.so 的 ELF 布局与 Dart AOT snapshot 头。
// 直接从进程内存读（so 从 APK mmap，dlpi_name 路径无法 open）。
// base: 该 so 的运行期加载基址
// memsz: PT_LOAD 覆盖的内存跨度
void probe_libapp(uintptr_t base, size_t memsz);

#endif
