#include "shape_resolver.h"

#include "runtime_resolver.h"

#include <android/log.h>
#include <elf.h>
#include <stdlib.h>
#include <string.h>

#define LOG_TAG "HyperHandShape"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kMaxSegments = 16;

// 桌面 workspace 触摸入口的日志字面量（Rust format_args 片段）。
constexpr char kSceneLiteral[] = "PlatformScene on_motion_event, ui_token:";
constexpr uint32_t kMaxCandidates = 2;

struct TextSeg {
    uint64_t vaddr;
    uint64_t off;
    uint64_t filesz;
    uint32_t flags;
};

inline uint32_t rd32(const uint8_t *p) {
    uint32_t v;
    memcpy(&v, p, 4);
    return v;
}

bool read_seg(const uint8_t *elf, uint64_t size, const TextSeg &s, uint64_t va,
              void *out, size_t n) {
    if (va < s.vaddr || n > s.filesz || va - s.vaddr > s.filesz - n) return false;
    uint64_t off = s.off + (va - s.vaddr);
    if (off > size || n > size - off) return false;
    memcpy(out, elf + off, n);
    return true;
}

bool va_to_off(const TextSeg *segs, int nsegs, uint64_t va, size_t need, uint64_t *out) {
    for (int i = 0; i < nsegs; ++i) {
        const TextSeg &s = segs[i];
        if (va < s.vaddr) continue;
        uint64_t rel = va - s.vaddr;
        if (rel <= s.filesz && need <= s.filesz - rel) {
            *out = s.off + rel;
            return true;
        }
    }
    return false;
}

int64_t sign_extend(uint64_t v, int bits) {
    uint64_t m = 1ULL << (bits - 1);
    return (int64_t)((v ^ m) - m);
}

bool decode_adrp(uint64_t pc, uint32_t w, uint64_t *page) {
    if ((w & 0x9f000000U) != 0x90000000U) return false;
    int64_t immlo = (int64_t)((w >> 29) & 3U);
    int64_t immhi = (int64_t)((w >> 5) & 0x7ffffU);
    int64_t imm = (immhi << 2) | immlo;
    if (imm & (1 << 20)) imm -= (1 << 21);
    *page = (uint64_t)((int64_t)(pc & ~0xfffULL) + (imm << 12));
    return true;
}

// 被调函数（PlatformScene on_motion_event 包装）内必须出现 ADRP+ADD 指向日志字面量附近。
bool callee_references_literal(const uint8_t *elf, uint64_t size, const TextSeg *segs,
                               int nsegs, uint64_t callee, const uint64_t *literal_vas,
                               int nlit) {
    for (int i = 0; i < nsegs; ++i) {
        const TextSeg &s = segs[i];
        if (!(s.flags & PF_X)) continue;
        if (callee < s.vaddr || callee - s.vaddr > s.filesz || s.filesz - (callee - s.vaddr) < 16)
            continue;
        uint64_t max_len = s.filesz - (callee - s.vaddr);
        if (max_len > 0x800) max_len = 0x800;
        for (uint64_t d = 0; d + 8 <= max_len; d += 4) {
            uint64_t pc = callee + d;
            uint64_t off = 0;
            if (!va_to_off(segs, nsegs, pc, 8, &off) || off + 8 > size) break;
            uint32_t w0 = rd32(elf + off);
            uint32_t w1 = rd32(elf + off + 4);
            uint64_t page = 0;
            if (!decode_adrp(pc, w0, &page)) continue;
            if ((w1 & 0xff800000U) != 0x91000000U) continue; // ADD (immediate)
            uint64_t imm12 = (w1 >> 10) & 0xfffU;
            if ((w1 >> 22) & 1U) imm12 <<= 12;
            uint64_t target = page + imm12;
            for (int k = 0; k < nlit; ++k) {
                uint64_t lit = literal_vas[k];
                if (target + 4 >= lit && target <= lit + 4) return true;
            }
        }
    }
    return false;
}

} // namespace

