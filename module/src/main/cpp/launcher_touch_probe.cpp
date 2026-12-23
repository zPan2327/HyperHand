// libapp_launcher.so 触摸分发接管（Phase 0 / U1 验证）。
//
// 目标：真机验证「原生菜单弹出后，手指不松开滑动」时，在 MotionEvent 进入 Flutter 前
// 吞掉 MOVE（不转发），UP 仍转发，从而：
//   1) 不触发桌面编辑模式/拖拽图标；
//   2) Flutter 手势正常收尾，原生菜单保持显示；
//   3) 正常触摸（未 arm 时）完全透传，无行为变化。
//
// 证据（RELEASE-8.01.03.343 / libapp_launcher.so）：
//   - 真实触摸走 on_motion_event_v2 RVA 0x7a442c（libapp_launcher.so），
//     入口 4 指令：d101c3ff a9037bfd a9045ff8 a90557f6（已真机探针验证命中）。
//   - 调用方 /system_ext/lib64/libhyper_os_app_public.so RVA 0x768ec：
//     调用本函数后无论返回 0 或非 0，都在 0x76c80 调 MotionEvent::drop 并释放；
//     返回值 w0 作为“是否已消费”向上传递，正常路径固定返回 0。
//   - 因此「吞事件」= 不调原函数、直接 return 0；事件由调用方 drop，不泄漏。
//   - v1（RVA 0x7a4060）在真机触摸路径上未触发；不安装，减少风险。
//
// 安全：入口指纹不匹配则拒绝安装（fail-closed）；arm 窗口仅 1.5s，且仅在
// Dart 侧 Workspace._showShortcutMenu hook 命中后打开；任何 UP/CANCEL/超时/多指均关闭窗口。

#include "launcher_touch_probe.h"
#include "runtime_resolver.h"

#include <android/log.h>
#include <dlfcn.h>
#include <elf.h>
#include <math.h>
#include <pthread.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/mman.h>
#include <sys/system_properties.h>
#include <time.h>
#include <unistd.h>
#include <atomic>

#define LOG_TAG "HyperHandTouch"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

// 当前桌面版本：libapp_launcher.so on_motion_event_v2 (FlutterSceneWrapper<...LauncherUi>)
static const uint32_t kMotionV2Rva = 0x7a442cU;
static const uint32_t kMotionV2Expect[4] = {0xd101c3ffU, 0xa9037bfdU, 0xa9045ff8U, 0xa90557f6U};
// 接管生命周期绑定「本次手势」：只要原生菜单仍处于打开状态（g_menu_open，由 Dart
// hideOverlay hook 维护），滑选可持续任意时长（每吞一次 MOVE 续期）；超时窗口仅在
// 菜单关闭 hook 失灵时兜底。UP / CANCEL / 新 DOWN（上一根手指已结束）/ hide 立即结束。
static const long kArmWindowMs = 20000;

// 菜单布局（Flutter 逻辑像素，按原生按下态逐像素实测标定）：
//   - 顶栏：上边距 8 + 按钮高 44；列表从 58 开始；每行高 44；底部留白 8（所以 66 = 58 + 8）
static const float kMenuListTopLogical = 58.0f;
static const float kMenuRowHLogical = 44.0f;
// 方向判定：发生在「拖向 x 轴另一侧」前先等手指移动超过这个物理像素阈值
static const float kDirDecidePx = 30.0f;

typedef int32_t (*GetActionMaskedFn)(const void *);
typedef float (*GetAxisFn)(const void *, size_t);
typedef size_t (*GetPointerCountFn)(const void *);
typedef int64_t (*GetEventTimeFn)(const void *);
typedef int32_t (*OnMotionV2Fn)(void *, void *, void *);
typedef void (*SetLocationFn)(void *, float, float);

static GetActionMaskedFn g_getActionMasked = nullptr;
static GetAxisFn g_getRawX = nullptr;
static GetAxisFn g_getRawY = nullptr;
static GetPointerCountFn g_getPointerCount = nullptr;
static GetEventTimeFn g_getEventTime = nullptr;
static OnMotionV2Fn g_origV2 = nullptr;
static SetLocationFn g_setLocation = nullptr;

