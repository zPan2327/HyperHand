// ARM64 inline hook: 入口 16 字节替换为 adr/branch 到 trampoline。
// trampoline 保存全部 x0-x30 + q0-q31 -> 调 handler(uint64_t* regs, void* user)
// -> 恢复 -> 执行原 4 条指令 -> 跳回 target+16。
//
// 修复历史：
//   2026-12-02 #1: 旧版三条 ldr literal 偏移手算全错，user/handler/target 全读错，
//     跳非法地址令 com.miui.home 反复 SIGSEGV（6 个 tombstone）。改用 adr 生成。
//   2026-12-02 #2: 只保存整数寄存器时，__android_log_print 破坏 caller-saved
//     浮点寄存器 v0-v7，Dart PointerEvent 的 dx/dy(double)变垃圾，手势链断裂
//     （hook 触发但图标点不了、长按不弹菜单）。补齐全量 q0-q31 保存恢复。
#include "inline_hook.h"
#include "hook_health.h"

#include <android/log.h>
#include <sys/mman.h>
#include <unistd.h>
#include <string.h>

#define LOG_TAG "HyperHandHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

// clang --target=aarch64-linux-android -c hooktramp.s 提取的 .text（86 words / 344 bytes）。
// 栈帧 0x300: x0-x30 @0x00-0xff, q0-q31 @0x100-0x2ff。
// 槽位（word 索引）：
//   [34] adr x1,user_slot ; [36] adr x16,handler_slot ; [38] blr x16
//   [72..75] 原 4 条指令占位（运行时填）
//   [76..79] adr x16,target_slot ; ldr ; br ; nop
//   [80] handler_slot @0x140 (quad)
//   [82] target_slot  @0x148 (quad)
//   [84] user_slot    @0x150 (quad)
static uint32_t g_tramp_template[86] = {
    0xd10c03ff, 0xa90007e0, 0xa9010fe2, 0xa90217e4,
    0xa9031fe6, 0xa90427e8, 0xa9052fea, 0xa90637ec,
    0xa9073fee, 0xa90847f0, 0xa9094ff2, 0xa90a57f4,
    0xa90b5ff6, 0xa90c67f8, 0xa90d6ffa, 0xa90e77fc,
    0xf9007bfe, 0xad0807e0, 0xad090fe2, 0xad0a17e4,
    0xad0b1fe6, 0xad0c27e8, 0xad0d2fea, 0xad0e37ec,
    0xad0f3fee, 0xad1047f0, 0xad114ff2, 0xad1257f4,
    0xad135ff6, 0xad1467f8, 0xad156ffa, 0xad1677fc,
    0xad177ffe, 0x910003e0, 0x10000641, 0xf9400021,
    0x10000590, 0xf9400210, 0xd63f0200, 0xad4807e0,
    0xad490fe2, 0xad4a17e4, 0xad4b1fe6, 0xad4c27e8,
    0xad4d2fea, 0xad4e37ec, 0xad4f3fee, 0xad5047f0,
    0xad514ff2, 0xad5257f4, 0xad535ff6, 0xad5467f8,
    0xad556ffa, 0xad5677fc, 0xad577ffe, 0xa94007e0,
    0xa9410fe2, 0xa94217e4, 0xa9431fe6, 0xa94427e8,
    0xa9452fea, 0xa94637ec, 0xa9473fee, 0xa94847f0,
    0xa9494ff2, 0xa94a57f4, 0xa94b5ff6, 0xa94c67f8,
    0xa94d6ffa, 0xa94e77fc, 0xf9407bfe, 0x910c03ff,
    0x00000000, 0x00000000, 0x00000000, 0x00000000,
    0x100000d0, 0xf9400210, 0xd61f0200, 0xd503201f,
    0x00000000, 0x00000000, 0x00000000, 0x00000000,
    0x00000000, 0x00000000,
};

