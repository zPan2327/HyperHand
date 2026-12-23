// Dart AOT 冷函数几何探针（Phase 0 / U3）：捕获原生菜单的面板宽高与定位返回对象。
//
// 目标（当前桌面 RELEASE-8.01.03.343，libapp.so）：
//   - ShortcutMenuUtils.calcAdaptiveMenuWidth            RVA 0x13a1bc8 -> double d0（菜单宽度 px）
//   - ShortcutMenuUtils.getVisualHeight                  RVA 0x139f270 -> double d0（菜单内容总高度 px）
//   - ShortcutMenuUtils.calcShortcutMenuPositionAtPoint  RVA 0x139ef24 -> x0 PositionInfo 对象
//       （入参：x1=Offset 锚点, d0=总高度, d1=宽度 —— 由调用点 0x1d40c08..0x1d40c14 反汇编确认）
//
// 安装前逐个比对入口 4 指令指纹；不匹配则拒绝（fail-closed）。只读日志，不修改返回值。
// 可用 debug.hh.geom=0 临时关闭安装。

#include <android/log.h>
#include <elf.h>
#include <pthread.h>
#include <stdint.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/syscall.h>
#include <sys/uio.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>
#include <atomic>

#include "runtime_resolver.h"

#define LOG_TAG "HyperHandGeom"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

extern "C" {
void *g_hh_orig_width = nullptr;
void *g_hh_orig_height = nullptr;
void *g_hh_orig_pos = nullptr;
void *g_hh_orig_calcinfo = nullptr;
void hh_dart_shim_width(void);
void hh_dart_shim_height(void);
void hh_dart_shim_pos(void);
void hh_dart_shim_calcinfo(void);
void hh_dart_dbg_in(int which, uint64_t ox0, uint64_t ox1, uint64_t ox2,
                    uint64_t x26, uint64_t x27, uint64_t x28);
}

