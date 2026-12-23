// 单点观测型 hook handler：只挂 Workspace._showShortcutMenu 一个冷函数。
//
// 触发时机：用户长按桌面应用图标、桌面准备弹出快捷菜单的入口（每次长按 1 次）。
// 这里**只打一行 MENU_REQ 日志**，不做任何内存解引用：
//   - 包名识别改由 SystemUI 从桌面自己的 Rust 日志
//     `ShortcutMenuModel query package_name: Some("...")` 获取（版本无关、更可靠）；
//   - 12-02 的教训：绝不再 hook Flutter 手势热路径，也不在 handler 里扫对象图。
//
// 安全性：全部寄存器由 trampoline 保存恢复，只读一行日志，原函数照常执行。
#include <android/log.h>
#include <stdint.h>
#include <string.h>

#include "launcher_touch_probe.h"

#define LOG_TAG "HyperHandHook"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)

// trampoline 调用：void handler(uint64_t* regs, void* user)
// user 是安装 hook 时传入的 tag：MENU = 菜单弹出，HIDE = 菜单关闭。
extern "C" void hook_handler(uint64_t *regs, void *user) {
    (void)regs;
    const char *tag = (const char *)user;
    if (tag && strcmp(tag, "HIDE") == 0) {
        hh_menu_on_hide();
        return;
    }
    LOGI("MENU_REQ");
    // 通知 Rust 输入探针：原生菜单即将弹出（用于后续「同触摸滑动接管」的 armed 窗口）。
    hh_menu_on_show();
}
