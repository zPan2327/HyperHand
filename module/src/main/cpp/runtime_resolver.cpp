// 运行时从 APK 内 so 的 .gnu_debugdata 解析 Dart / Rust 目标符号（fail-closed）。
//
// 流程：
//   1) /proc/self/maps 找本进程 base.apk 路径（so 直接映射自 APK，文件可读）；
//   2) 解析 ZIP 中央目录找 lib/arm64-v8a/libapp.so、libapp_launcher.so（stored）；
//   3) 读 so 的 ELF 节表找 .gnu_debugdata（mini ELF 的 symtab+strtab）；
//   4) xz-embedded（0BSD）单次解压；
//   5) 按符号名筛选（Dart 精确名 / Rust 双子串），要求唯一候选，否则该目标置 0。
// 校验（入口字节、prologue 形状）留给各安装点用内存字节做，双重 fail-closed。

#define XZ_USE_CRC64 1
#include "runtime_resolver.h"

#include "shape_resolver.h"
#include "third_party/xz/xz.h"

#include <android/log.h>
#include <elf.h>
#include <fcntl.h>
#include <pthread.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <sys/stat.h>
#include <unistd.h>

#define LOG_TAG "HyperHandSym"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

extern "C" {
void xz_crc32_init(void);
void xz_crc64_init(void);
}

