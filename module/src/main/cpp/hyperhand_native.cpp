// HyperHand 的 native 侧入口。
//
// HyperOS 4 桌面是 Flutter + Rust，APK 零 dex，Java 入口不会触发；
// 唯一能站进桌面进程的是 META-INF/xposed/native_init.list 加载的 native 库。
//
// 当前阶段：摸清桌面进程内 so 布局（libapp.so 的加载基址/大小），
// 这是后续解析 Dart AOT 快照、做 VA patch 的前提。

#include <jni.h>
#include <android/log.h>
#include <unistd.h>
#include <stdlib.h>
#include <string.h>
#include <stdio.h>
#include <pthread.h>
#include <time.h>
#include <link.h>
#include <elf.h>
#include "hook_health.h"
#include "libapp_probe.h"
#include "launcher_touch_probe.h"

#define LOG_TAG "HyperHandN"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

static void log_process(void) {
    char buf[256];
    FILE *f = fopen("/proc/self/cmdline", "rb");
    if (f) {
        size_t n = fread(buf, 1, sizeof(buf) - 1, f);
        fclose(f);
        if (n > 0) {
            buf[n] = '\0';
            LOGI("native lib loaded: process=%s pid=%d", buf, getpid());
            return;
        }
    }
    LOGI("native lib loaded: process=? pid=%d", getpid());
}

// ---------------------------------------------------------------------------
// so 布局探测
// ---------------------------------------------------------------------------

// 只关心这几个库；其余全部跳过，避免刷屏。
static bool interesting(const char *name) {
    if (!name) return false;
    return strstr(name, "libapp.so") ||
           strstr(name, "libapp_launcher.so") ||
           strstr(name, "libhyper_os_flutter.so") ||
           strstr(name, "libflutter.so") ||
           strstr(name, "libhyperhand_native.so") ||
           strstr(name, "libhyperlight_desktop.so") ||
           strstr(name, "libHyperCeilerNative.so");
}

// libapp.so 探测只需跑一次。
static pthread_once_t s_probe_once = PTHREAD_ONCE_INIT;
static char s_app_path[512] = {0};
static uintptr_t s_app_base = 0;
static size_t s_app_memsz = 0;
static uintptr_t s_launcher_base = 0;
static volatile int s_launcher_probed = 0;

static void run_libapp_probe(void) {
    if (s_app_path[0]) probe_libapp(s_app_base, s_app_memsz);
}

// dl_iterate_phdr 的回调：打印每个目标 so 的基址和段信息。
static int phdr_callback(struct dl_phdr_info *info, size_t /*size*/, void *data) {
    const char *tag = static_cast<const char *>(data);
    const char *name = info->dlpi_name;
    if (!interesting(name)) return 0;

    // dlpi_addr 是 ELF 的加载基址（PT_LOAD 的第一个映射起点）。
    uintptr_t base = static_cast<uintptr_t>(info->dlpi_addr);

    // 找出 PT_LOAD 段覆盖范围，得到 so 在内存中的总跨度。
    uintptr_t lo = 0, hi = 0;
    int load_count = 0;
    for (int i = 0; i < info->dlpi_phnum; ++i) {
        const ElfW(Phdr) &ph = info->dlpi_phdr[i];
        if (ph.p_type == PT_LOAD) {
            uintptr_t s = base + ph.p_vaddr;
            uintptr_t e = s + ph.p_memsz;
            if (load_count == 0 || s < lo) lo = s;
            if (load_count == 0 || e > hi) hi = e;
            load_count++;
        }
    }
    LOGI("[%s] so=%s base=0x%lx span=0x%lx-0x%lx size=0x%lx PT_LOAD=%d",
         tag, name ? name : "(main)", (unsigned long)base,
         (unsigned long)lo, (unsigned long)hi, (unsigned long)(hi - lo), load_count);

    // 记住 libapp.so 的路径/基址，供 pthread_once 探测（必须在回调外做，
    // 否则会在 dl_iterate_phdr 持锁时 open/mmap）。
    if (name && strstr(name, "/libapp.so")) {
        strncpy(s_app_path, name, sizeof(s_app_path) - 1);
        s_app_base = base;
        s_app_memsz = hi - lo;
    }
    if (name && strstr(name, "libapp_launcher.so") && s_launcher_base == 0) {
        s_launcher_base = base;
    }
    return 0;
}

