#include "safe_mem.h"

#include <pthread.h>
#include <setjmp.h>
#include <signal.h>
#include <stdio.h>
#include <string.h>
#include <unistd.h>

namespace {

// 线程局部的探测边界：只有正在执行 hh_safe_read 的线程、且故障地址落在
// 本次尝试读取的区间内，才会被 siglongjmp 接住；其余 SIGSEGV/SIGBUS 原样放行。
thread_local sigjmp_buf *t_target = nullptr;
thread_local const char *t_low = nullptr;
thread_local const char *t_high = nullptr;

struct sigaction g_prev_segv {};
struct sigaction g_prev_bus {};
bool g_had_segv = false;
bool g_had_bus = false;
pthread_once_t g_install_once = PTHREAD_ONCE_INIT;

void fault_handler(int sig, siginfo_t *info, void *uctx) {
    sigjmp_buf *const target = t_target;
    const char *const addr = info ? static_cast<const char *>(info->si_addr) : nullptr;
    if (target != nullptr && addr != nullptr && addr >= t_low && addr < t_high) {
        t_target = nullptr;
        t_low = nullptr;
        t_high = nullptr;
        siglongjmp(*target, sig);
    }
    // 不是我们探测范围内的故障：交还给原 handler（保留 si_addr / ucontext），
    // 否则 Dart/Flutter 自身的信号处理器会丢失真实故障地址。
    const struct sigaction *prev = sig == SIGBUS ? &g_prev_bus : &g_prev_segv;
    const bool had = sig == SIGBUS ? g_had_bus : g_had_segv;
    if (had && (prev->sa_flags & SA_SIGINFO) && prev->sa_sigaction) {
        prev->sa_sigaction(sig, info, uctx);
        return;
    }
    if (had && !(prev->sa_flags & SA_SIGINFO) && prev->sa_handler != SIG_DFL &&
        prev->sa_handler != SIG_IGN && prev->sa_handler) {
        prev->sa_handler(sig);
        return;
    }
    sigaction(sig, nullptr, nullptr);
    signal(sig, SIG_DFL);
    raise(sig);
}

void install_handlers() {
    struct sigaction action {};
    action.sa_sigaction = fault_handler;
    action.sa_flags = SA_SIGINFO | SA_RESTART;
    sigemptyset(&action.sa_mask);
    g_had_segv = sigaction(SIGSEGV, &action, &g_prev_segv) == 0;
    g_had_bus = sigaction(SIGBUS, &action, &g_prev_bus) == 0;
}

// maps 标记可读并不保证页一定可缺页调入：文件被截断 / MADV_DONTNEED 之后读会触发
// SIGBUS，检查与读取之间也存在窗口。用异常边界兜底，失败返回 false 而不是带走进程。
bool guarded_read(uintptr_t addr, void *out, size_t len) {
    pthread_once(&g_install_once, install_handlers);
    sigjmp_buf env;
    t_low = reinterpret_cast<const char *>(addr);
    t_high = t_low + len;
    if (sigsetjmp(env, 1) != 0) {
        t_target = nullptr;
        t_low = nullptr;
        t_high = nullptr;
        return false;
    }
    t_target = &env;
    memcpy(out, reinterpret_cast<const void *>(addr), len);
    t_target = nullptr;
    t_low = nullptr;
    t_high = nullptr;
    return true;
}

} // namespace

extern "C" bool hh_is_readable(uintptr_t addr, size_t len) {
    if (addr == 0 || len == 0) return false;
    uintptr_t end = addr + len;
    if (end < addr) return false; // 溢出 / 回绕

    FILE *f = fopen("/proc/self/maps", "r");
    if (!f) return false;

    char line[1024];
    bool ok = false;
    while (fgets(line, sizeof(line), f)) {
        unsigned long s = 0, e = 0;
        char perms[8] = {0};
        if (sscanf(line, "%lx-%lx %7s", &s, &e, perms) < 2) continue;
        if (perms[0] != 'r') continue;
        if (addr >= (uintptr_t)s && end <= (uintptr_t)e) {
            ok = true;
            break;
        }
    }
    fclose(f);
    return ok;
}

extern "C" bool hh_safe_read(uintptr_t addr, void *out, size_t len) {
    if (!out || len == 0) return false;
    if (!hh_is_readable(addr, len)) return false;
    return guarded_read(addr, out, len);
}