namespace {

static std::atomic<uint32_t> g_log_count{0};

// ---- 与触摸探针共享的菜单几何状态（跨线程：Dart UI 线程写，主线程读） ----
static std::atomic<uint64_t> g_st_w{0};
static std::atomic<uint64_t> g_st_h{0};
static std::atomic<uint64_t> g_st_x{0};
static std::atomic<uint64_t> g_st_y{0};
static std::atomic<uint32_t> g_st_mask{0};
static std::atomic<bool> g_st_logged{false};
// 从 ShortcutMenuGetXController 运行时读出的真实布局元数据
static std::atomic<int> g_st_real_w_bits{0};   // 面板真实宽度（逻辑像素，float 位模式）
static std::atomic<int> g_st_top_n{0};         // 顶栏真实按钮数
static std::atomic<int> g_st_rows{0};          // 列表真实行数
static std::atomic<int> g_st_row_h[8];         // 各行真实高度（逻辑像素，默认 0=44）

static uint64_t d2u(double v) {
    uint64_t u = 0;
    memcpy(&u, &v, 8);
    return u;
}

static double u2d(uint64_t u) {
    double v = 0;
    memcpy(&v, &u, 8);
    return v;
}

static void geom_maybe_ready() {
    if ((g_st_mask.load(std::memory_order_acquire) & 7u) != 7u) return;
    if (g_st_logged.exchange(true, std::memory_order_acq_rel)) return;
    int top_n = g_st_top_n.load(std::memory_order_acquire);
    int rows = g_st_rows.load(std::memory_order_acquire);
    char rh[96];
    size_t pos = 0;
    rh[0] = 0;
    for (int i = 0; i < rows && i < 8; ++i) {
        int h = g_st_row_h[i].load(std::memory_order_acquire);
        int n = snprintf(rh + pos, sizeof(rh) - pos, "%s%d", i ? "," : "", h > 0 ? h : 44);
        if (n <= 0 || (size_t)n >= sizeof(rh) - pos) break;
        pos += (size_t)n;
    }
    LOGI("GEOM READY w=%.2f h=%.2f x=%.2f y=%.2f topN=%d rows=%d rh=%s",
         u2d(g_st_w.load(std::memory_order_acquire)),
         u2d(g_st_h.load(std::memory_order_acquire)),
         u2d(g_st_x.load(std::memory_order_acquire)),
         u2d(g_st_y.load(std::memory_order_acquire)),
         top_n, rows, rh);
}

// slot: 0=width, 1=height, 2=pos(x,y)
static void geom_store(int slot, double a, double b) {
    if (slot == 0) {
        g_st_w.store(d2u(a), std::memory_order_release);
        g_st_mask.fetch_or(1u, std::memory_order_acq_rel);
    } else if (slot == 1) {
        g_st_h.store(d2u(a), std::memory_order_release);
        g_st_mask.fetch_or(2u, std::memory_order_acq_rel);
    } else {
        g_st_x.store(d2u(a), std::memory_order_release);
        g_st_y.store(d2u(b), std::memory_order_release);
        g_st_mask.fetch_or(4u, std::memory_order_acq_rel);
    }
    geom_maybe_ready();
}

static void *make_call_trampoline(uintptr_t target, const uint32_t orig[4]) {
    long ps = sysconf(_SC_PAGESIZE);
    if (ps <= 0) ps = 4096;
    void *mem = mmap(nullptr, (size_t)ps, PROT_READ | PROT_WRITE,
                     MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
    if (mem == MAP_FAILED) return nullptr;
    uint32_t *w = static_cast<uint32_t *>(mem);
    memcpy(w, orig, 16);
    w[4] = 0x58000050U; // ldr x16, #8
    w[5] = 0xd61f0200U; // br x16
    uint64_t back = (uint64_t)(target + 16);
    memcpy(&w[6], &back, 8);
    __builtin___clear_cache((char *)mem, (char *)mem + 32);
    if (mprotect(mem, (size_t)ps, PROT_READ | PROT_EXEC) != 0) {
        LOGW("mprotect trampoline RX failed");
        munmap(mem, (size_t)ps);
        return nullptr;
    }
    return mem;
}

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

static bool valid_dart_entry_shape(const uint32_t w[4]) {
    if ((w[0] & 0xffc07fffU) != 0xa98079fdU) return false;
    if (w[1] != 0xaa0f03fdU) return false;
    if ((w[2] & 0xffc003ffU) != 0xd10001efU) return false;
    for (int i = 0; i < 4; ++i) if (is_pc_rel(w[i])) return false;
    return true;
}

static int patch_entry(uintptr_t target, uintptr_t replacement, const uint32_t *expect) {
    if (expect) {
        uint32_t got[4] = {0, 0, 0, 0};
        memcpy(got, (const void *)target, 16);
        if (memcmp(got, expect, 16) != 0) {
            LOGW("REFUSE geom hook target=0x%lx entry mismatch got=%08x %08x %08x %08x",
                 (unsigned long)target, got[0], got[1], got[2], got[3]);
            return -1;
        }
    }
    long ps = sysconf(_SC_PAGESIZE);
    if (ps <= 0) ps = 4096;
    uintptr_t page = target & ~(uintptr_t)(ps - 1);
    uintptr_t end = (target + 16 + (uintptr_t)ps - 1) & ~(uintptr_t)(ps - 1);
    if (mprotect((void *)page, (size_t)(end - page), PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        LOGW("mprotect geom target page 0x%lx failed", (unsigned long)page);
        return -2;
    }
    uint32_t stub[4] = {
        0x58000050U, 0xd61f0200U,
        (uint32_t)(replacement & 0xffffffffULL),
        (uint32_t)(replacement >> 32),
    };
    memcpy((void *)target, stub, 16);
    __builtin___clear_cache((char *)target, (char *)target + 16);
    return 0;
}

} // namespace

extern "C" void hh_dart_log_in_empty(void *unused_x1, double d0, double d1) {
    (void)unused_x1; (void)d0; (void)d1;
}

// ---- 运行时结构诊断（只读，process_vm_readv 安全读，不向 Dart 堆写任何东西） ----
static bool dbg_prop_on() {
    char prop[PROP_VALUE_MAX] = {0};
    __system_property_get("debug.hh.geomdbg", prop);
    return prop[0] == '1';
}

static bool srd(uint64_t addr, void *buf, size_t n) {
    if (!addr) return false;
    iovec local{buf, n};
    iovec remote{reinterpret_cast<void *>(addr), n};
    long r = syscall(SYS_process_vm_readv, getpid(), &local, 1L, &remote, 1L, 0L);
    return r == (long)n;
}

static uint64_t srd_u64(uint64_t addr) {
    uint64_t v = 0;
    srd(addr, &v, 8);
    return v;
}

static uint32_t srd_u32(uint64_t addr) {
    uint32_t v = 0;
    srd(addr, &v, 4);
    return v;
}

static double srd_f64(uint64_t addr) {
    double v = 0;
    srd(addr, &v, 8);
    return v;
}

// Dart 压缩指针：tagged 指针 + off 处存的是 32 位偏移，bit0=1 表示堆对象
static uint64_t d_cptr(uint64_t heap_base, uint64_t tagged, uint32_t off) {
    uint32_t w = srd_u32(tagged + off);
    if (!(w & 1u) || w < 0x10000u) return 0;
    return heap_base + (uint64_t)w;
}

// 尝试读 Dart String（OneByteString 拉丁文 或 TwoByteString UTF-16LE），数据位于 untagged+16 = tagged+15
static int d_try_string(uint64_t tagged, char *out, int max_out) {
    if (!tagged || !(tagged & 1)) return 0;
    uint32_t len_raw = srd_u32(tagged + 7);
    if (len_raw & 1u) return 0;
    int len = (int)(len_raw >> 1);
    if (len < 2 || len > 64 || max_out < 8) return 0;
    unsigned char buf[160];
    memset(buf, 0, sizeof(buf));
    if (!srd(tagged + 15, buf, (size_t)(len * 2))) {
        if (!srd(tagged + 15, buf, (size_t)len)) return 0;
        int ascii = 0;
        for (int i = 0; i < len; ++i) {
            if (buf[i] >= 32 && buf[i] <= 126) ascii++;
            else return 0;
        }
        if (ascii != len) return 0;
        memcpy(out, buf, (size_t)len);
        out[len] = 0;
        return len;
    }
    // 先判 TwoByteString：每个 16 位码元都是可见 ASCII / CJK / 中文标点
    int two_ok = 0;
    for (int i = 0; i < len; ++i) {
        uint32_t u = (uint32_t)buf[i * 2] | ((uint32_t)buf[i * 2 + 1] << 8);
        bool ok = (u >= 32 && u <= 126) || (u >= 0x2000 && u <= 0x9fff) ||
                  (u >= 0xff00 && u <= 0xffef) || u == 0x3001 || u == 0x3002;
        if (ok) two_ok++;
    }
    if (two_ok == len) {
        int o = 0;
        for (int i = 0; i < len && o < max_out - 4; ++i) {
            uint32_t u = (uint32_t)buf[i * 2] | ((uint32_t)buf[i * 2 + 1] << 8);
            if (u < 0x80) {
                out[o++] = (char)u;
            } else if (u < 0x800) {
                out[o++] = (char)(0xc0 | (u >> 6));
                out[o++] = (char)(0x80 | (u & 0x3f));
            } else {
                out[o++] = (char)(0xe0 | (u >> 12));
                out[o++] = (char)(0x80 | ((u >> 6) & 0x3f));
                out[o++] = (char)(0x80 | (u & 0x3f));
            }
        }
        out[o] = 0;
        return o;
    }
    // 再判 OneByteString（纯 ASCII）
    int ascii = 0;
    for (int i = 0; i < len; ++i) {
        if (buf[i] >= 32 && buf[i] <= 126) ascii++;
    }
    if (ascii == len) {
        memcpy(out, buf, (size_t)len);
        out[len] = 0;
        return len;
    }
    return 0;
}

// ---- 从 ShortcutMenuGetXController 读取真实菜单元数据（只读，fail-closed） ----
// 字段表 ft[0x51d0] 是 ShortcutMenuGetXController 单例：
//   +0x2b (tagged) -> List<String> 顶栏按钮资源名（如 shortcut_menu_edit_icon / shortcut_menu_uninstall_icon）
//   +0x37 (tagged) -> List<ShortcutMenuModel> 菜单项列表（首字段为显示文案）
// 面板真实渲染宽度固定 200dp（calcAdaptiveMenuWidth 的返回值只用于定位估算）。
static std::atomic<int> g_st_items{0};
static std::atomic<int> g_st_est_w[8];

static int d_list_info(uint64_t heap_base, uint64_t lp, uint64_t *data_out) {
    if (!lp || !(lp & 1u)) return 0;
    uint32_t lr = srd_u32(lp + 7);
    uint32_t dw = srd_u32(lp + 11);
    if (lr & 1u) { lr = srd_u32(lp + 11); dw = srd_u32(lp + 15); }
    if (dbg_prop_on()) LOGI("DBG d_list_info lp=%llx l7=%08x l11=%08x l15=%08x",
                            (unsigned long long)lp, srd_u32(lp + 7),
                            srd_u32(lp + 11), srd_u32(lp + 15));
    if (lr & 1u) return 0;
    int len = (int)(lr >> 1);
    if (len < 1 || len > 32) return 0;
    uint64_t data = (dw & 1u && dw >= 0x10000u) ? (heap_base + (uint64_t)dw) : 0;
    if (!data) return 0;
    if (data_out) *data_out = data;
    return len;
}

static int d_item_label_width(uint64_t heap_base, uint64_t ep) {
    char s[160];
    for (int off = 7; off <= 48; off += 4) {
        uint64_t child = d_cptr(heap_base, ep, (uint32_t)off);
        if (!child) continue;
        if (d_try_string(child, s, (int)sizeof(s)) > 0) {
            int w = 0;
            for (int i = 0; s[i]; ) {
                unsigned char c = (unsigned char)s[i];
                if (c >= 0xe0 && s[i + 1] && s[i + 2]) { w += 14; i += 3; }
                else { w += 7; i += 1; }
            }
            return w;
        }
    }
    return 0;
}

static void probe_menu_meta(uint64_t heap_base, uint64_t x26, uint64_t x27) {
    g_st_items.store(0, std::memory_order_release);
    for (int i = 0; i < 8; ++i) g_st_est_w[i].store(0, std::memory_order_release);
    for (int i = 0; i < 8; ++i) g_st_row_h[i].store(0, std::memory_order_release);
    g_st_top_n.store(0, std::memory_order_release);
    g_st_rows.store(0, std::memory_order_release);
    g_st_real_w_bits.store(0, std::memory_order_release);

    if (!heap_base || !x26) return;
    // 真实面板宽度：池槽 +0x1cf18 是装箱的 200.0（若版本漂移则退回 200）
    float real_w = 200.0f;
    if (x27) {
        uint64_t boxed = srd_u64(x27 + 0x1cf18);
        if (boxed & 1u) {
            double d = srd_f64(boxed + 7);
            if (d >= 150.0 && d <= 260.0) real_w = (float)d;
        }
    }
    uint32_t bits = 0;
    memcpy(&bits, &real_w, 4);
    g_st_real_w_bits.store((int)bits, std::memory_order_release);

    uint64_t ftable = srd_u64(x26 + 0x78);
    if (dbg_prop_on()) LOGI("DBG probe ftable=%llx", (unsigned long long)ftable);
    if (!ftable) return;
    uint64_t ctrl = d_cptr(heap_base, ftable, 0x51d0);
    if (dbg_prop_on()) LOGI("DBG probe ctrl=%llx", (unsigned long long)ctrl);
    if (!ctrl) return;

    // 顶栏按钮列表：ctrl+0x2b -> 包装对象 -> +0xf 为 List<String>（校验首元素为 shortcut_menu_*）
    uint64_t top_wrap = d_cptr(heap_base, ctrl, 0x2b);
    uint64_t top_lp = d_cptr(heap_base, top_wrap, 0xf);
    uint64_t top_data = 0;
    int top_n = d_list_info(heap_base, top_lp, &top_data);
    if (top_n > 0 && top_data) {
        uint64_t e0 = heap_base + srd_u32(top_data + 15);
        char s[160];
        bool ok = false;
        for (int off = 7; off <= 40 && !ok; off += 4) {
            uint64_t child = d_cptr(heap_base, e0, (uint32_t)off);
            if (child && d_try_string(child, s, (int)sizeof(s)) > 0 &&
                strstr(s, "shortcut_menu_") != nullptr) ok = true;
        }
        if (dbg_prop_on()) LOGI("DBG probe top_lp=%llx top_n=%d top_data=%llx ok=%d",
                            (unsigned long long)top_lp,
                            top_n, (unsigned long long)top_data, (int)ok);
    if (ok) g_st_top_n.store(top_n, std::memory_order_release);
    }

    // 菜单项列表（记录每项文案估算宽度，供 getVisualHeight 返回后分配折行行高）
    uint64_t items_wrap = d_cptr(heap_base, ctrl, 0x37);
    uint64_t items_lp = d_cptr(heap_base, items_wrap, 0xf);
    uint64_t items_data = 0;
    int items = d_list_info(heap_base, items_lp, &items_data);
    if (dbg_prop_on()) LOGI("DBG probe items_lp=%llx items=%d items_data=%llx",
                            (unsigned long long)items_lp,
                            items, (unsigned long long)items_data);
    if (items > 0 && items_data) {
        if (items > 8) items = 8;
        for (int i = 0; i < items; ++i) {
            uint64_t ep = heap_base + srd_u32(items_data + 15 + (uint32_t)i * 4);
            g_st_est_w[i].store(d_item_label_width(heap_base, ep), std::memory_order_release);
        }
        g_st_items.store(items, std::memory_order_release);
    }
}

static void compute_row_heights(double h) {
    int items = g_st_items.load(std::memory_order_acquire);
    // 面板：顶部区 58 + 各行 + 底部留白 8；标准行高 44；「添加小部件」行占 44 且排在首位。
    // 注意：items==0 的 app（如米家 h=110）仍可能有「添加小部件」行；指南针 h=60 则
    // 只有顶栏（widget=0, rows=0），不能提前 return，否则 rows 会一直是 0。
    int extra = (int)lround(h - (58.0 + 8.0) - items * 44.0);
    int widget = extra >= 40 ? 1 : 0;
    extra -= widget * 44;
    int rows = items + widget;
    if (rows < 1 || rows > 8) return;
    int rh[8];
    for (int i = 0; i < rows; ++i) rh[i] = 44;
    // 折行多出的高度（实测 16dp/额外行）分配给文案最长的行
    if (extra > 0) {
        int best = -1, best_w = 0;
        for (int i = 0; i < items; ++i) {
            int w = g_st_est_w[i].load(std::memory_order_acquire);
            if (w > best_w) { best_w = w; best = i + widget; }
        }
        if (best < 0) best = rows - 1;
        rh[best] += extra;
    }
    for (int i = 0; i < rows; ++i) g_st_row_h[i].store(rh[i], std::memory_order_release);
    g_st_rows.store(rows, std::memory_order_release);
}

static void collect_strings(uint64_t heap_base, uint64_t obj, int max_depth, char *acc, int acc_sz) {
    if (!obj || max_depth < 0 || !(obj & 1)) return;
    char s[160];
    int n = d_try_string(obj, s, (int)sizeof(s));
    if (n > 0) {
        int cur = (int)strlen(acc);
        if (cur + n + 4 < acc_sz) {
            if (cur > 0) strcat(acc, " | ");
            strcat(acc, "'");
            strcat(acc, s);
            strcat(acc, "'");
        }
        return;
    }
    if (max_depth <= 0) return;
    unsigned char b[120];
    if (!srd(obj, b, sizeof(b))) return;
    for (int off = 7; off <= 100; off += 4) {
        uint32_t w = 0;
        memcpy(&w, b + off, 4);
        if (!(w & 1u) || w < 0x10000u) continue;
        uint64_t child = heap_base + w;
        int cn = d_try_string(child, s, (int)sizeof(s));
        if (cn > 0) {
            int cur = (int)strlen(acc);
            if (cur + cn + 4 < acc_sz) {
                if (cur > 0) strcat(acc, " | ");
                strcat(acc, "'");
                strcat(acc, s);
                strcat(acc, "'");
            }
        }
    }
}

static int try_list(uint64_t heap_base, uint64_t lp, char *desc, int desc_sz, int depth) {
    if (!lp || !(lp & 1)) return 0;
    unsigned char hdr[32];
    if (!srd(lp, hdr, sizeof(hdr))) return 0;
    uint32_t lr_a, lr_b;
    memcpy(&lr_a, hdr + 7, 4);   // fixed List length @ tagged+7
    memcpy(&lr_b, hdr + 11, 4);  // growable List length @ tagged+0xb
    int cands[2][2];             // {len, data_off}
    cands[0][0] = ((lr_a & 1u) == 0) ? (int)(lr_a >> 1) : -1; cands[0][1] = 11;
    cands[1][0] = ((lr_b & 1u) == 0) ? (int)(lr_b >> 1) : -1; cands[1][1] = 15;
    for (int k = 0; k < 2; ++k) {
        int len = cands[k][0];
        if (len < 1 || len > 24) continue;
        uint32_t d_w = srd_u32(lp + (uint32_t)cands[k][1]);
        if (!(d_w & 1u) || d_w < 0x10000u) continue;
        uint64_t data = heap_base + (uint64_t)d_w;
        uint32_t elems[24];
        if (!srd(data + 15, elems, (size_t)len * 4)) continue;
        int ptr_cnt = 0;
        for (int i = 0; i < len; ++i) {
            if ((elems[i] & 1u) && elems[i] > 0x10000u) ptr_cnt++;
        }
        if (ptr_cnt < len * 3 / 4) continue;
        // 像是一个真正的对象列表
        char summary[1200];
        summary[0] = 0;
        for (int i = 0; i < len && i < 10; ++i) {
            if (!(elems[i] & 1u)) continue;
            uint64_t ep = heap_base + (uint64_t)elems[i];
            char es[400];
            es[0] = 0;
            collect_strings(heap_base, ep, 2, es, (int)sizeof(es));
            // 元素上若有 double（比如高度），找一下
            double d1 = srd_f64(ep + 7);
            double d2 = srd_f64(ep + 15);
            char item[480];
            snprintf(item, sizeof(item), " [%d]ptr=%llx(%s) d=%.1f/%.1f",
                     i, (unsigned long long)ep, es, d1, d2);
            if (strlen(summary) + strlen(item) + 2 < sizeof(summary)) strcat(summary, item);
        }
        snprintf(desc, (size_t)desc_sz, "LIST(off=%d,len=%d,data=%llx)%s",
                 cands[k][1], len, (unsigned long long)data, summary);
        return len;
    }
    (void)depth;
    return 0;
}

static void scan_obj_lists(uint64_t heap_base, uint64_t obj, const char *tag, int depth) {
    if (!obj || !(obj & 1) || depth > 1) return;
    unsigned char b[160];
    if (!srd(obj, b, sizeof(b))) return;
    uint32_t hdr_lo = srd_u32(obj - 1);
    (void)hdr_lo;
    LOGI("DBG obj(%s) ptr=%llx cid=%u",
         tag, (unsigned long long)obj, (unsigned)((srd_u64(obj - 1) >> 12) & 0xfffffU));
    char seen_lists[8][120];
    int n_seen = 0;
    for (int off = 7; off <= 120; off += 4) {
        uint32_t w = 0;
        memcpy(&w, b + off, 4);
        if (!(w & 1u) || w < 0x10000u) continue;
        uint64_t child = heap_base + (uint64_t)w;
        char desc[1200];
        int ln = try_list(heap_base, child, desc, (int)sizeof(desc), depth + 1);
        if (ln > 0) {
            bool dup = false;
            char key[120];
            snprintf(key, sizeof(key), "0x%llx", (unsigned long long)child);
            for (int i = 0; i < n_seen; ++i) if (strcmp(seen_lists[i], key) == 0) dup = true;
            if (!dup && n_seen < 8) {
                snprintf(seen_lists[n_seen++], 120, "%s", key);
                LOGI("DBG list on %s @+%x: %s", tag, off, desc);
            }
        }
    }
}

extern "C" void hh_dart_dbg_in(int which, uint64_t ox0, uint64_t ox1, uint64_t ox2,
                              uint64_t x26, uint64_t x27, uint64_t x28) {
    if (which == 0) {
        // 每次弹菜单都会先进入 calcAdaptiveMenuWidth：在这里刷新真实布局元数据
        probe_menu_meta((x28 & 0xffffffffULL) << 32, x26, x27);
    }
    if (!dbg_prop_on()) return;
    uint64_t heap_base = (x28 & 0xffffffffULL) << 32;
    LOGI("DBG === %s entry heap_base=0x%llx x26=0x%llx x27(pool)=0x%llx ox0=0x%llx ox1=0x%llx ox2=0x%llx",
         which == 0 ? "WIDTH" : "HEIGHT", (unsigned long long)heap_base,
         (unsigned long long)x26, (unsigned long long)x27,
         (unsigned long long)ox0, (unsigned long long)ox1, (unsigned long long)ox2);
    // 池中的浮点常量
    const uint32_t pool_offs[] = {0x1d108, 0x76070, 0x1cf18, 0x7b410, 0x87000 + 0x7a8};
    for (uint32_t po : pool_offs) {
        uint64_t p = srd_u64(x27 + po);
        if (p & 1u) {
            LOGI("DBG pool[+0x%x] -> obj=%llx d=%.2f", po, (unsigned long long)p, srd_f64(p + 7));
        } else {
            LOGI("DBG pool[+0x%x] -> raw=%llx", po, (unsigned long long)p);
        }
    }
    // 锚点 Offset（layout_main 从 pool[0x6700] 读 d0/d1）
    uint64_t offobj = srd_u64(x27 + 0x6700);
    if (offobj & 1u) {
        LOGI("DBG pool[0x6700] obj d0=%.2f d1=%.2f", srd_f64(offobj + 7), srd_f64(offobj + 15));
    }
    char tag[32];
    if (ox0 && (ox0 & 1)) {
        snprintf(tag, sizeof(tag), "ox0.w%d", which); scan_obj_lists(heap_base, ox0, tag, 0);
    }
    if (ox1 && (ox1 & 1)) {
        snprintf(tag, sizeof(tag), "ox1.w%d", which); scan_obj_lists(heap_base, ox1, tag, 0);
    }
    if (ox2 && (ox2 & 1)) {
        snprintf(tag, sizeof(tag), "ox2.w%d", which); scan_obj_lists(heap_base, ox2, tag, 0);
    }
    // 若参数本身就是列表（如 getVisualHeight 的 x1）
    char desc[1200];
    if (try_list(heap_base, ox1, desc, (int)sizeof(desc), 0) > 0) {
        LOGI("DBG ox1 itself is LIST: %s", desc);
    }
    // 字段表（x26 是 Dart Thread*，+0x78 是字段表指针），静态单例在 0x51d0 / 0x2b70 / 0x2be0 等槽位
    uint64_t ftable = srd_u64(x26 + 0x78);
    LOGI("DBG ftable=%llx", (unsigned long long)ftable);
    const uint32_t ft_slots[] = {0x51d0, 0x2b70, 0x2be0, 0x3a20, 0x3c48, 0x4e30};
    for (uint32_t fs : ft_slots) {
        uint32_t w = srd_u32(ftable + fs);
        if (!(w & 1u)) {
            LOGI("DBG ft[0x%x] raw u32=%x", fs, w);
            continue;
        }
        uint64_t obj = heap_base + (uint64_t)w;
        char tag[32];
        snprintf(tag, sizeof(tag), "ft%llx", (unsigned long long)fs);
        scan_obj_lists(heap_base, obj, tag, 0);
        // 对该对象每个子对象字段也找一层列表（菜单模型 / itemList 常嵌套在 controller 下）
        unsigned char b[200];
        if (srd(obj, b, sizeof(b))) {
            char sall[1600];
            sall[0] = 0;
            for (int off = 7; off <= 180; off += 4) {
                uint32_t cw = 0;
                memcpy(&cw, b + off, 4);
                if (!(cw & 1u) || cw < 0x10000u) continue;
                uint64_t child = heap_base + cw;
                char subtag[40];
                snprintf(subtag, sizeof(subtag), "%s.+%x", tag, off);
                scan_obj_lists(heap_base, child, subtag, 0);
                char ss[300];
                ss[0] = 0;
                collect_strings(heap_base, child, 2, ss, (int)sizeof(ss));
                if (ss[0] && strlen(sall) + strlen(ss) + 4 < sizeof(sall)) {
                    strcat(sall, " ");
                    strcat(sall, ss);
                }
            }
            if (sall[0]) LOGI("DBG strings under %s: %s", tag, sall);
        }
    }
}

extern "C" void hh_dart_log_width(double v) {
    int bits = g_st_real_w_bits.load(std::memory_order_acquire);
    float real_w = 0.0f;
    if (bits) memcpy(&real_w, &bits, 4);
    double use = (real_w > 0.0f) ? (double)real_w : v;
    geom_store(0, use, 0.0);
    uint32_t n = g_log_count.fetch_add(1, std::memory_order_relaxed) + 1;
    LOGI("GEOM width #%u = %.2f (adaptive=%.2f)", n, use, v);
}

extern "C" void hh_dart_log_height(double v) {
    compute_row_heights(v);
    geom_store(1, v, 0.0);
    LOGI("GEOM height = %.2f", v);
}

// 由 launcher_touch_probe 在菜单弹出时调用：开启新一轮几何采样。
extern "C" void hh_geom_state_reset(void) {
    g_st_mask.store(0, std::memory_order_release);
    g_st_logged.store(false, std::memory_order_release);
    g_st_real_w_bits.store(0, std::memory_order_release);
    g_st_top_n.store(0, std::memory_order_release);
    g_st_rows.store(0, std::memory_order_release);
    g_st_items.store(0, std::memory_order_release);
    for (int i = 0; i < 8; ++i) {
        g_st_row_h[i].store(0, std::memory_order_release);
        g_st_est_w[i].store(0, std::memory_order_release);
    }
}

extern "C" int hh_geom_state_get2(double *w, double *h, double *x, double *y,
                                  int *top_n, int *rows, int *row_h) {
    if ((g_st_mask.load(std::memory_order_acquire) & 7u) != 7u) return 0;
    if (w) *w = u2d(g_st_w.load(std::memory_order_acquire));
    if (h) *h = u2d(g_st_h.load(std::memory_order_acquire));
    if (x) *x = u2d(g_st_x.load(std::memory_order_acquire));
    if (y) *y = u2d(g_st_y.load(std::memory_order_acquire));
    if (top_n) *top_n = g_st_top_n.load(std::memory_order_acquire);
    if (rows) *rows = g_st_rows.load(std::memory_order_acquire);
    if (row_h) {
        for (int i = 0; i < 8; ++i) {
            int v = g_st_row_h[i].load(std::memory_order_acquire);
            row_h[i] = v > 0 ? v : 44;
        }
    }
    return 1;
}

extern "C" int hh_geom_state_get(double *w, double *h, double *x, double *y) {
    return hh_geom_state_get2(w, h, x, y, nullptr, nullptr, nullptr);
}

// calcShortcutMenuPositionAtPoint 入参：x1 应为 Offset 锚点（double dx, dy），d0=height, d1=width。
extern "C" void hh_dart_log_pos_in(void *offset_obj, double d0, double d1) {
    double dx = 0, dy = 0;
    if (offset_obj) {
        memcpy(&dx, (const char *)offset_obj + 7, 8);
        memcpy(&dy, (const char *)offset_obj + 15, 8);
    }
    LOGI("GEOM pos IN anchor_obj=%p dx=%.2f dy=%.2f d0=%.2f d1=%.2f",
         offset_obj, dx, dy, d0, d1);
}

// 返回的 PositionInfo 对象：字段 x@+0x7, y@+0xf（double，逻辑像素）。
extern "C" void hh_dart_log_pos(void *obj) {
    if (!obj) { LOGI("GEOM pos OUT obj=null"); return; }
    double x = 0, y = 0;
    memcpy(&x, (const char *)obj + 7, 8);
    memcpy(&y, (const char *)obj + 15, 8);
    geom_store(2, x, y);
    LOGI("GEOM pos x=%.2f y=%.2f", x, y);
    if (dbg_prop_on()) {
        uint64_t base_off[8];
        (void)base_off;
        // 从对象本身找 64 位压缩基址（相邻字段低 32 位推导不出，直接用 srd 读字段看看）
        unsigned char b[64];
        if (srd((uint64_t)(uintptr_t)obj, b, sizeof(b))) {
            uint32_t a0, a1;
            memcpy(&a0, b, 4); memcpy(&a1, b + 4, 4);
            LOGI("DBG posobj raw u32s @0..: %08x %08x | f@7=%.2f f@15=%.2f f@23=%.2f",
                 a0, a1, srd_f64((uint64_t)(uintptr_t)obj + 7),
                 srd_f64((uint64_t)(uintptr_t)obj + 15),
                 srd_f64((uint64_t)(uintptr_t)obj + 23));
        }
    }
}

// 由 libapp_probe 在拿到 libapp.so base 后调用。
void launcher_dart_geom_install(uintptr_t base) {
    if (!base) return;
    char prop[PROP_VALUE_MAX] = {0};
    int n = __system_property_get("debug.hh.geom", prop);
    if (n > 0 && prop[0] == '0') {
        LOGI("geom probe disabled by debug.hh.geom=0");
        return;
    }
    const HhRuntimeTargets *rt = hh_runtime_resolve_once();
    struct Target {
        const char *name;
        uint32_t static_rva;
        uint32_t runtime_va;
        uint32_t expect[4];
        uintptr_t shim;
        void **orig_slot;
    } targets[] = {
        {"width", 0x13a1bc8U, rt ? rt->calcAdaptiveMenuWidth : 0U,
         {0xa9bf79fdU, 0xaa0f03fdU, 0xd10161efU, 0xf81f83a1U},
         (uintptr_t)&hh_dart_shim_width, &g_hh_orig_width},
        {"height", 0x139f270U, rt ? rt->getVisualHeight : 0U,
         {0xa9bf79fdU, 0xaa0f03fdU, 0xd10201efU, 0xaa0103e0U},
         (uintptr_t)&hh_dart_shim_height, &g_hh_orig_height},
        {"pos", 0x139ef24U, rt ? rt->calcShortcutMenuPositionAtPoint : 0U,
         {0xa9bf79fdU, 0xaa0f03fdU, 0xd10101efU, 0xf81f83a1U},
         (uintptr_t)&hh_dart_shim_pos, &g_hh_orig_pos},
        {"calcinfo", 0x1399a74U, rt ? rt->calcPositionInfo : 0U,
         {0xa9bf79fdU, 0xaa0f03fdU, 0xd10141efU, 0xaa0103e4U},
         (uintptr_t)&hh_dart_shim_calcinfo, &g_hh_orig_calcinfo},
    };
    LOGI("geom probe begin base=0x%lx (runtime=%s)", (unsigned long)base,
         (rt && rt->ready) ? "on" : "fallback");
    for (auto &t : targets) {
        bool runtime = (t.runtime_va != 0);
        uint32_t rva = runtime ? t.runtime_va : t.static_rva;
        uintptr_t addr = base + rva;
        uint32_t orig[4] = {0, 0, 0, 0};
        memcpy(orig, (const void *)addr, 16);
        bool ok;
        if (runtime) {
            ok = valid_dart_entry_shape(orig);
            if (!ok) {
                LOGW("REFUSE geom[%s] runtime va=0x%x bad prologue/PC-rel got=%08x %08x %08x %08x",
                     t.name, rva, orig[0], orig[1], orig[2], orig[3]);
            }
        } else {
            ok = memcmp(orig, t.expect, 16) == 0;
            if (!ok) {
                LOGW("REFUSE geom[%s] rva=0x%x entry mismatch got=%08x %08x %08x %08x",
                     t.name, rva, orig[0], orig[1], orig[2], orig[3]);
            }
        }
        if (!ok) continue;
        void *tramp = make_call_trampoline(addr, orig);
        if (!tramp) {
            LOGW("geom[%s] trampoline failed", t.name);
            continue;
        }
        *t.orig_slot = tramp;
        int rc = patch_entry(addr, t.shim, runtime ? nullptr : t.expect);
        LOGI("geom hook[%s] rva=0x%x src=%s addr=0x%lx tramp=%p rc=%d",
             t.name, rva, runtime ? "runtime" : "static", (unsigned long)addr, tramp, rc);
    }
    LOGI("geom probe end");
}