static void dump_layout(const char *tag) {
    LOGI("=== dump %s begin ===", tag);
    dl_iterate_phdr(phdr_callback, const_cast<char *>(tag));
    LOGI("=== dump %s end ===", tag);
    // 只在 libapp.so 出现后触发一次深度探测。
    if (s_app_path[0]) pthread_once(&s_probe_once, run_libapp_probe);
    // libapp_launcher.so（Rust + Flutter embedder）触摸分发只读探针。
    if (s_launcher_base && !s_launcher_probed) {
        s_launcher_probed = 1;
        launcher_touch_probe_install(s_launcher_base);
    }
}

// 直接读 /proc/self/maps 的补充路径（native 进程自己有权限，shell 没有）。
// dl_iterate_phdr 只能看到 dlopen 注册过的库；Flutter 有时用 android_dlopen_ext
// 或直接从 apk 里 mmap，这一路能兜住。
static void dump_maps(const char *tag) {
    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) {
        LOGW("[%s] open /proc/self/maps failed", tag);
        return;
    }
    char line[512];
    while (fgets(line, sizeof(line), f)) {
        if (!interesting(line)) continue;
        // 去掉尾部换行，避免日志串成两行。
        size_t n = strlen(line);
        while (n > 0 && (line[n-1] == '\n' || line[n-1] == '\r')) line[--n] = 0;
        LOGI("[maps %s] %s", tag, line);
    }
    fclose(f);
}

// 后台线程延迟采样：native_init 在 Zygote fork 后很早执行，
// 此时 Flutter 的 libapp.so 通常还没 dlopen，必须隔一段时间再看。
static void *sampler(void * /*arg*/) {
    const int delays[] = {2, 6, 12};
    for (int d : delays) {
        sleep(d == 2 ? 2 : (d == 6 ? 4 : 6));
        char tag[32];
        snprintf(tag, sizeof(tag), "t+%ds", d);
        dump_layout(tag);
        dump_maps(tag);
    }
    // 初始探测结束后转为 hook 健康巡检：桌面运行时/其他模块可能还原代码页，
    // 发现补丁丢失时重新写回（第三方改写只记一次 foreign，不覆盖）。
    for (;;) {
        sleep(2);
        if (hh_hook_count() > 0) hh_hooks_check_health();
    }
    return nullptr;
}

// ---------------------------------------------------------------------------
// 桌面作用域存活心跳：每 4s 输出一行带 PID 与 epoch 毫秒的 logcat。
// App 端已有 Root 检查周期，读取 HyperHandN tag 最近几行并与当前桌面 PID 比对即可。
// ---------------------------------------------------------------------------

static void *hb_loop(void * /*arg*/) {
    for (;;) {
        char cmdline[128] = {0};
        FILE *f = fopen("/proc/self/cmdline", "rb");
        if (f) {
            size_t n = fread(cmdline, 1, sizeof(cmdline) - 1, f);
            fclose(f);
            if (n > 0) {
                cmdline[n] = '\0';
                if (strncmp(cmdline, "com.miui.home", 13) == 0) {
                    struct timespec ts;
                    clock_gettime(CLOCK_REALTIME, &ts);
                    long long now_ms = (long long)ts.tv_sec * 1000LL + ts.tv_nsec / 1000000LL;
                    LOGI("hh_hb scope=com.miui.home pid=%d ts_ms=%lld", (int)getpid(), now_ms);
                }
            }
        }
        sleep(4);
    }
    return nullptr;
}

__attribute__((constructor))
static void hyperhand_native_init(void) {
    log_process();

    pthread_t hb_tid;
    if (pthread_create(&hb_tid, nullptr, hb_loop, nullptr) == 0) {
        pthread_detach(hb_tid);
    }
    dump_layout("init");
    dump_maps("init");

    pthread_t tid;
    if (pthread_create(&tid, nullptr, sampler, nullptr) == 0) {
        pthread_detach(tid);
    } else {
        LOGW("create sampler thread failed");
    }
}

JNIEXPORT jint JNI_OnLoad(JavaVM *vm, void *reserved) {
    LOGI("JNI_OnLoad pid=%d", getpid());
    return JNI_VERSION_1_6;
}
