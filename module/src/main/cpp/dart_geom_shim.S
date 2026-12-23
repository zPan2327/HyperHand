// Dart AOT 冷函数「返回值捕获」跳板（Phase 0 几何探针）。
//
// Dart AOT 用 x15 作 Dart 栈指针（不是 SP），调用方假设被调函数保持 x15 不变；
// 且 C 代码会破坏 x0-x7 / d0-d7 参数寄存器。所以：
//   入口先保存 x0-x7 / d0-d7 / x15 / x29 / x30 到本机 SP 栈帧（160 字节）；
//   调 log_in 后完整恢复所有参数与 x15，再按 Dart 调用约定进入原函数 trampoline；
//   原函数返回后记录返回值（不分配 Dart 对象、不调用 Dart 函数）；
//   恢复返回值与 x15 再 ret 回 Dart 调用方。
//
// 只用于「每次长按弹菜单才调用一次」的冷函数，避免热路径风险。

.text
.p2align 4
.hidden g_hh_orig_width
.hidden g_hh_orig_height
.hidden g_hh_orig_pos
.hidden g_hh_orig_calcinfo

.macro HH_DART_SHIM name, orig_sym, log_in_sym, log_out_sym
.global \name
.hidden \name
\name:
    stp x29, x30, [sp, #-160]!
    stp x15, x0,  [sp, #16]
    stp x1,  x2,  [sp, #32]
    stp x3,  x4,  [sp, #48]
    stp x5,  x6,  [sp, #64]
    str x7,       [sp, #80]
    stp d0,  d1,  [sp, #88]
    stp d2,  d3,  [sp, #104]
    stp d4,  d5,  [sp, #120]
    stp d6,  d7,  [sp, #136]

    // 入口参数日志：log_in(x0=x1, d0, d1)
    mov x0, x1
    bl  \log_in_sym

    // 完整恢复参数与 x15，按 Dart 调用约定进入原函数
    ldp d6,  d7,  [sp, #136]
    ldp d4,  d5,  [sp, #120]
    ldp d2,  d3,  [sp, #104]
    ldp d0,  d1,  [sp, #88]
    ldr x7,       [sp, #80]
    ldp x5,  x6,  [sp, #64]
    ldp x3,  x4,  [sp, #48]
    ldp x1,  x2,  [sp, #32]
    ldp x15, x0,  [sp, #16]
    adr x30, .Lret_\name
    adrp x16, \orig_sym
    ldr x16, [x16, :lo12:\orig_sym]
    br  x16
.Lret_\name:
    sub sp, sp, #32
    stp x0, x1, [sp, #0]
    stp d0, d1, [sp, #16]
    // 返回值原样传给 log_out（对象在 x0 / double 在 d0）
    bl  \log_out_sym
    ldp x0, x1, [sp, #0]
    ldp d0, d1, [sp, #16]
    add sp, sp, #32
    ldr x15, [sp, #16]
    ldp x29, x30, [sp], #160
    ret
.endm

// 带完整寄存器现场转储的冷函数跳板（诊断顶栏/行列表与真实宽度用）
.macro HH_DART_SHIM2 name, orig_sym, log_in_sym, log_out_sym, which
.global \name
.hidden \name
\name:
    stp x29, x30, [sp, #-160]!
    stp x15, x0,  [sp, #16]
    stp x1,  x2,  [sp, #32]
    stp x3,  x4,  [sp, #48]
    stp x5,  x6,  [sp, #64]
    str x7,       [sp, #80]
    stp d0,  d1,  [sp, #88]
    stp d2,  d3,  [sp, #104]
    stp d4,  d5,  [sp, #120]
    stp d6,  d7,  [sp, #136]

    ldr x1, [sp, #24]   // orig x0
    ldr x2, [sp, #32]   // orig x1
    ldr x3, [sp, #40]   // orig x2
    mov w0, #\which
    mov x4, x26
    mov x5, x27
    mov x6, x28
    bl  \log_in_sym

    ldp d6,  d7,  [sp, #136]
    ldp d4,  d5,  [sp, #120]
    ldp d2,  d3,  [sp, #104]
    ldp d0,  d1,  [sp, #88]
    ldr x7,       [sp, #80]
    ldp x5,  x6,  [sp, #64]
    ldp x3,  x4,  [sp, #48]
    ldp x1,  x2,  [sp, #32]
    ldp x15, x0,  [sp, #16]
    adr x30, .Lret_\name
    adrp x16, \orig_sym
    ldr x16, [x16, :lo12:\orig_sym]
    br  x16
.Lret_\name:
    sub sp, sp, #32
    stp x0, x1, [sp, #0]
    stp d0, d1, [sp, #16]
    bl  \log_out_sym
    ldp x0, x1, [sp, #0]
    ldp d0, d1, [sp, #16]
    add sp, sp, #32
    ldr x15, [sp, #16]
    ldp x29, x30, [sp], #160
    ret
.endm

HH_DART_SHIM2 hh_dart_shim_width,  g_hh_orig_width,  hh_dart_dbg_in, hh_dart_log_width,  0
HH_DART_SHIM2 hh_dart_shim_height, g_hh_orig_height, hh_dart_dbg_in, hh_dart_log_height, 1
HH_DART_SHIM hh_dart_shim_pos,      g_hh_orig_pos,      hh_dart_log_pos_in,   hh_dart_log_pos
HH_DART_SHIM hh_dart_shim_calcinfo, g_hh_orig_calcinfo, hh_dart_log_pos_in,   hh_dart_log_pos
