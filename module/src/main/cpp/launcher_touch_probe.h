#ifndef HYPERHAND_LAUNCHER_TOUCH_PROBE_H
#define HYPERHAND_LAUNCHER_TOUCH_PROBE_H

#include <stdint.h>

// libapp_launcher.so（Rust + Flutter embedder）触摸分发只读探针。
// 只在入口指令指纹匹配当前桌面版本时安装；不匹配直接拒绝（fail-closed）。
// 当前阶段只记录事件（action / 坐标 / 时间），不改事件、不拦截。
void launcher_touch_probe_install(uintptr_t base);

// Dart 侧 Workspace._showShortcutMenu hook 命中时调用，用于标注「菜单弹出」时刻。
extern "C" void hh_menu_on_show(void);

// Dart 侧 ShortcutMenuHelper.hideOverlay hook 命中时调用，标注「菜单关闭」。
extern "C" void hh_menu_on_hide(void);

// 菜单几何共享状态（同一 launcher 进程内：Dart geom shim 写入，触摸探针读取）。
// 逻辑像素；全部三样（宽/高/左上角）写齐后返回 1。
extern "C" void hh_geom_state_reset(void);
extern "C" int hh_geom_state_get(double *w, double *h, double *x, double *y);
extern "C" int hh_geom_state_get2(double *w, double *h, double *x, double *y,
                                  int *top_n, int *rows, int *row_h);

#endif
