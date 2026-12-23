#ifndef HYPERHAND_INLINE_HOOK_H
#define HYPERHAND_INLINE_HOOK_H

#include <stdint.h>

// 在 target（函数入口）安装 inline hook：入口 16 字节改成 ldr x16,tramp; br x16，
// trampoline 保存 caller-saved 寄存器 → 调用 handler(uint64_t* regs, void* user)
// → 恢复 → 执行原 16 字节 → 跳回 target+16。
// regs 数组按 x0..x17, x29, x30 顺序保存（见 hook_handler 的说明）。
//
// 返回 0 成功，负数失败。纯观测型：原函数照常执行。
int install_inline_hook(uintptr_t target, uintptr_t handler, void *user);

#endif
