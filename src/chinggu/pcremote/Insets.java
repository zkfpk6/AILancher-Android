package chinggu.pcremote;

import android.app.Activity;
import android.graphics.Color;
import android.os.Build;
import android.provider.Settings;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowInsets;
import android.widget.ScrollView;

/**
 * 边到边与系统栏安全区。
 *
 * <p>页面不再自己猜状态栏/导航栏高度，也不再用一条黑带把内容顶开。统一流程：
 * Activity 在 onCreate 里 {@link #enable(Activity)}，页面 shell 建好后
 * {@link #applyPage(Activity, View, View, View, View)}。顶部栏吃 top inset，底部导航吃
 * bottom inset；没有底部导航的页面由滚动内容吃 bottom inset。</p>
 */
final class Insets {
    private Insets() {}

    private static final class Pad {
        int l, t, r, b;
        static Pad of(View v) {
            Pad p = new Pad();
            if (v != null) {
                p.l = v.getPaddingLeft();
                p.t = v.getPaddingTop();
                p.r = v.getPaddingRight();
                p.b = v.getPaddingBottom();
            }
            return p;
        }
    }

    private static final class Base {
        Pad top, bottom, content;
    }

    /** 在 super.onCreate 之后调用：让内容画到系统栏下面。 */
    @SuppressWarnings("deprecation")
    static void enable(Activity a) {
        if (a == null) return;
        Window w = a.getWindow();
        if (Build.VERSION.SDK_INT >= 30) {
            w.setDecorFitsSystemWindows(false);
        } else {
            int flags = View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                    | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION;
            w.getDecorView().setSystemUiVisibility(w.getDecorView().getSystemUiVisibility() | flags);
        }
        w.setStatusBarColor(Color.TRANSPARENT);
        w.setNavigationBarColor(Color.TRANSPARENT);
        if (Build.VERSION.SDK_INT >= 29) w.setNavigationBarContrastEnforced(false);
        if (Build.VERSION.SDK_INT >= 28) {
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode =
                    android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
    }

    /**
     * 给一个页面 shell 挂安全区。
     *
     * @param root     页面根容器（通常是 LinearLayout；FrameLayout 也可）
     * @param topBar   顶部栏；null 表示没有顶部栏，top inset 加到 content
     * @param bottomBar 底部导航外层；null 表示没有底部导航，bottom inset 加到 content
     * @param content  滚动内容容器；可为 null
     */
    static void applyPage(Activity a, final View root, final View topBar,
                          final View bottomBar, final View content) {
        if (a == null || root == null) return;
        if (root.getTag() instanceof Base) return;
        final Base base = new Base();
        base.top = Pad.of(topBar);
        base.bottom = Pad.of(bottomBar);
        base.content = Pad.of(content);
        root.setTag(base);
        // 调试钩子：模拟器/全面屏机型没有导航栏 inset 时，用
        // `adb shell settings put global debug.ailancher.nav_inset 48` 验证底部安全区。
        final int debugPx = (int) (Settings.Global.getInt(a.getContentResolver(),
                "debug.ailancher.nav_inset", 0) * a.getResources().getDisplayMetrics().density);
        root.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int top = topInset(in);
                int bottom = Math.max(bottomInset(in), debugPx);
                int left = leftInset(in);
                int right = rightInset(in);
                int extraTop = topBar == null ? top : 0;
                if (topBar != null) {
                    topBar.setPadding(base.top.l, base.top.t + top, base.top.r, base.top.b);
                }
                if (bottomBar != null) {
                    bottomBar.setPadding(base.bottom.l, base.bottom.t,
                            base.bottom.r, base.bottom.b + bottom);
                    if (content != null) {
                        content.setPadding(base.content.l + left, base.content.t + extraTop,
                                base.content.r + right, base.content.b);
                        setBottomSpacer(content, 0);
                    }
                } else if (content != null) {
                    // 没有 tabbar 的页面（详情/设置/日志等）不封死：内容背景继续画到系统栏下面，
                    // 用真实高度的底部占位把最后一项抬到系统栏上方（ScrollView padding 在
                    // clipToPadding=false 时不限制滚动范围，只有真实子视图高度才有效）。
                    ScrollView sc = findScroll(content);
                    if (sc != null) sc.setClipToPadding(false);
                    content.setPadding(base.content.l + left, base.content.t + extraTop,
                            base.content.r + right, base.content.b);
                    setBottomSpacer(content, bottom);
                }
                return in;
            }
        });
        root.requestApplyInsets();
    }

    /** 底栏是覆盖式浮层（tab 页）时，把内容末尾占位设成整条底栏高度。 */
    static void setContentBottomSpacer(View content, int height) {
        if (content != null) setBottomSpacer(content, height);
    }

    /** 设置滚动内容末尾的安全区占位高度；没有占位（非 Ui.scroll 页面）时退回内容 padding。 */
    private static void setBottomSpacer(View content, int bottom) {
        View parent = content.getParent() instanceof View ? (View) content.getParent() : null;
        if (parent instanceof ViewGroup) {
            View spacer = parent.findViewWithTag(Ui.BOTTOM_SPACER_TAG);
            if (spacer != null) {
                ViewGroup.LayoutParams lp = spacer.getLayoutParams();
                if (lp != null && lp.height != bottom) {
                    lp.height = bottom;
                    spacer.setLayoutParams(lp);
                }
                return;
            }
        }
        int padBottom = content.getPaddingBottom();
        if (padBottom < bottom) {
            content.setPadding(content.getPaddingLeft(), content.getPaddingTop(),
                    content.getPaddingRight(), bottom);
        }
    }

    /** 找到内容所在的滚动容器（content 本身或最近一层 ScrollView 祖先）。 */
    private static ScrollView findScroll(View content) {
        View v = content;
        for (int i = 0; i < 4 && v != null; i++) {
            if (v instanceof ScrollView) return (ScrollView) v;
            if (!(v.getParent() instanceof View)) break;
            v = (View) v.getParent();
        }
        return null;
    }

    private static int topInset(WindowInsets in) {
        int v = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.statusBars()
                    | WindowInsets.Type.displayCutout());
            v = Math.max(i.top, 0);
        } else {
            v = Math.max(in.getSystemWindowInsetTop(), 0);
            if (Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) {
                v = Math.max(v, in.getDisplayCutout().getSafeInsetTop());
            }
        }
        return v;
    }

    private static int bottomInset(WindowInsets in) {
        int v = 0;
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.navigationBars()
                    | WindowInsets.Type.displayCutout());
            v = Math.max(i.bottom, 0);
        } else {
            v = Math.max(in.getSystemWindowInsetBottom(), 0);
            if (Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) {
                v = Math.max(v, in.getDisplayCutout().getSafeInsetBottom());
            }
        }
        return v;
    }

    private static int leftInset(WindowInsets in) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            return Math.max(i.left, 0);
        }
        int v = Math.max(in.getSystemWindowInsetLeft(), 0);
        if (Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) {
            v = Math.max(v, in.getDisplayCutout().getSafeInsetLeft());
        }
        return v;
    }

    private static int rightInset(WindowInsets in) {
        if (Build.VERSION.SDK_INT >= 30) {
            android.graphics.Insets i = in.getInsets(WindowInsets.Type.systemBars()
                    | WindowInsets.Type.displayCutout());
            return Math.max(i.right, 0);
        }
        int v = Math.max(in.getSystemWindowInsetRight(), 0);
        if (Build.VERSION.SDK_INT >= 28 && in.getDisplayCutout() != null) {
            v = Math.max(v, in.getDisplayCutout().getSafeInsetRight());
        }
        return v;
    }
}