static pthread_once_t g_api_once = PTHREAD_ONCE_INIT;
static float g_down_x = 0.0f, g_down_y = 0.0f;
static std::atomic<int64_t> g_arm_until_ms{0};
static std::atomic<int64_t> g_arm_at_ms{0};
static std::atomic<uint32_t> g_arm_count{0};
static std::atomic<uint32_t> g_swallow_count{0};
static std::atomic<int> g_hover_row{-2}; // -2 = 尚未计算；-1 = 面板外/顶栏
static std::atomic<int> g_last_enabled_log{-1};
static float g_density = 0.0f;

// ---- 菜单开合状态 + 「再次点击宿主图标 → 关菜单并打开 App」（旧 OS3 体验移植） ----
static std::atomic<int> g_menu_open{0};
static float g_host_x = 0.0f, g_host_y = 0.0f; // 宿主图标按下锚点（物理像素，主线程读写）
static std::atomic<int> g_icon_tap_candidate{0};
static float g_icon_tap_down_x = 0.0f, g_icon_tap_down_y = 0.0f;
static int64_t g_icon_tap_down_ms = 0;
static const float kIconTapSlopPx = 150.0f;    // 与原按下锚点最大偏移（约 50dp，半个格子）
static const float kIconTapMoveSlopPx = 30.0f; // 判定为点按期间允许的抖动
static std::atomic<int> g_dir_decided{0};      // 本轮 armed 手势的方向判定：0 未定，1 已定（滑选或拖图标）
static float g_top_hover_x = -1e9f;           // 顶栏区内上次发 HOVER 的 x（主线程）

static int64_t now_ms() {
    timespec ts{};
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return (int64_t)ts.tv_sec * 1000 + ts.tv_nsec / 1000000;
}

// 物理像素 = 逻辑像素 * density。
// 实测（相机/微信/设置三组菜单按下态逐像素标定）：桌面 Flutter 的实际换算比例
// = 系统 density(480/160=3.0) × 1.01875 = 3.05625（persist.sys.hyper_view_scale=true）。
// 错误地按 3.0 算会让覆盖层整体偏左/偏上、宽高偏小（dock 菜单上最明显）。
static float density() {
    if (g_density <= 0.0f) {
        char p[PROP_VALUE_MAX] = {0};
        int n = __system_property_get("ro.sf.lcd_density", p);
        int dpi = (n > 0) ? atoi(p) : 0;
        float base = (dpi > 0) ? ((float)dpi / 160.0f) : 3.0f;
        char sc[PROP_VALUE_MAX] = {0};
        int sn = __system_property_get("persist.sys.hyper_view_scale", sc);
        bool hyperScale = (sn > 0 && strcmp(sc, "true") == 0);
        const float kHyperViewScale = 1.01875f;
        g_density = base * (hyperScale ? kHyperViewScale : 1.0f);
        LOGI("density=%.4f (base=%.2f hyperScale=%d)", (double)g_density,
             (double)base, hyperScale ? 1 : 0);
    }
    return g_density;
}

// 物理像素坐标 -> 菜单命中行：
//   >=0 : 列表项行号
//   -2  : 面板顶部操作栏（顶栏图标行 / 应用信息等），松手按原始坐标注入原生 tap
//   -1  : 面板外
static int compute_menu_row(float xpx, float ypx) {
    double w = 0, h = 0, px = 0, py = 0;
    int top_n = 0, rows = 0, rh[8] = {0};
    if (!hh_geom_state_get2(&w, &h, &px, &py, &top_n, &rows, rh)) return -1;
    float den = density();
    float left = (float)px * den;
    float top = (float)py * den;
    float width = (float)w * den;
    float height = (float)h * den;
    if (width <= 0 || height <= 0) return -1;
    if (xpx < left || xpx > left + width || ypx < top || ypx > top + height) return -1;
    float rel = ypx - (top + kMenuListTopLogical * den);
    if (rel < 0.0f) return -2; // 顶栏操作区（上边距 8 + 按钮 44）
    if (rows < 1) {
        // rows==0 表示纯顶栏菜单（如指南针 h=60：8+44+8，只有顶栏按钮，没有任何列表行）。
        // 不能再兜底成 1 行，否则面板底部 2dp 会被误判成「菜单行 0」。
        if ((double)h < kMenuListTopLogical + 8.0) return -1;
        rows = (int)lround(((double)h - (kMenuListTopLogical + 8.0)) / kMenuRowHLogical);
        if (rows < 1) return -1;
    }
    if (rows > 8) rows = 8;
    float acc = 0.0f;
    for (int i = 0; i < rows; ++i) {
        acc += (float)(rh[i] > 0 ? rh[i] : 44) * den;
        if (rel < acc) return i;
    }
    return rows - 1;
}

