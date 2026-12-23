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

#include <android/log.h>
#include <string.h>
#include <stdio.h>
#include <elf.h>
#include <sys/mman.h>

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
                if (sh.sh_addr + sh.sh_size <= memsz)
                    scan_dart_magic(buf + sh.sh_addr, sh.sh_size, name);
            }
        }
    } else {
        LOGW("section headers not mapped (shoff=0x%lx memsz=0x%zx), skip",
             (unsigned long)eh->e_shoff, memsz);
    }

    // 兜底：扫第一个只读 PT_LOAD 段（Dart snapshot 通常在 .rodata）。
    for (int i = 0; i < eh->e_phnum; ++i) {
        const Elf64_Phdr &ph = phdrs[i];
        if (ph.p_type == PT_LOAD && (ph.p_flags & PF_R) && !(ph.p_flags & PF_W) &&
            ph.p_vaddr + ph.p_filesz <= memsz) {
            scan_dart_magic(buf + ph.p_vaddr, ph.p_filesz, "ro-PT_LOAD");
            break;
        }
    }

    // --- 验证符号 VA → 运行地址的换算，并 dump 入口机器码 ---
    // 这一步只读、不 patch，纯粹确认 base+VA 指向的是合法指令。
    // Dart AOT 函数入口典型是 "stp x29, x30, [sp, #-N]!" => 0xa9bfxxxx。
    LOGI("=== dump %d target symbols (base=0x%lx) ===", kDartSymbolCount,
         (unsigned long)base);
    for (int i = 0; i < kDartSymbolCount; ++i) {
        const DartSymbol &sym = kDartSymbols[i];
        uintptr_t addr = base + sym.va;
        if (sym.va + sym.size > memsz) {
            LOGW("SYM %-52s va=0x%x OUT OF RANGE (memsz=0x%zx)", sym.name, sym.va, memsz);
            continue;
        }
        const uint32_t *code = reinterpret_cast<const uint32_t *>(addr);
        LOGI("SYM %-52s va=0x%x -> addr=0x%lx size=%u insn0=%08x insn1=%08x insn2=%08x insn3=%08x",
             sym.name, sym.va, (unsigned long)addr, sym.size,
             code[0], code[1], code[2], code[3]);
    }

    // --- 安装观测型 inline hook ---
    // 方案 A（2026-12-19）：只启用 **一个冷函数** —— `Workspace._showShortcutMenu`
    // （长按弹出菜单入口，每次长按触发 1 次）。绝不 hook `_handlePointerDown` /
    // `_handleTapUp` 等 Flutter 手势热路径（12-02 已实证会破坏手势状态机）。
    // handler 只做只读扫描 + 打一行 `MENU_REQ ...` 日志，由 SystemUI 侧接管 UI。
    //
    // 版本保护：装之前必须核对入口 4 条指令（RELEASE-8.01.03.343 实测
    // a9bf79fd aa0f03fd d10081ef aa0303e5）。桌面升级后 VA 漂移时这里会拒绝安装，
    // 而不是把旧地址上的无辜函数改成跳板（12-19 事故复盘）。
    constexpr bool kEnableShortcutMenuHook = true;
    static volatile int s_hooked = 0;
    if (kEnableShortcutMenuHook && !s_hooked) {
        static const char *const kTargetName = "Workspace._showShortcutMenu";
        static const uint32_t kExpect[4] = {0xa9bf79fdU, 0xaa0f03fdU, 0xd10081efU, 0xaa0303e5U};
        uint32_t va = 0;
        const char *src = "static";
        // 优先运行时符号解析（桌面升级自适应）；解析不到再退回硬编码表（带精确入口校验）。
        if (rt && rt->showShortcutMenu) {
            va = rt->showShortcutMenu;
            src = "runtime";
        } else {
            for (int i = 0; i < kDartSymbolCount; ++i) {
                if (strcmp(kDartSymbols[i].name, kTargetName) == 0) {
                    va = kDartSymbols[i].va;
                    break;
                }
            }
        }
        if (va) {
            uintptr_t target = base + va;
            uint32_t got[4] = {0, 0, 0, 0};
            memcpy(got, reinterpret_cast<const void *>(target), sizeof(got));
            bool ok;
            if (strcmp(src, "runtime") == 0) {
                ok = valid_dart_entry_shape(got);
                if (!ok) {
                    LOGW("REFUSE runtime hook %s va=0x%x: bad prologue/PC-rel %08x %08x %08x %08x",
                         kTargetName, va, got[0], got[1], got[2], got[3]);
                }
            } else {
                ok = memcmp(got, kExpect, sizeof(got)) == 0;
                if (!ok) {
                    LOGW("REFUSE hook %s va=0x%x: entry mismatch "
                         "got=%08x %08x %08x %08x expect=%08x %08x %08x %08x",
                         kTargetName, va, got[0], got[1], got[2], got[3],
                         kExpect[0], kExpect[1], kExpect[2], kExpect[3]);
                }
            }
            if (ok) {
                int rc = install_inline_hook(
                    target, reinterpret_cast<uintptr_t>(&hook_handler),
                    const_cast<char *>("MENU"));
                LOGI("hook %-55s va=0x%x src=%s got=%08x %08x %08x %08x rc=%d",
                     kTargetName, va, src, got[0], got[1], got[2], got[3], rc);
            }
        } else {
            LOGW("hook %s: unresolved symbol, skip", kTargetName);
        }
        s_hooked = 1;
    }

    // 菜单关闭入口 ShortcutMenuHelper.hideOverlay：只用来通知输入探针「菜单已关闭」，
    // 支撑「长按菜单开着时再次点击宿主图标 → 关菜单并打开该 App」策略（旧 OS3 行为）。
    static volatile int s_hide_hooked = 0;
    if (!s_hide_hooked) {
        static const char *const kHideName = "ShortcutMenuHelper.hideOverlay";
        static const uint32_t kHideExpect[4] = {
                0xa9bf79fdU, 0xaa0f03fdU, 0xd10561efU, 0xf81f83b6U};
        uint32_t hva = 0;
        const char *hsrc = "static";
        if (rt && rt->hideShortcutMenuOverlay) {
            hva = rt->hideShortcutMenuOverlay;
            hsrc = "runtime";
        } else {
            hva = 0x1bfe0f0U;
        }
        if (hva) {
            uintptr_t target = base + hva;
            uint32_t got[4] = {0, 0, 0, 0};
            memcpy(got, reinterpret_cast<const void *>(target), sizeof(got));
            bool ok;
            if (strcmp(hsrc, "runtime") == 0) {
                ok = valid_dart_entry_shape(got);
            } else {
                ok = memcmp(got, kHideExpect, sizeof(got)) == 0;
            }
            if (!ok) {
                LOGW("REFUSE hide hook %s va=0x%x: bad entry %08x %08x %08x %08x",
                     kHideName, hva, got[0], got[1], got[2], got[3]);
            } else {
                int rc = install_inline_hook(
                    target, reinterpret_cast<uintptr_t>(&hook_handler),
                    const_cast<char *>("HIDE"));
                LOGI("hook %-55s va=0x%x src=%s got=%08x %08x %08x %08x rc=%d",
                     kHideName, hva, hsrc, got[0], got[1], got[2], got[3], rc);
            }
        }
        s_hide_hooked = 1;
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
