// libapp.so 深度探测：直接从进程内存读 ELF 结构 + Dart AOT snapshot 头。
//
// 关键点：libapp.so 是 Android 从 APK 里直接 mmap 的，
// dlpi_name 形如 base.apk!/lib/arm64-v8a/libapp.so —— 这个路径 open() 打不开。
// 但 so 的 ELF 头就在加载基址 base 处（第一个 PT_LOAD 的 vaddr=0），
// 所以直接从内存读即可。

#include "libapp_probe.h"
#include "dart_symbols.h"
#include "inline_hook.h"
#include "runtime_resolver.h"
#include "safe_mem.h"

#include <android/log.h>
#include <string.h>
#include <stdio.h>
#include <elf.h>
#include <sys/mman.h>
#include <sys/system_properties.h>

extern "C" void hook_handler(uint64_t *regs, void *user);
void launcher_dart_geom_install(uintptr_t base);

#define LOG_TAG "HyperHandProbe"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

// 与 inline_hook.cpp 保持一致的 PC 相对检测（含 ldr literal 类）。
static bool is_pc_rel(uint32_t w) {
    if ((w & 0x1f000000U) == 0x10000000U) return true; // adr/adrp
    if ((w & 0x3b000000U) == 0x18000000U) return true; // ldr/ldrsw/prfm literal
    if ((w & 0x3f000000U) == 0x1c000000U) return true; // ldr literal SIMD
    if ((w & 0x7c000000U) == 0x14000000U) return true; // b / bl
    if ((w & 0xff000010U) == 0x54000000U) return true; // b.cond
    if ((w & 0x7e000000U) == 0x34000000U) return true; // cbz / cbnz
    if ((w & 0x7e000000U) == 0x36000000U) return true; // tbz / tbnz
    return false;
}

// Dart AOT 函数典型序言：stp x29,x30,[sp,#-imm]! ; mov x29,sp ;
// sub x15,x15,#imm（Dart 栈指针）；且 4 条原指令无 PC 相对引用（trampoline 搬迁安全）。
static bool valid_dart_entry_shape(const uint32_t w[4]) {
    if ((w[0] & 0xffc07fffU) != 0xa98079fdU) return false;
    if (w[1] != 0xaa0f03fdU) return false;
    if ((w[2] & 0xffc003ffU) != 0xd10001efU) return false;
    for (int i = 0; i < 4; ++i) if (is_pc_rel(w[i])) return false;
    return true;
}

static const uint32_t kDartSnapshotMagic = 0xF5F5FFFB;
static const uint32_t kDartSnapshotMagicBe = 0xFBFFF5F5;

// 静态符号表 dump 默认关闭：表里的 VA 来自旧版桌面，升级后可能已漂进
// PT_LOAD 之间的 PROT_NONE 空洞，逐条解引用会直接把桌面进程带走。
// 需要排障时用 setprop debug.hh.sym 1 打开；打开后每条仍走 hh_safe_read 校验。
static bool sym_dump_enabled() {
    char prop[PROP_VALUE_MAX] = {0};
    __system_property_get("debug.hh.sym", prop);
    return prop[0] == '1';
}

// 在内存里找 Dart snapshot magic。
static void scan_dart_magic(const uint8_t *data, size_t len, const char *label) {
    if (!data || len < 4) return;
    int found = 0;
    for (size_t i = 0; i + 4 <= len; ++i) {
        uint32_t v;
        memcpy(&v, data + i, 4);
        if (v == kDartSnapshotMagic || v == kDartSnapshotMagicBe) {
            char hex[80] = {0};
            size_t n = len - i < 16 ? len - i : 16;
            for (size_t j = 0; j < n; ++j)
                snprintf(hex + j * 3, sizeof(hex) - j * 3, "%02x ", data[i + j]);
            LOGI("[%s] dart magic @off=0x%zx (addr=0x%lx) bytes=%s",
                 label, i, (unsigned long)(data - 0 + i), hex);
            if (++found >= 8) break;
        }
    }
    if (found == 0) LOGI("[%s] no dart magic", label);
}