extern "C" uint32_t hh_resolve_launcher_touch_shape(void) {
    size_t size = 0;
    uint8_t *elf = hh_read_apk_entry("lib/arm64-v8a/libapp_launcher.so", &size);
    if (!elf) {
        LOGW("read libapp_launcher.so from apk failed");
        return 0;
    }
    uint32_t result = 0;
    TextSeg segs[kMaxSegments];
    int nsegs = 0;
    uint64_t lit_vas[8];
    int nlit = 0;

    if (size < sizeof(Elf64_Ehdr)) goto done;
    {
        const Elf64_Ehdr *eh = reinterpret_cast<const Elf64_Ehdr *>(elf);
        if (memcmp(eh->e_ident, ELFMAG, SELFMAG) != 0 || eh->e_ident[EI_CLASS] != ELFCLASS64 ||
            eh->e_ident[EI_DATA] != ELFDATA2LSB || eh->e_machine != EM_AARCH64) {
            LOGW("not arm64 ELF64 LE");
            goto done;
        }
        if (eh->e_phnum == 0 || eh->e_phentsize != sizeof(Elf64_Phdr) ||
            eh->e_phoff > size ||
            (uint64_t)eh->e_phnum * sizeof(Elf64_Phdr) > size - eh->e_phoff) {
            LOGW("bad program header table");
            goto done;
        }
        for (int i = 0; i < eh->e_phnum && nsegs < kMaxSegments; ++i) {
            const Elf64_Phdr *ph = reinterpret_cast<const Elf64_Phdr *>(
                elf + eh->e_phoff + (uint64_t)i * sizeof(Elf64_Phdr));
            if (ph->p_type != PT_LOAD || ph->p_filesz == 0) continue;
            if (ph->p_offset > size || ph->p_filesz > size - ph->p_offset) continue;
            segs[nsegs++] = TextSeg{ph->p_vaddr, ph->p_offset, ph->p_filesz, ph->p_flags};
        }
    }
    if (nsegs == 0) goto done;

    // 1) 在可读段里找日志字面量。
    {
        const size_t lit_len = sizeof(kSceneLiteral) - 1;
        for (int i = 0; i < nsegs && nlit < 8; ++i) {
            const TextSeg &s = segs[i];
            if (!(s.flags & PF_R) || (s.flags & PF_X) || s.filesz < lit_len) continue;
            const uint8_t *p = elf + s.off;
            for (uint64_t j = 0; j + lit_len <= s.filesz && nlit < 8; ++j) {
                if (p[j] != (uint8_t)kSceneLiteral[0]) continue;
                if (memcmp(p + j, kSceneLiteral, lit_len) != 0) continue;
                lit_vas[nlit++] = s.vaddr + j;
                j += lit_len - 1;
            }
        }
        if (nlit == 0) {
            LOGW("scene log literal not found");
            goto done;
        }
    }

    // 2) 扫描可执行段：入口 10 条指令形状 + 第 10 条 BL 到引用日志字面量的函数。
    {
        uint32_t matches = 0;
        uint64_t candidate = 0;
        for (int i = 0; i < nsegs; ++i) {
            const TextSeg &s = segs[i];
            if (!(s.flags & PF_X) || s.filesz < 40) continue;
            for (uint64_t pc = s.vaddr; pc + 40 <= s.vaddr + s.filesz; pc += 4) {
                uint64_t off = 0;
                if (!va_to_off(segs, nsegs, pc, 40, &off) || off + 40 > size) break;
                uint32_t w[10];
                for (int k = 0; k < 10; ++k) w[k] = rd32(elf + off + (uint64_t)k * 4);
                if ((w[0] & 0xffc003ffU) != 0xd10003ffU) continue; // sub sp, sp, #imm
                if ((w[1] & 0xffc07fffU) != 0xa9007bfdU) continue; // stp x29,x30,[sp,#imm]
                if ((w[2] & 0xffc0ffffU) != 0xa9005ff8U) continue; // stp x24,x23
                if ((w[3] & 0xffc0ffffU) != 0xa90057f6U) continue; // stp x22,x21
                if ((w[4] & 0xffc0ffffU) != 0xa9004ff4U) continue; // stp x20,x19
                if ((w[5] & 0xffc003ffU) != 0x910003fdU) continue; // add x29, sp, #imm
                if (w[6] != 0xaa0203e1U) continue;                 // mov x1, x2
                if (w[7] != 0xaa0203f3U) continue;                 // mov x19, x2
                if (w[8] != 0xaa0003f4U) continue;                 // mov x20, x0
                if ((w[9] & 0xfc000000U) != 0x94000000U) continue; // bl #imm
                int64_t imm = sign_extend(w[9] & 0x03ffffffU, 26);
                int64_t callee = (int64_t)(pc + 36) + imm * 4;
                if (callee <= 0) continue;
                if (!callee_references_literal(elf, size, segs, nsegs, (uint64_t)callee,
                                               lit_vas, nlit)) {
                    continue;
                }
                ++matches;
                if (matches == 1) candidate = pc;
                if (matches >= kMaxCandidates) break;
            }
            if (matches >= kMaxCandidates) break;
        }
        if (matches != 1) {
            LOGW("shape candidates=%u -> fail-closed", matches);
            goto done;
        }
        uint64_t min_vaddr = segs[0].vaddr;
        for (int i = 1; i < nsegs; ++i)
            if (segs[i].vaddr < min_vaddr) min_vaddr = segs[i].vaddr;
        uint64_t rva = candidate - min_vaddr;
        if (rva > 0xffffffffULL) {
            LOGW("candidate rva overflow");
            goto done;
        }
        result = (uint32_t)rva;
        LOGI("shape resolved on_motion_event_v2 rva=0x%x", result);
    }

done:
    free(elf);
    return result;
}