namespace {

static HhRuntimeTargets g_targets{};
static pthread_once_t g_once = PTHREAD_ONCE_INIT;

// ---- little-endian readers ----
static uint16_t rd16(const uint8_t *p) {
    uint16_t v;
    memcpy(&v, p, 2);
    return v;
}
static uint32_t rd32(const uint8_t *p) {
    uint32_t v;
    memcpy(&v, p, 4);
    return v;
}
static uint64_t rd64(const uint8_t *p) {
    uint64_t v;
    memcpy(&v, p, 8);
    return v;
}

static bool pread_all(int fd, void *buf, size_t n, uint64_t off) {
    uint8_t *p = (uint8_t *)buf;
    size_t done = 0;
    while (done < n) {
        ssize_t r = pread(fd, p + done, n - done, (off_t)(off + done));
        if (r <= 0) return false;
        done += (size_t)r;
    }
    return true;
}

// ---- APK path from /proc/self/maps ----
static bool find_apk_path(char *out, size_t out_sz) {
    char pkg[256] = {0};
    {
        FILE *f = fopen("/proc/self/cmdline", "rb");
        if (f) {
            size_t n = fread(pkg, 1, sizeof(pkg) - 1, f);
            fclose(f);
            if (n > 0) {
                pkg[n] = 0;
                char *colon = strchr(pkg, ':');
                if (colon) *colon = 0;
            }
        }
    }
    FILE *m = fopen("/proc/self/maps", "r");
    if (!m) return false;
    char line[1024];
    bool ok = false;
    while (fgets(line, sizeof(line), m)) {
        if (!strstr(line, "/base.apk")) continue;
        if (pkg[0] && !strstr(line, pkg)) continue;
        char *path = strchr(line, '/');
        if (!path) continue;
        char *end = strstr(path, "/base.apk");
        if (!end) continue;
        end += strlen("/base.apk");
        // 确认后面是行尾/空白，避免匹配 base.apk 的其它路径前缀
        if (*end != '\n' && *end != '\0' && *end != ' ' && *end != '\r') continue;
        size_t len = (size_t)(end - path);
        if (len >= out_sz) continue;
        memcpy(out, path, len);
        out[len] = 0;
        ok = true;
        break;
    }
    fclose(m);
    if (ok) LOGI("apk path: %s", out);
    else LOGW("apk path not found in /proc/self/maps (pkg=%s)", pkg);
    return ok;
}

// ---- ZIP ----
struct ZipEnt {
    uint64_t data_off = 0;
    uint64_t size = 0;
    bool found = false;
};

static bool zip_local_data_off(int fd, uint32_t local_off, uint64_t *out_off) {
    uint8_t lh[30];
    if (!pread_all(fd, lh, sizeof(lh), local_off)) return false;
    if (rd32(lh) != 0x04034b50U) return false;
    uint16_t nlen = rd16(lh + 26);
    uint16_t elen = rd16(lh + 28);
    *out_off = (uint64_t)local_off + 30 + nlen + elen;
    return true;
}

static void find_zip_entries(int fd, uint64_t file_size, ZipEnt *libapp, ZipEnt *launcher) {
    if (file_size < 22) return;
    uint64_t tail = file_size < 66000 ? file_size : 66000;
    uint8_t *buf = (uint8_t *)malloc((size_t)tail);
    if (!buf) return;
    if (!pread_all(fd, buf, (size_t)tail, file_size - tail)) { free(buf); return; }
    int64_t eocd = -1;
    for (int64_t i = (int64_t)tail - 22; i >= 0; --i) {
        if (buf[i] == 0x50 && buf[i + 1] == 0x4b && buf[i + 2] == 0x05 && buf[i + 3] == 0x06) {
            uint16_t clen = rd16(buf + i + 20);
            if ((uint64_t)(i + 22 + clen) <= tail) { eocd = i; break; }
        }
    }
    if (eocd < 0) { LOGW("zip: eocd not found"); free(buf); return; }
    uint32_t cd_size = rd32(buf + eocd + 12);
    uint32_t cd_off = rd32(buf + eocd + 16);
    uint32_t count = rd16(buf + eocd + 10);
    free(buf);
    if (cd_size == 0 || cd_size > (64u << 20)) { LOGW("zip: bad cd_size %u", cd_size); return; }
    uint8_t *cd = (uint8_t *)malloc(cd_size);
    if (!cd) return;
    if (!pread_all(fd, cd, cd_size, cd_off)) { free(cd); return; }
    static const char *kApp = "lib/arm64-v8a/libapp.so";
    static const char *kLauncher = "lib/arm64-v8a/libapp_launcher.so";
    size_t pos = 0;
    for (uint32_t i = 0; i < count && pos + 46 <= cd_size; ++i) {
        if (rd32(cd + pos) != 0x02014b50U) break;
        uint16_t method = rd16(cd + pos + 10);
        uint32_t csize = rd32(cd + pos + 20);
        uint32_t usize = rd32(cd + pos + 24);
        uint16_t nlen = rd16(cd + pos + 28);
        uint16_t elen = rd16(cd + pos + 30);
        uint16_t clen = rd16(cd + pos + 32);
        uint32_t local = rd32(cd + pos + 42);
        if (pos + 46 + nlen > cd_size) break;
        const char *nm = (const char *)(cd + pos + 46);
        ZipEnt *dst = nullptr;
        if (nlen == strlen(kApp) && memcmp(nm, kApp, nlen) == 0) dst = libapp;
        else if (nlen == strlen(kLauncher) && memcmp(nm, kLauncher, nlen) == 0) dst = launcher;
        if (dst && !dst->found) {
            uint64_t data_off = 0;
            if (method == 0 && zip_local_data_off(fd, local, &data_off)) {
                dst->data_off = data_off;
                dst->size = usize ? usize : csize;
                dst->found = true;
                LOGI("zip entry ok: %.*s data_off=0x%llx size=%llu",
                     (int)nlen, nm, (unsigned long long)data_off, (unsigned long long)dst->size);
            } else {
                LOGW("zip entry %s unsupported: method=%u csize=%u", nm, method, csize);
            }
        }
        pos += 46u + nlen + elen + clen;
    }
    free(cd);
}

// 按名字查找任意 stored ZIP 条目（形状回退解析器读取 libapp_launcher.so 源码字节用）。
static bool find_zip_entry_by_name(int fd, uint64_t file_size, const char *want,
                                   ZipEnt *out) {
    if (!want || !out || file_size < 22) return false;
    uint64_t tail = file_size < 66000 ? file_size : 66000;
    uint8_t *buf = (uint8_t *)malloc((size_t)tail);
    if (!buf) return false;
    if (!pread_all(fd, buf, (size_t)tail, file_size - tail)) { free(buf); return false; }
    int64_t eocd = -1;
    for (int64_t i = (int64_t)tail - 22; i >= 0; --i) {
        if (buf[i] == 0x50 && buf[i + 1] == 0x4b && buf[i + 2] == 0x05 && buf[i + 3] == 0x06) {
            uint16_t clen = rd16(buf + i + 20);
            if ((uint64_t)(i + 22 + clen) <= tail) { eocd = i; break; }
        }
    }
    if (eocd < 0) { free(buf); return false; }
    uint32_t cd_size = rd32(buf + eocd + 12);
    uint32_t cd_off = rd32(buf + eocd + 16);
    uint32_t count = rd16(buf + eocd + 10);
    free(buf);
    if (cd_size == 0 || cd_size > (64u << 20)) return false;
    uint8_t *cd = (uint8_t *)malloc(cd_size);
    if (!cd) return false;
    if (!pread_all(fd, cd, cd_size, cd_off)) { free(cd); return false; }
    const size_t want_len = strlen(want);
    size_t pos = 0;
    for (uint32_t i = 0; i < count && pos + 46 <= cd_size; ++i) {
        if (rd32(cd + pos) != 0x02014b50U) break;
        uint16_t method = rd16(cd + pos + 10);
        uint32_t csize = rd32(cd + pos + 20);
        uint32_t usize = rd32(cd + pos + 24);
        uint16_t nlen = rd16(cd + pos + 28);
        uint16_t elen = rd16(cd + pos + 30);
        uint16_t clen = rd16(cd + pos + 32);
        uint32_t local = rd32(cd + pos + 42);
        if (pos + 46 + nlen > cd_size) break;
        const char *nm = (const char *)(cd + pos + 46);
        if (nlen == want_len && memcmp(nm, want, nlen) == 0) {
            uint64_t data_off = 0;
            if (method == 0 && zip_local_data_off(fd, local, &data_off)) {
                out->data_off = data_off;
                out->size = usize ? usize : csize;
                out->found = true;
            }
            break;
        }
        pos += 46u + nlen + elen + clen;
    }
    free(cd);
    return out->found;
}

// ---- debugdata extract + xz decompress ----
static bool extract_debugdata(int fd, const ZipEnt &ent, const char *label,
                              uint8_t **out, size_t *out_sz) {
    *out = nullptr;
    *out_sz = 0;
    if (!ent.found) { LOGW("%s: entry not found", label); return false; }
    uint8_t eh[64];
    if (!pread_all(fd, eh, sizeof(eh), ent.data_off)) { LOGW("%s: read ehdr fail", label); return false; }
    if (memcmp(eh, ELFMAG, SELFMAG) != 0 || eh[4] != 2 || eh[5] != 1) {
        LOGW("%s: not ELF64 LE", label);
        return false;
    }
    uint64_t shoff = rd64(eh + 0x28);
    uint16_t shentsize = rd16(eh + 0x3a);
    uint16_t shnum = rd16(eh + 0x3c);
    uint16_t shstrndx = rd16(eh + 0x3e);
    if (shentsize != 64 || shnum == 0 || shnum > 1024 ||
        shoff > ent.size || (uint64_t)shnum * 64 > ent.size - shoff || shstrndx >= shnum) {
        LOGW("%s: bad section table (shoff=0x%llx shnum=%u)", label,
             (unsigned long long)shoff, shnum);
        return false;
    }
    uint8_t *shdrs = (uint8_t *)malloc((size_t)shnum * 64);
    if (!shdrs) return false;
    if (!pread_all(fd, shdrs, (size_t)shnum * 64, ent.data_off + shoff)) {
        free(shdrs);
        return false;
    }
    const uint8_t *shstr = shdrs + (size_t)shstrndx * 64;
    uint64_t ns_off = rd64(shstr + 24);
    uint64_t ns_size = rd64(shstr + 32);
    if (ns_size == 0 || ns_size > (1u << 20)) { free(shdrs); return false; }
    char *names = (char *)malloc((size_t)ns_size + 1);
    if (!names) { free(shdrs); return false; }
    if (!pread_all(fd, names, (size_t)ns_size, ent.data_off + ns_off)) {
        free(names); free(shdrs); return false;
    }
    names[ns_size] = 0;
    int idx = -1;
    for (int i = 0; i < shnum; ++i) {
        uint32_t no = rd32(shdrs + (size_t)i * 64);
        if (no < ns_size && strcmp(names + no, ".gnu_debugdata") == 0) { idx = i; break; }
    }
    free(names);
    if (idx < 0) { LOGW("%s: no .gnu_debugdata", label); free(shdrs); return false; }
    uint64_t dbg_off = rd64(shdrs + (size_t)idx * 64 + 24);
    uint64_t dbg_size = rd64(shdrs + (size_t)idx * 64 + 32);
    free(shdrs);
    if (dbg_size == 0 || dbg_size > (4u << 20) ||
        dbg_off > ent.size || dbg_size > ent.size - dbg_off) {
        LOGW("%s: bad debugdata range off=0x%llx size=%llu", label,
             (unsigned long long)dbg_off, (unsigned long long)dbg_size);
        return false;
    }
    uint8_t *comp = (uint8_t *)malloc((size_t)dbg_size);
    if (!comp) return false;
    if (!pread_all(fd, comp, (size_t)dbg_size, ent.data_off + dbg_off)) {
        free(comp); return false;
    }
    if (dbg_size < 6 || comp[0] != 0xfd || comp[1] != 0x37 || comp[2] != 0x7a ||
        comp[3] != 0x58 || comp[4] != 0x5a || comp[5] != 0x00) {
        LOGW("%s: debugdata not XZ magic", label);
        free(comp);
        return false;
    }
    const size_t kMaxOut = 16u << 20;
    uint8_t *dec = (uint8_t *)malloc(kMaxOut);
    if (!dec) { free(comp); return false; }
    struct xz_dec *s = xz_dec_init(XZ_SINGLE, 0);
    if (!s) { free(comp); free(dec); return false; }
    struct xz_buf b;
    memset(&b, 0, sizeof(b));
    b.in = comp;
    b.in_size = (size_t)dbg_size;
    b.out = dec;
    b.out_size = kMaxOut;
    enum xz_ret ret = xz_dec_run(s, &b);
    xz_dec_end(s);
    free(comp);
    if (ret != XZ_STREAM_END) {
        LOGW("%s: xz decode failed ret=%d in=%llu out=%zu", label, (int)ret,
             (unsigned long long)dbg_size, b.out_pos);
        free(dec);
        return false;
    }
    LOGI("%s: debugdata decoded %llu -> %zu bytes", label,
         (unsigned long long)dbg_size, b.out_pos);
    *out = dec;
    *out_sz = b.out_pos;
    return true;
}

// ---- mini ELF symtab ----
struct SymTab {
    const uint8_t *elf;
    size_t size;
    uint64_t sym_off, sym_size, str_off, str_size;
    uint32_t entsize;
};

static bool symtab_init(const uint8_t *elf, size_t size, SymTab *st) {
    memset(st, 0, sizeof(*st));
    if (!elf || size < 64 || memcmp(elf, ELFMAG, SELFMAG) != 0 || elf[4] != 2 || elf[5] != 1)
        return false;
    uint64_t shoff = rd64(elf + 0x28);
    uint16_t shentsize = rd16(elf + 0x3a);
    uint16_t shnum = rd16(elf + 0x3c);
    if (shentsize != 64 || shnum == 0 || shnum > 1024 ||
        shoff > size || (uint64_t)shnum * 64 > size - shoff)
        return false;
    int symidx = -1;
    for (int i = 0; i < shnum; ++i) {
        const uint8_t *sh = elf + shoff + (size_t)i * 64;
        if (rd32(sh + 4) == 2 /*SHT_SYMTAB*/) { symidx = i; break; }
    }
    if (symidx < 0) return false;
    const uint8_t *sh = elf + shoff + (size_t)symidx * 64;
    st->sym_off = rd64(sh + 24);
    st->sym_size = rd64(sh + 32);
    uint32_t link = rd32(sh + 40);
    st->entsize = rd32(sh + 56);
    if (st->entsize != 24 || link >= shnum) return false;
    const uint8_t *lsh = elf + shoff + (size_t)link * 64;
    st->str_off = rd64(lsh + 24);
    st->str_size = rd64(lsh + 32);
    if (st->sym_off > size || st->sym_size > size - st->sym_off ||
        st->str_off > size || st->str_size > size - st->str_off)
        return false;
    st->elf = elf;
    st->size = size;
    return true;
}

struct FoundSym {
    uint32_t va;
    uint32_t size;
};

typedef bool (*SymPred)(const char *name, void *ctx);

static int collect_funcs(const SymTab &st, SymPred pred, void *ctx, FoundSym *out, int max) {
    int total = 0;
    size_t n = (size_t)(st.sym_size / 24);
    for (size_t i = 0; i < n; ++i) {
        const uint8_t *s = st.elf + st.sym_off + i * 24;
        if ((s[4] & 0x0f) != 2 /*STT_FUNC*/) continue;
        if (rd16(s + 6) == 0 /*SHN_UNDEF*/) continue;
        uint32_t name_off = rd32(s);
        if (name_off >= st.str_size) continue;
        const char *name = (const char *)(st.elf + st.str_off + name_off);
        size_t maxlen = (size_t)(st.str_size - name_off);
        if (!memchr(name, 0, maxlen)) continue;
        if (!pred(name, ctx)) continue;
        uint64_t va = rd64(s + 8);
        uint64_t sz = rd64(s + 16);
        if (va == 0 || va > 0xffffffffULL) continue;
        total++;
        if (out && total <= max) {
            out[total - 1].va = (uint32_t)va;
            out[total - 1].size = (uint32_t)(sz > 0xffffffffULL ? 0xffffffffULL : sz);
        }
    }
    return total;
}

struct ExactCtx { const char *want; };
static bool pred_exact(const char *name, void *p) {
    return strcmp(name, ((ExactCtx *)p)->want) == 0;
}

struct TwoSubCtx { const char *a; const char *b; };
static bool pred_two_sub(const char *name, void *p) {
    TwoSubCtx *c = (TwoSubCtx *)p;
    return strstr(name, c->a) && strstr(name, c->b);
}

static uint32_t resolve_dart_one(const SymTab &st, const char *name, uint32_t *out_sz) {
    ExactCtx ctx{name};
    FoundSym cands[8];
    int n = collect_funcs(st, pred_exact, &ctx, cands, 8);
    if (n != 1) {
        LOGW("dart sym '%s': %d candidates -> fail-closed", name, n);
        for (int i = 0; i < n && i < 8; ++i)
            LOGW("  candidate va=0x%x size=%u", cands[i].va, cands[i].size);
        return 0;
    }
    if (cands[0].size < 32) {
        LOGW("dart sym '%s': suspicious size %u -> fail-closed", name, cands[0].size);
        return 0;
    }
    if (out_sz) *out_sz = cands[0].size;
    return cands[0].va;
}

static void resolve_all_once() {
    memset(&g_targets, 0, sizeof(g_targets));
    xz_crc32_init();
    xz_crc64_init();

    char apk[512] = {0};
    if (!find_apk_path(apk, sizeof(apk))) return;
    int fd = open(apk, O_RDONLY | O_CLOEXEC);
    if (fd < 0) { LOGW("open apk failed"); return; }
    struct stat stt;
    if (fstat(fd, &stt) != 0) { close(fd); return; }
    ZipEnt libapp, launcher;
    find_zip_entries(fd, (uint64_t)stt.st_size, &libapp, &launcher);
    if (!libapp.found || !launcher.found) {
        LOGW("apk missing target libs (libapp=%d launcher=%d)", libapp.found, launcher.found);
        close(fd);
        return;
    }

    // --- libapp.so: Dart symbols ---
    {
        uint8_t *elf = nullptr;
        size_t elf_sz = 0;
        if (extract_debugdata(fd, libapp, "libapp.so", &elf, &elf_sz)) {
            SymTab st;
            if (symtab_init(elf, elf_sz, &st)) {
                uint32_t sz = 0;
                g_targets.showShortcutMenu = resolve_dart_one(st, "Workspace._showShortcutMenu", &sz);
                g_targets.hideShortcutMenuOverlay = resolve_dart_one(st, "ShortcutMenuHelper.hideOverlay", nullptr);
                g_targets.calcAdaptiveMenuWidth = resolve_dart_one(st, "ShortcutMenuUtils.calcAdaptiveMenuWidth", nullptr);
                g_targets.getVisualHeight = resolve_dart_one(st, "ShortcutMenuUtils.getVisualHeight", nullptr);
                g_targets.calcShortcutMenuPositionAtPoint = resolve_dart_one(st, "ShortcutMenuUtils.calcShortcutMenuPositionAtPoint", nullptr);
                g_targets.calcPositionInfo = resolve_dart_one(st, "ShortcutMenuUtils.calcPositionInfo", nullptr);
                LOGI("dart resolved: show=0x%x hide=0x%x width=0x%x height=0x%x pos=0x%x calcinfo=0x%x",
                     g_targets.showShortcutMenu, g_targets.hideShortcutMenuOverlay,
                     g_targets.calcAdaptiveMenuWidth,
                     g_targets.getVisualHeight, g_targets.calcShortcutMenuPositionAtPoint,
                     g_targets.calcPositionInfo);
            } else {
                LOGW("libapp debugdata ELF has no usable symtab");
            }
            free(elf);
        }
    }

    // --- libapp_launcher.so: Rust on_motion_event_v2 (LauncherUi) ---
    bool motion_resolved = false;
    {
        uint8_t *elf = nullptr;
        size_t elf_sz = 0;
        if (extract_debugdata(fd, launcher, "libapp_launcher.so", &elf, &elf_sz)) {
            SymTab st;
            if (symtab_init(elf, elf_sz, &st)) {
                TwoSubCtx ctx{"on_motion_event_v2", "10LauncherUi"};
                FoundSym cands[8];
                int n = collect_funcs(st, pred_two_sub, &ctx, cands, 8);
                if (n == 1 && cands[0].size >= 64) {
                    g_targets.motionV2Rva = cands[0].va;
                    g_targets.motionV2Size = cands[0].size;
                    motion_resolved = true;
                    LOGI("rust resolved: on_motion_event_v2 rva=0x%x size=%u",
                         cands[0].va, cands[0].size);
                } else {
                    LOGW("rust on_motion_event_v2 candidates=%d, try shape fallback", n);
                    for (int i = 0; i < n && i < 8; ++i)
                        LOGW("  candidate rva=0x%x size=%u", cands[i].va, cands[i].size);
                }
            } else {
                LOGW("launcher debugdata ELF has no usable symtab, try shape fallback");
            }
            free(elf);
        } else {
            LOGW("launcher debugdata unavailable, try shape fallback");
        }
    }
    if (!motion_resolved) {
        // 不依赖符号表的第二路径：入口指令形状 + 日志字面量引用校验（唯一候选才采用）。
        uint32_t rva = hh_resolve_launcher_touch_shape();
        if (rva) {
            g_targets.motionV2Rva = rva;
            g_targets.motionV2Size = 0;
            LOGI("rust shape fallback: on_motion_event_v2 rva=0x%x", rva);
        } else {
            LOGW("rust on_motion_event_v2 unresolved (debugdata+shape) -> fail-closed");
        }
    }
    close(fd);
    g_targets.ready = 1;
    LOGI("resolve done: ready=%d", g_targets.ready);
}

} // namespace

const HhRuntimeTargets *hh_runtime_resolve_once(void) {
    pthread_once(&g_once, resolve_all_once);
    return &g_targets;
}

uint8_t *hh_read_apk_entry(const char *entry_name, size_t *out_size) {
    if (out_size) *out_size = 0;
    if (!entry_name || !out_size) return nullptr;
    char apk[512] = {0};
    if (!find_apk_path(apk, sizeof(apk))) return nullptr;
    int fd = open(apk, O_RDONLY | O_CLOEXEC);
    if (fd < 0) return nullptr;
    struct stat stt;
    if (fstat(fd, &stt) != 0) { close(fd); return nullptr; }
    ZipEnt ent;
    if (!find_zip_entry_by_name(fd, (uint64_t)stt.st_size, entry_name, &ent) ||
        ent.size == 0 || ent.size > (64u << 20)) {
        close(fd);
        return nullptr;
    }
    uint8_t *buf = (uint8_t *)malloc((size_t)ent.size);
    if (!buf) { close(fd); return nullptr; }
    if (!pread_all(fd, buf, (size_t)ent.size, ent.data_off)) {
        free(buf);
        close(fd);
        return nullptr;
    }
    close(fd);
    *out_size = (size_t)ent.size;
    return buf;
}