void probe_libapp(uintptr_t base, size_t memsz) {
    LOGI("=== probe begin base=0x%lx memsz=0x%zx ===", (unsigned long)base, memsz);
    const HhRuntimeTargets *rt = hh_runtime_resolve_once();
    if (rt) {
        LOGI("runtime syms: ready=%d show=0x%x hide=0x%x width=0x%x height=0x%x pos=0x%x calcinfo=0x%x motionV2=0x%x(%u)",
             rt->ready, rt->showShortcutMenu, rt->hideShortcutMenuOverlay,
             rt->calcAdaptiveMenuWidth,
             rt->getVisualHeight, rt->calcShortcutMenuPositionAtPoint,
             rt->calcPositionInfo, rt->motionV2Rva, rt->motionV2Size);
    }
    // 诊断性扫描（dart magic / 静态符号表）默认关闭；整段只读扫描开销不小，
    // 且静态 VA 已不可信，需要时用 setprop debug.hh.sym 1 打开。
    const bool dbg_sym = sym_dump_enabled();

    const uint8_t *buf = reinterpret_cast<const uint8_t *>(base);
    const Elf64_Ehdr *eh = reinterpret_cast<const Elf64_Ehdr *>(buf);
    if (memsz < sizeof(Elf64_Ehdr) || memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0) {
        LOGW("base is not ELF (ident=%02x %02x %02x %02x)",
             buf[0], buf[1], buf[2], buf[3]);
        return;
    }
    LOGI("ELF: type=%d machine=%d phoff=%lu phentsize=%u phnum=%u shoff=%lu shentsize=%u shnum=%u shstrndx=%u",
         eh->e_type, eh->e_machine, (unsigned long)eh->e_phoff, eh->e_phentsize,
         eh->e_phnum, (unsigned long)eh->e_shoff, eh->e_shentsize, eh->e_shnum,
         eh->e_shstrndx);

    // program headers 一定在第一个 PT_LOAD（文件 offset 0）里，内存可读。
    if (eh->e_phoff + eh->e_phnum * eh->e_phentsize > memsz) {
        LOGW("phdr out of range");
        return;
    }
    const Elf64_Phdr *phdrs = reinterpret_cast<const Elf64_Phdr *>(buf + eh->e_phoff);
    for (int i = 0; i < eh->e_phnum; ++i) {
        const Elf64_Phdr &ph = phdrs[i];
        if (ph.p_type == PT_LOAD) {
            LOGI("PT_LOAD[%d] flags=%d off=0x%lx vaddr=0x%lx filesz=0x%lx memsz=0x%lx"
                 " -> 0x%lx-0x%lx",
                 i, ph.p_flags, (unsigned long)ph.p_offset, (unsigned long)ph.p_vaddr,
                 (unsigned long)ph.p_filesz, (unsigned long)ph.p_memsz,
                 (unsigned long)(base + ph.p_vaddr),
                 (unsigned long)(base + ph.p_vaddr + ph.p_memsz));
        }
    }

    // section header 表通常在文件尾部，可能落在最后一个 PT_LOAD 里。
    // 只有落在已映射范围内才敢读。
    if (eh->e_shoff && eh->e_shnum && eh->e_shentsize == sizeof(Elf64_Shdr) &&
        eh->e_shoff + eh->e_shnum * eh->e_shentsize <= memsz) {
        const Elf64_Shdr *shdrs = reinterpret_cast<const Elf64_Shdr *>(buf + eh->e_shoff);
        const char *names = nullptr;
        if (eh->e_shstrndx < eh->e_shnum &&
            shdrs[eh->e_shstrndx].sh_offset + shdrs[eh->e_shstrndx].sh_size <= memsz) {
            names = reinterpret_cast<const char *>(buf + shdrs[eh->e_shstrndx].sh_offset);
        }
        for (int i = 0; i < eh->e_shnum; ++i) {
            const Elf64_Shdr &sh = shdrs[i];
            const char *name = names ? (names + sh.sh_name) : "?";
            if (strcmp(name, ".text") == 0 || strcmp(name, ".rodata") == 0 ||
                strcmp(name, ".data") == 0 || strstr(name, "dart") ||
                strstr(name, "snapshot") || strstr(name, ".bss") ||
                strstr(name, "aot")) {
                LOGI("SECTION %-20s type=%u flags=0x%lx off=0x%lx addr=0x%lx size=0x%lx -> 0x%lx",
                     name, sh.sh_type, (unsigned long)sh.sh_flags,
                     (unsigned long)sh.sh_offset, (unsigned long)sh.sh_addr,
                     (unsigned long)sh.sh_size, (unsigned long)(base + sh.sh_addr));
                if (dbg_sym && sh.sh_addr + sh.sh_size <= memsz &&
                    hh_is_readable(base + sh.sh_addr, sh.sh_size))
                    scan_dart_magic(buf + sh.sh_addr, sh.sh_size, name);
            }
        }
    } else {
        LOGW("section headers not mapped (shoff=0x%lx memsz=0x%zx), skip",
             (unsigned long)eh->e_shoff, memsz);
    }

    // 兜底：扫第一个只读 PT_LOAD 段（Dart snapshot 通常在 .rodata）。
    if (dbg_sym) {
        for (int i = 0; i < eh->e_phnum; ++i) {
            const Elf64_Phdr &ph = phdrs[i];
            if (ph.p_type == PT_LOAD && (ph.p_flags & PF_R) && !(ph.p_flags & PF_W) &&
                ph.p_vaddr + ph.p_filesz <= memsz && ph.p_filesz > 0 &&
                hh_is_readable(base + ph.p_vaddr, ph.p_filesz)) {
                scan_dart_magic(buf + ph.p_vaddr, ph.p_filesz, "ro-PT_LOAD");
                break;
            }
        }
    }

    // --- 调试用：dump 静态表 VA 入口机器码（默认关闭） ---
    // 只读、不 patch。memsz 是全部 PT_LOAD 的总跨度（含段间空洞），所以
    // 「va+size <= memsz」并不代表可读，读取前必须由 hh_safe_read 查映射。
    if (dbg_sym) {
        LOGI("=== dump %d target symbols (base=0x%lx) ===", kDartSymbolCount,
             (unsigned long)base);
        for (int i = 0; i < kDartSymbolCount; ++i) {
            const DartSymbol &sym = kDartSymbols[i];
            uintptr_t addr = base + sym.va;
            if ((uint64_t)sym.va + sym.size > memsz) {
                LOGW("SYM %-52s va=0x%x OUT OF RANGE (memsz=0x%zx)", sym.name, sym.va, memsz);
                continue;
            }
            uint32_t code[4] = {0, 0, 0, 0};
            if (!hh_safe_read(addr, code, sizeof(code))) {
                LOGW("SYM %-52s va=0x%x addr=0x%lx UNMAPPED (skip)",
                     sym.name, sym.va, (unsigned long)addr);
                continue;
            }
            LOGI("SYM %-52s va=0x%x -> addr=0x%lx size=%u insn0=%08x insn1=%08x insn2=%08x insn3=%08x",
                 sym.name, sym.va, (unsigned long)addr, sym.size,
                 code[0], code[1], code[2], code[3]);
        }
    }

    // --- 安装观测型 inline hook ---
    // 方案 A（2026-12-19）：只启用 **一个冷函数** —— `Workspace._showShortcutMenu`
    // （长按弹出菜单入口，每次长按触发 1 次）。绝不 hook `_handlePointerDown` /
    // `_handleTapUp` 等 Flutter 手势热路径（12-02 已实证会破坏手势状态机）。
    // handler 只做只读扫描 + 打一行 `MENU_REQ ...` 日志，由 SystemUI 侧接管 UI。
    //
    // 版本保护：只使用运行时 .gnu_debugdata 解析出的 VA（桌面升级自适应），
    // 解析不到直接跳过 —— 不再用旧版静态表兜底，因为旧 VA 在新版 libapp.so 里
    // 可能已漂移到 PROT_NONE 空洞或别的函数上（读会 SIGSEGV，写会把无辜函数改坏）。
    // 装之前仍用 valid_dart_entry_shape 校验入口 4 条指令形状。
    constexpr bool kEnableShortcutMenuHook = true;
    static volatile int s_hooked = 0;
    if (kEnableShortcutMenuHook && !s_hooked) {
        static const char *const kTargetName = "Workspace._showShortcutMenu";
        s_hooked = 1;
        uint32_t va = (rt && rt->showShortcutMenu) ? rt->showShortcutMenu : 0;
        if (va) {
            uintptr_t target = base + va;
            uint32_t got[4] = {0, 0, 0, 0};
            if (!hh_safe_read(target, got, sizeof(got))) {
                LOGW("REFUSE runtime hook %s va=0x%x: target unmapped", kTargetName, va);
            } else if (!valid_dart_entry_shape(got)) {
                LOGW("REFUSE runtime hook %s va=0x%x: bad prologue/PC-rel %08x %08x %08x %08x",
                     kTargetName, va, got[0], got[1], got[2], got[3]);
            } else {
                int rc = install_inline_hook(
                    target, reinterpret_cast<uintptr_t>(&hook_handler),
                    const_cast<char *>("MENU"));
                LOGI("hook %-55s va=0x%x src=runtime got=%08x %08x %08x %08x rc=%d",
                     kTargetName, va, got[0], got[1], got[2], got[3], rc);
            }
        } else {
            LOGW("hook %s: runtime symbol unresolved, skip (fail-closed)", kTargetName);
        }
    }

    // 菜单关闭入口 ShortcutMenuHelper.hideOverlay：只用来通知输入探针「菜单已关闭」，
    // 支撑「长按菜单开着时再次点击宿主图标 → 关菜单并打开该 App」策略（旧 OS3 行为）。
    static volatile int s_hide_hooked = 0;
    if (!s_hide_hooked) {
        static const char *const kHideName = "ShortcutMenuHelper.hideOverlay";
        s_hide_hooked = 1;
        uint32_t hva = (rt && rt->hideShortcutMenuOverlay) ? rt->hideShortcutMenuOverlay : 0;
        if (hva) {
            uintptr_t target = base + hva;
            uint32_t got[4] = {0, 0, 0, 0};
            if (!hh_safe_read(target, got, sizeof(got))) {
                LOGW("REFUSE hide hook %s va=0x%x: target unmapped", kHideName, hva);
            } else if (!valid_dart_entry_shape(got)) {
                LOGW("REFUSE hide hook %s va=0x%x: bad entry %08x %08x %08x %08x",
                     kHideName, hva, got[0], got[1], got[2], got[3]);
            } else {
                int rc = install_inline_hook(
                    target, reinterpret_cast<uintptr_t>(&hook_handler),
                    const_cast<char *>("HIDE"));
                LOGI("hook %-55s va=0x%x src=runtime got=%08x %08x %08x %08x rc=%d",
                     kHideName, hva, got[0], got[1], got[2], got[3], rc);
            }
        } else {
            LOGW("hide hook %s: runtime symbol unresolved, skip (fail-closed)", kHideName);
        }
    }

    // Phase 0 / U3：原生菜单几何返回捕获（冷函数：calcAdaptiveMenuWidth /
    // getVisualHeight / calcShortcutMenuPositionAtPoint）。只读日志，不改返回值。
    static volatile int s_geom_installed = 0;
    if (!s_geom_installed) {
        s_geom_installed = 1;
        launcher_dart_geom_install(base);
    }

    LOGI("=== probe end ===");
}
