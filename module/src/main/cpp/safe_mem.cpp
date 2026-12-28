#include "safe_mem.h"

#include <stdio.h>
#include <string.h>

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
    memcpy(out, reinterpret_cast<const void *>(addr), len);
    return true;
}