static void resolve_api() {
    // OS4: input_MotionEvent_* 由 /system_ext/lib64/libhyper_os_ui_public.so 导出。
    const char *libs[] = {"libhyper_os_ui_public.so", "libandroid.so", nullptr};
    void *handles[3] = {nullptr, nullptr, nullptr};
    int nh = 0;
    for (int i = 0; libs[i]; ++i) {
        void *h = dlopen(libs[i], RTLD_NOW | RTLD_NOLOAD);
        if (!h) h = dlopen(libs[i], RTLD_NOW);
        if (h) handles[nh++] = h;
    }
    auto get = [&](const char *name) -> void * {
        void *p = dlsym(RTLD_DEFAULT, name);
        if (p) return p;
        for (int i = 0; i < nh; ++i) {
            p = dlsym(handles[i], name);
            if (p) return p;
        }
        return nullptr;
    };
    g_getActionMasked = (GetActionMaskedFn)get("input_MotionEvent_getActionMasked");
    g_getRawX = (GetAxisFn)get("input_MotionEvent_getRawX");
    g_getRawY = (GetAxisFn)get("input_MotionEvent_getRawY");
    g_getPointerCount = (GetPointerCountFn)get("input_MotionEvent_getPointerCount");
    g_getEventTime = (GetEventTimeFn)get("input_MotionEvent_getEventTime");
    g_setLocation = (SetLocationFn)get("input_MotionEvent_setLocation");
    if (!g_getActionMasked || !g_getRawX || !g_getRawY || !g_getPointerCount || !g_getEventTime) {
        LOGW("resolve input_MotionEvent_* failed (masked=%p x=%p y=%p n=%p t=%p)",
             (void *)g_getActionMasked, (void *)g_getRawX, (void *)g_getRawY,
             (void *)g_getPointerCount, (void *)g_getEventTime);
    } else {
        LOGI("resolved input_MotionEvent_* ok");
    }
}

// 构造「原指令 4 条 + 跳回 target+16」的可调用 trampoline。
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
        LOGW("mprotect call trampoline RX failed");
        munmap(mem, (size_t)ps);
        return nullptr;
    }
    return mem;
}