// 判断 ARM64 指令是否 PC 相对引用（搬到 trampoline 后会跳错）。
static bool is_pc_relative(uint32_t w) {
    if ((w & 0x1f000000U) == 0x10000000U) return true; // adr/adrp
    if ((w & 0x3b000000U) == 0x18000000U) return true; // ldr/ldrsw/prfm (literal)
    if ((w & 0x3f000000U) == 0x1c000000U) return true; // ldr (literal, SIMD/FP)
    if ((w & 0x7c000000U) == 0x14000000U) return true; // b / bl
    if ((w & 0xff000010U) == 0x54000000U) return true; // b.cond
    if ((w & 0x7e000000U) == 0x34000000U) return true; // cbz / cbnz
    if ((w & 0x7e000000U) == 0x36000000U) return true; // tbz / tbnz
    return false;
}

int install_inline_hook(uintptr_t target, uintptr_t handler, void *user) {
    long ps = sysconf(_SC_PAGESIZE);
    if (ps <= 0) ps = 4096;

    uintptr_t page = target & ~(uintptr_t)(ps - 1);
    if (mprotect(reinterpret_cast<void *>(page), (size_t)ps,
                 PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        LOGW("mprotect target 0x%lx failed", (unsigned long)page);
        return -2;
    }
    uint32_t orig[4];
    memcpy(orig, reinterpret_cast<const void *>(target), sizeof(orig));
    for (int i = 0; i < 4; ++i) {
        if (is_pc_relative(orig[i])) {
            LOGW("REFUSE hook target=0x%lx: orig[%d]=%08x PC-relative",
                 (unsigned long)target, i, orig[i]);
            return -3;
        }
    }

    void *mem = mmap(nullptr, (size_t)ps, PROT_READ | PROT_WRITE,
                     MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (mem == MAP_FAILED) { LOGW("mmap tramp failed"); return -1; }
    memcpy(mem, g_tramp_template, sizeof(g_tramp_template));
    uint32_t *tramp = static_cast<uint32_t *>(mem);

    memcpy(&tramp[72], orig, sizeof(orig));            // 原 4 条指令 @word[72..75]

    uint64_t handler_addr = handler;
    uint64_t target_addr = target + 16;
    uint64_t user_addr = reinterpret_cast<uint64_t>(user);
    memcpy(&tramp[80], &handler_addr, 8);              // handler_slot @0x140
    memcpy(&tramp[82], &target_addr, 8);               // target_slot  @0x148
    memcpy(&tramp[84], &user_addr, 8);                 // user_slot    @0x150
    __builtin___clear_cache(reinterpret_cast<char *>(mem),
                            reinterpret_cast<char *>(mem) + sizeof(g_tramp_template));

    if (mprotect(mem, (size_t)ps, PROT_READ | PROT_EXEC) != 0) {
        LOGW("mprotect tramp RX failed");
    }

    uint64_t tramp_addr = reinterpret_cast<uint64_t>(mem);
    uint32_t stub[4] = {
        0x58000050, 0xd61f0200,                        // ldr x16,#8 ; br x16
        static_cast<uint32_t>(tramp_addr & 0xffffffff),
        static_cast<uint32_t>(tramp_addr >> 32),
    };
    memcpy(reinterpret_cast<void *>(target), stub, sizeof(stub));
    __builtin___clear_cache(reinterpret_cast<char *>(target),
                            reinterpret_cast<char *>(target) + sizeof(stub));

    const char *tag = (user && *(const char *)user) ? (const char *)user : "inline";
    hh_hook_track(target, reinterpret_cast<const uint8_t *>(stub),
                  reinterpret_cast<const uint8_t *>(orig), tag);

    LOGI("installed hook target=0x%lx tramp=0x%lx handler=0x%lx user=0x%lx "
         "orig=%08x %08x %08x %08x",
         (unsigned long)target, (unsigned long)tramp_addr, (unsigned long)handler,
         (unsigned long)user_addr, orig[0], orig[1], orig[2], orig[3]);
    return 0;
}
