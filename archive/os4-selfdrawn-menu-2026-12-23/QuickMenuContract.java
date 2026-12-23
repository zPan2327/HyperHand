package io.github.zpan2327.hyperhand;

/** OS4 自绘 Glass 快捷菜单：SystemUI ↔ QuickMenuActivity 的协议常量。 */
public final class QuickMenuContract {
    private QuickMenuContract() {}

    public static final String PKG_SELF = "io.github.zpan2327.hyperhand";
    public static final String PKG_SYSTEMUI = "com.android.systemui";
    public static final String CLS_QUICK_MENU = "io.github.zpan2327.hyperhand.QuickMenuActivity";

    /** SystemUI → Activity：原生长按期间手指的实时事件（Activity 尚未拿到自己的触摸流时使用）。 */
    public static final String ACTION_TOUCH = "io.github.zpan2327.hyperhand.action.QUICK_TOUCH";
    /** Activity → SystemUI：菜单结果（ready/keep/dismiss/shortcut/action）。 */
    public static final String ACTION_CONTROL = "io.github.zpan2327.hyperhand.action.QUICK_CONTROL";
    /** SystemUI → Activity：原始长按手势已结束、原生菜单已关，可切到正常交互态。 */
    public static final String ACTION_INTERACTIVE = "io.github.zpan2327.hyperhand.action.QUICK_INTERACTIVE";

    public static final String EXTRA_TOKEN = "token";
    public static final String EXTRA_PKG = "pkg";
    public static final String EXTRA_X = "x";
    public static final String EXTRA_Y = "y";
    /** 顶部图标操作行：KIND_APP_INFO / KIND_UNINSTALL。 */
    public static final String EXTRA_ACTIONS = "actions";
    /** 快捷方式列表：标签 / id / 图标（Bitmap ArrayList），三者等长。 */
    public static final String EXTRA_LABELS = "labels";
    public static final String EXTRA_SHORTCUT_IDS = "shortcut_ids";
    public static final String EXTRA_ICONS = "icons";

    /** 触摸广播。 */
    public static final String EXTRA_TOUCH_ACTION = "touch_action";
    public static final String EXTRA_OP = "op";
    public static final String EXTRA_KIND = "kind";
    public static final String EXTRA_SHORTCUT_ID = "shortcut_id";

    public static final String OP_READY = "ready";
    public static final String OP_KEEP = "keep";
    public static final String OP_DISMISS = "dismiss";
    public static final String OP_SHORTCUT = "shortcut";
    public static final String OP_ACTION = "action";

    public static final int KIND_APP_INFO = 1;
    public static final int KIND_UNINSTALL = 2;
}