// 入口 16 字节替换为 ldr x16,#8 ; br x16 ; .quad replacement（只支持前 4 条非 PC 相对指令）。
// expect == nullptr 表示调用方已按运行时解析 + 通用形状校验通过。
static int patch_entry(uintptr_t target, uintptr_t replacement, const uint32_t *expect) {
    if (expect) {
        uint32_t got[4] = {0, 0, 0, 0};
        memcpy(got, (const void *)target, 16);
        if (memcmp(got, expect, 16) != 0) {
            LOGW("REFUSE hook target=0x%lx entry mismatch got=%08x %08x %08x %08x",
                 (unsigned long)target, got[0], got[1], got[2], got[3]);
            return -1;
        }
    }
    long ps = sysconf(_SC_PAGESIZE);
    if (ps <= 0) ps = 4096;
    uintptr_t page = target & ~(uintptr_t)(ps - 1);
    uintptr_t end = (target + 16 + (uintptr_t)ps - 1) & ~(uintptr_t)(ps - 1);
    if (mprotect((void *)page, (size_t)(end - page), PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        LOGW("mprotect target page 0x%lx failed", (unsigned long)page);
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

// Rust 函数常见序言：sub sp,sp,#imm（或 stp x29,x30,[sp,#-imm]!）；且前 4 条可安全搬迁。
static bool valid_rust_entry_shape(const uint32_t w[4]) {
    bool prologue = ((w[0] & 0xffc003ffU) == 0xd10003ffU) || // sub sp, sp, #imm
                    ((w[0] & 0xffc07fffU) == 0xa98079fdU);  // stp x29,x30,[sp,#-imm]!
    if (!prologue) return false;
    for (int i = 0; i < 4; ++i) if (is_pc_rel(w[i])) return false;
    return true;
}

} // namespace

extern "C" void hh_menu_on_show(void) {
    // 每次菜单弹出：重置共享几何状态（等待本轮 Dart 几何计算重新写齐）。
    hh_geom_state_reset();
    g_hover_row.store(-2, std::memory_order_relaxed);
    // 开关由 SystemUI host 同步到属性（SystemProperties.set），默认关闭（未设置为 0 不接管）。
    char prop[PROP_VALUE_MAX] = {0};
    int n = __system_property_get("debug.hh.swallow", prop);
    int enabled = (n > 0 && prop[0] == '1') ? 1 : 0;
    int prev = g_last_enabled_log.exchange(enabled, std::memory_order_relaxed);
    if (prev != enabled) LOGI("feature enabled=%d (debug.hh.swallow)", enabled);
    if (!enabled) {
        g_arm_until_ms.store(0, std::memory_order_relaxed);
        g_menu_open.store(0, std::memory_order_relaxed);
        return;
    }
    int64_t now = now_ms();
    g_arm_at_ms.store(now, std::memory_order_relaxed);
    g_arm_until_ms.store(now + kArmWindowMs, std::memory_order_relaxed);
    g_swallow_count.store(0, std::memory_order_relaxed);
    g_icon_tap_candidate.store(0, std::memory_order_relaxed);
    g_dir_decided.store(0, std::memory_order_relaxed);
    g_menu_open.store(1, std::memory_order_release);
    uint32_t c = g_arm_count.fetch_add(1, std::memory_order_relaxed) + 1;
    LOGI("MENU_SHOW #%u armed for %ldms", c, kArmWindowMs);
}

extern "C" void hh_menu_on_hide(void) {
    // 注意：不清理 g_icon_tap_candidate —— 菜单常因「本次点按的 DOWN」就开始关闭，
    // 候选要保留到 UP 才能判定为「再次点击宿主图标」。候选只在主线程的 DOWN/MOVE/UP 清理。
    g_menu_open.store(0, std::memory_order_release);
    // 菜单已关闭：立刻结束接管，后续 MOVE 全部透传（不再吞事件导致桌面按下态/拖拽残留）。
    g_arm_until_ms.store(0, std::memory_order_relaxed);
    g_hover_row.store(-2, std::memory_order_relaxed);
    LOGI("MENU_HIDE");
}

// on_motion_event_v2(&self, ui_token_ptr, MotionEvent*) -> bool handled
// 契约：返回后调用方负责 drop MotionEvent；正常路径返回 0。
extern "C" int32_t hh_on_motion_event_v2(void *self, void *ui_token, void *event) {
    pthread_once(&g_api_once, resolve_api);
    if (!event || !g_getActionMasked || !g_getRawX || !g_getRawY) {
        return g_origV2 ? g_origV2(self, ui_token, event) : 0;
    }

    int32_t action = g_getActionMasked(event);
    size_t pointers = g_getPointerCount ? g_getPointerCount(event) : 1;
    // 记录本次触摸的按下位置：滑选松手转发 UP 时要把坐标改回这里，
    // 否则 Flutter 只看到 DOWN(图标) + UP(菜单行)，桌面会按 UP 位置把图标拖走。
    if (action == 0) {
        g_down_x = g_getRawX(event, 0);
        g_down_y = g_getRawY(event, 0);
    }
    int64_t now = now_ms();
    int64_t until = g_arm_until_ms.load(std::memory_order_relaxed);
    // 只要菜单还开着就继续接管当前手势（滑选时长不再受固定窗口限制）；
    // 菜单关闭后 only 剩超时窗口兜底。
    bool armed = until > 0 &&
                 (now <= until || g_menu_open.load(std::memory_order_acquire) != 0);
    // 新的一次 DOWN = 新触摸流开始（上一根手指早已结束，或用户再次点菜单/图标）：
    // 立刻结束接管并清窗口，让事件走普通路径（含 ICON_TAP 判定与透传）。
    if (action == 0 && until != 0) {
        g_arm_until_ms.store(0, std::memory_order_relaxed);
        armed = false;
        LOGI("ARM CLEARED by new DOWN");
    }

    if (armed) {
        float x = g_getRawX(event, 0), y = g_getRawY(event, 0);
        if (action == 2 /*MOVE*/ && pointers == 1) {
            // 滑动续期：手指在滑选期间一直保持接管。
            g_arm_until_ms.store(now + kArmWindowMs, std::memory_order_relaxed);
            // 方向判定（每轮只判一次）：用户要的是「朝菜单滑选」还是「拖图标」：
            //   - 菜单在图标上方时，手指方向落在 x 轴以下（三四象限，dy>=0）→ 拖图标；
            //   - 菜单在图标下方时，手指方向落在 x 轴以上（一二象限，dy<=0）→ 拖图标；
            // 判为拖图标：立刻放弃接管，原样转发当前 MOVE 及后续事件给 Flutter 原生拖动。
            if (g_dir_decided.load(std::memory_order_relaxed) == 0) {
                float mdx = x - g_down_x, mdy = y - g_down_y;
                if (fabsf(mdx) + fabsf(mdy) >= kDirDecidePx) {
                    double w = 0, h = 0, px = 0, py = 0;
                    int top_n = 0, rows = 0, rh[8] = {0};
                    bool have_geo = hh_geom_state_get2(&w, &h, &px, &py,
                                                       &top_n, &rows, rh) != 0;
                    // 首个 MOVE 常比 Dart 几何计算早 ~15ms，几何未就绪时禁止猜方向：
                    // 否则默认 menu_above=true 会把「横向滑向顶栏」误判为三四象限拖图标，
                    // 直接 PASS CANCEL 掐断纯顶栏菜单（指南针/米家）的滑选。等下一条 MOVE
                    // 几何就绪后再判；几何始终不来则由 20s 兜底窗口与 UP 转发收尾。
                    if (have_geo) {
                        double den = (double)density();
                        double menu_cy = (py + h * 0.5) * den;
                        bool menu_above = menu_cy < (double)g_down_y;
                        bool drag_away;
                        if (rows <= 0) {
                            // 纯顶栏菜单（无列表项，如指南针）：顶栏是唯一滑选目标，
                            // 用「朝顶栏按钮中心」的向量投影判定，而不是 dy 符号——
                            // 侧上方顶栏常被水平滑到，dy 可能略正，dy>=0 判拖会误杀。
                            double tcx = (px + w * 0.5) * den;
                            double tcy = (py + 30.0) * den;
                            double vx = tcx - (double)g_down_x;
                            double vy = tcy - (double)g_down_y;
                            double vlen = sqrt(vx * vx + vy * vy);
                            double dot = (double)mdx * vx + (double)mdy * vy;
                            drag_away = (vlen > 1.0 && dot < 0.0);
                            LOGI("DIR topbar-only tc=(%.1f,%.1f) dot=%.1f drag=%d",
                                 tcx, tcy, dot, drag_away ? 1 : 0);
                        } else {
                            // 有列表项：保留用户指定的方向象限规则（三四象限 / 一二象限拖图标）。
                            drag_away = menu_above ? (mdy >= 0.0f) : (mdy <= 0.0f);
                        }
                        if (drag_away) {
                            g_arm_until_ms.store(0, std::memory_order_relaxed);
                            g_dir_decided.store(1, std::memory_order_relaxed);
                            g_hover_row.store(-2, std::memory_order_relaxed);
                            g_icon_tap_candidate.store(0, std::memory_order_relaxed);
                            uint32_t swallowed = g_swallow_count.load(std::memory_order_relaxed);
                            int32_t rr = g_origV2 ? g_origV2(self, ui_token, event) : 0;
                            LOGI("PASS CANCEL after_moves=%u reason=DRAG dir=(%.1f,%.1f) "
                                 "menuAbove=%d rows=%d",
                                 swallowed, (double)mdx, (double)mdy,
                                 menu_above ? 1 : 0, rows);
                            return rr;
                        }
                        g_dir_decided.store(1, std::memory_order_relaxed);
                    }
                }
            }
            // 关键：吞掉 MOVE —— 不调用原函数，返回 0；调用方会 drop 该事件。
            uint32_t n = g_swallow_count.fetch_add(1, std::memory_order_relaxed) + 1;
            if (n <= 3 || (n % 20) == 0) {
                LOGI("SWALLOW MOVE #%u n=%zu x=%.1f y=%.1f", n, pointers, (double)x, (double)y);
            }
            // 命中行在 native 内计算：只在走进行/离开行时打一条日志，替代 120Hz 逐事件日志。
            // 顶栏区（row=-2）内横向移动没有“行变化”，按 x 位移 18px 补发一次
            // HOVER，让 SystemUI 能判断悬停到哪个顶栏按钮（高亮 + 震动）。
            int row = compute_menu_row(x, y);
            int prev = g_hover_row.load(std::memory_order_relaxed);
            bool emit = (row != prev);
            if (!emit && row == -2 && fabsf(x - g_top_hover_x) >= 18.0f) emit = true;
            if (emit) {
                g_hover_row.store(row, std::memory_order_relaxed);
                if (row == -2) g_top_hover_x = x;
                LOGI("HOVER row=%d x=%.1f y=%.1f", row, (double)x, (double)y);
            }
            return 0;
        }
        if (action == 1 /*UP*/ || action == 3 /*CANCEL*/) {
            g_arm_until_ms.store(0, std::memory_order_relaxed);
            // 记录宿主图标锚点：之后菜单开着时再次点击这里 → 关菜单并打开该 App。
            g_host_x = g_down_x;
            g_host_y = g_down_y;
            int row = (action == 1) ? compute_menu_row(x, y) : -1;
            // UP 坐标改回按下位置再转发：Flutter 视角等价于「在图标上原地松手」，
            // 长按手势正常收尾、菜单保持，但不会把图标按 UP 位置拖走/并入文件夹。
            if (action == 1 && g_setLocation) {
                g_setLocation(event, g_down_x, g_down_y);
            }
            // 先把原始 UP/CANCEL 正常转发给 Flutter（结束长按手势/清理状态机），
            // 再打 PASS 日志，确保 SystemUI 注入新 tap 时旧指针流已经收尾。
            int32_t r = g_origV2 ? g_origV2(self, ui_token, event) : 0;
            LOGI("PASS %s after_moves=%u row=%d x=%.1f y=%.1f down=%.1f,%.1f setLoc=%d",
                 action == 1 ? "UP" : "CANCEL",
                 g_swallow_count.load(std::memory_order_relaxed), row,
                 (double)x, (double)y, (double)g_down_x, (double)g_down_y,
                 g_setLocation ? 1 : 0);
            g_hover_row.store(-2, std::memory_order_relaxed);
            return r;
        }
        // 其他（如多指 MOVE / DOWN）按原逻辑透传。
        return g_origV2 ? g_origV2(self, ui_token, event) : 0;
    }

    // 未 armed：正常透传；若窗口残留，遇到新 DOWN / 结束事件即清理。
    if (until != 0 && (action == 0 || action == 1 || action == 3)) {
        g_arm_until_ms.store(0, std::memory_order_relaxed);
    }

    // ---- 菜单开着时「再次点击宿主图标 → 关菜单并打开该 App」（旧 OS3 策略） ----
    // 原生 OS4 行为：菜单开着再点宿主图标只会关菜单、不会打开 App。
    // 这里检测「短按 + 无位移 + 落在宿主锚点附近 + 不在菜单面板内」，先转发原事件让原生关菜单，
    // 再打 ICON_TAP_OPEN 由 SystemUI 等关闭动画结束后在原图标处补一次原生 tap 打开 App。
    // 注意：DOWN 一落下原生就可能开始关菜单（hideOverlay → g_menu_open=0），
    // 所以只有「arm」受 menu_open 约束；后续 MOVE/UP 依据候选状态继续判定。
    if (g_menu_open.load(std::memory_order_acquire) && action == 0 /*DOWN*/) {
        g_icon_tap_candidate.store(0, std::memory_order_relaxed);
        if (pointers == 1) {
            float x = g_getRawX(event, 0), y = g_getRawY(event, 0);
            float dx = x - g_host_x, dy = y - g_host_y;
            bool near_host = (dx >= -kIconTapSlopPx && dx <= kIconTapSlopPx &&
                              dy >= -kIconTapSlopPx && dy <= kIconTapSlopPx);
            bool inside_panel = (compute_menu_row(x, y) != -1);
            if (near_host && !inside_panel) {
                g_icon_tap_down_x = x;
                g_icon_tap_down_y = y;
                g_icon_tap_down_ms = now;
                g_icon_tap_candidate.store(1, std::memory_order_relaxed);
                LOGI("ICON_TAP_ARM x=%.1f y=%.1f host=%.1f,%.1f", (double)x, (double)y,
                     (double)g_host_x, (double)g_host_y);
            }
        }
    }
    if (action == 2 /*MOVE*/ && g_icon_tap_candidate.load(std::memory_order_relaxed)) {
        float x = g_getRawX(event, 0), y = g_getRawY(event, 0);
        if (pointers != 1 ||
            fabsf(x - g_icon_tap_down_x) > kIconTapMoveSlopPx ||
            fabsf(y - g_icon_tap_down_y) > kIconTapMoveSlopPx) {
            g_icon_tap_candidate.store(0, std::memory_order_relaxed);
            LOGI("ICON_TAP_CANCEL move");
        }
    }
    if (action == 1 /*UP*/ || action == 3 /*CANCEL*/) {
        int cand = g_icon_tap_candidate.exchange(0, std::memory_order_relaxed);
        if (cand && action == 1 && pointers == 1) {
            float x = g_getRawX(event, 0), y = g_getRawY(event, 0);
            int64_t dur = now - g_icon_tap_down_ms;
            if (dur <= 600 &&
                fabsf(x - g_icon_tap_down_x) <= kIconTapMoveSlopPx &&
                fabsf(y - g_icon_tap_down_y) <= kIconTapMoveSlopPx) {
                int32_t rr = g_origV2 ? g_origV2(self, ui_token, event) : 0;
                LOGI("ICON_TAP_OPEN host=%.1f,%.1f x=%.1f y=%.1f dur=%lld",
                     (double)g_host_x, (double)g_host_y, (double)x, (double)y,
                     (long long)dur);
                return rr;
            }
        }
    }
    return g_origV2 ? g_origV2(self, ui_token, event) : 0;
}

void launcher_touch_probe_install(uintptr_t base) {
    if (!base) {
        LOGW("launcher base is null, skip");
        return;
    }
    const HhRuntimeTargets *rt = hh_runtime_resolve_once();
    bool runtime = (rt && rt->motionV2Rva != 0);
    uint32_t rva = runtime ? rt->motionV2Rva : kMotionV2Rva;
    uintptr_t addr = base + rva;
    LOGI("launcher probe begin base=0x%lx rva=0x%x src=%s target=0x%lx",
         (unsigned long)base, rva, runtime ? "runtime" : "static", (unsigned long)addr);
    uint32_t orig[4] = {0, 0, 0, 0};
    memcpy(orig, (const void *)addr, 16);
    if (runtime) {
        if (!valid_rust_entry_shape(orig)) {
            LOGW("REFUSE launcher hook runtime rva=0x%x bad prologue/PC-rel "
                 "got=%08x %08x %08x %08x", rva, orig[0], orig[1], orig[2], orig[3]);
            return;
        }
    } else if (memcmp(orig, kMotionV2Expect, 16) != 0) {
        LOGW("REFUSE launcher hook v2 rva=0x%x entry mismatch "
             "got=%08x %08x %08x %08x expect=%08x %08x %08x %08x",
             rva, orig[0], orig[1], orig[2], orig[3],
             kMotionV2Expect[0], kMotionV2Expect[1], kMotionV2Expect[2], kMotionV2Expect[3]);
        return;
    }
    void *tramp = make_call_trampoline(addr, orig);
    if (!tramp) {
        LOGW("make_call_trampoline failed");
        return;
    }
    g_origV2 = (OnMotionV2Fn)tramp;
    int rc = patch_entry(addr, (uintptr_t)&hh_on_motion_event_v2,
                         runtime ? nullptr : kMotionV2Expect);
    LOGI("launcher hook[v2] rva=0x%x src=%s addr=0x%lx tramp=%p rc=%d",
         rva, runtime ? "runtime" : "static", (unsigned long)addr, tramp, rc);
}
