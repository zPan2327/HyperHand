// 入口补丁健康检查与重装。
//
// 桌面运行时可能对代码页发 MADV_DONTNEED / 被其他模块恢复原指令，导致 inline hook
// 悄悄失效（表现为滑选/几何捕获间歇不工作）。安装时登记「目标地址 + 原始 16 字节 +
// 当前 stub 16 字节」，后台线程周期性校验：
//   - 仍是 stub        → 健康；
//   - 恢复成原始指令    → 重新写回 stub（re-arm）；
//   - 被第三方改写      → 记录一次 foreign，绝不覆盖。
#ifndef HH_HOOK_HEALTH_H
#define HH_HOOK_HEALTH_H

#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

// target 必须是 4 字节对齐的代码入口；stub/orig 各 16 字节。
void hh_hook_track(uintptr_t target, const uint8_t stub[16], const uint8_t orig[16],
                   const char *name);

// 已登记的槽位数（0 表示当前进程没有任何 hook，健康线程可以空转）。
int hh_hook_count(void);

// 检查全部槽位；必要时重装。返回当前健康（含刚重装成功）的槽位数。
int hh_hooks_check_health(void);

#ifdef __cplusplus
}
#endif

#endif // HH_HOOK_HEALTH_H
