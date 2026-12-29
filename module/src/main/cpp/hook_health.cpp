#include "hook_health.h"

#include "safe_mem.h"

#include <android/log.h>
#include <pthread.h>
#include <string.h>
#include <sys/mman.h>
#include <unistd.h>

#define LOG_TAG "HyperHandHealth"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kMaxHooks = 8;
constexpr int kPatchBytes = 16;

struct HookSlot {
    uintptr_t target;
    uint8_t stub[kPatchBytes];
    uint8_t orig[kPatchBytes];
    const char *name;
    int state; // 0=未检查 1=健康 2=已重装 3=被第三方改写 4=丢失
};

HookSlot g_slots[kMaxHooks];
int g_count = 0;
pthread_mutex_t g_lock = PTHREAD_MUTEX_INITIALIZER;

bool write_stub(uintptr_t target, const uint8_t stub[kPatchBytes]) {
    long ps = sysconf(_SC_PAGESIZE);
    if (ps <= 0) ps = 4096;
    uintptr_t page = target & ~(uintptr_t)(ps - 1);
    uintptr_t end = (target + kPatchBytes + (uintptr_t)ps - 1) & ~(uintptr_t)(ps - 1);
    if (mprotect(reinterpret_cast<void *>(page), (size_t)(end - page),
                 PROT_READ | PROT_WRITE | PROT_EXEC) != 0) {
        return false;
    }
    memcpy(reinterpret_cast<void *>(target), stub, kPatchBytes);
    __builtin___clear_cache(reinterpret_cast<char *>(target),
                            reinterpret_cast<char *>(target) + kPatchBytes);
    // 还原为可执行只读；失败时保持 RWX 也不影响代码执行，仅记录。
    if (mprotect(reinterpret_cast<void *>(page), (size_t)(end - page),
                 PROT_READ | PROT_EXEC) != 0) {
        LOGW("restore RX failed target=0x%lx", (unsigned long)target);
    }
    return true;
}

} // namespace

extern "C" void hh_hook_track(uintptr_t target, const uint8_t stub[16],
                              const uint8_t orig[16], const char *name) {
    pthread_mutex_lock(&g_lock);
    int found = -1;
    for (int i = 0; i < g_count; ++i) {
        if (g_slots[i].target == target) {
            found = i;
            break;
        }
    }
    if (found < 0 && g_count < kMaxHooks) found = g_count++;
    if (found >= 0) {
        HookSlot &s = g_slots[found];
        s.target = target;
        memcpy(s.stub, stub, kPatchBytes);
        memcpy(s.orig, orig, kPatchBytes);
        s.name = name ? name : "hook";
        s.state = 1;
        LOGI("track %s target=0x%lx", s.name, (unsigned long)target);
    } else {
        LOGW("track %s target=0x%lx: table full", name ? name : "hook",
             (unsigned long)target);
    }
    pthread_mutex_unlock(&g_lock);
}

extern "C" int hh_hook_count(void) { return g_count; }

extern "C" int hh_hooks_check_health(void) {
    int healthy = 0;
    pthread_mutex_lock(&g_lock);
    for (int i = 0; i < g_count; ++i) {
        HookSlot &s = g_slots[i];
        uint8_t cur[kPatchBytes] = {0};
        if (!hh_safe_read(s.target, cur, sizeof(cur))) {
            if (s.state != 4) {
                LOGW("lost %s target=0x%lx (unreadable)", s.name, (unsigned long)s.target);
                s.state = 4;
            }
            continue;
        }
        if (memcmp(cur, s.stub, kPatchBytes) == 0) {
            if (s.state != 1) {
                LOGI("healthy %s target=0x%lx", s.name, (unsigned long)s.target);
                s.state = 1;
            }
            ++healthy;
            continue;
        }
        if (memcmp(cur, s.orig, kPatchBytes) == 0) {
            // 代码页被丢弃/还原：重新写回补丁。
            if (write_stub(s.target, s.stub)) {
                LOGI("rearm %s target=0x%lx", s.name, (unsigned long)s.target);
                s.state = 2;
                ++healthy;
            } else {
                if (s.state != 4) {
                    LOGW("rearm failed %s target=0x%lx", s.name, (unsigned long)s.target);
                    s.state = 4;
                }
            }
            continue;
        }
        // 既不是我们的 stub 也不是原始指令：被其他模块/运行时改写，拒绝覆盖。
        if (s.state != 3) {
            LOGW("foreign %s target=0x%lx (refuse to overwrite)", s.name,
                 (unsigned long)s.target);
            s.state = 3;
        }
    }
    pthread_mutex_unlock(&g_lock);
    return healthy;
}
