package chinggu.pcremote;

import android.content.Context;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.hardware.input.InputManager;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * 参考远程会话 会话浮层整体重写：
 *  - 40dp 悬浮球 → 工具条（竖屏底部一行 4 项 / 横屏右侧竖排 4 项，3 秒自动收起）；
 *  - 控制中心（操作模式、虚拟鼠标、显示鼠标按键、显示设置/安全设置/外设/更多/连接信息）；
 *  - 屏幕触控 + 虚拟鼠标（VirtualMousePanelController）与鼠标指针模式 + 指针按键面板（PointerMouseController）互斥；
 *  - 不再依赖 ScreenActivity 内部隐藏的旧 toolHost / sheetHost / keysHost。
 */
final class ScreenOverlay {
    private static final int PAGE_ROOT = 0;
    private static final int PAGE_DISPLAY = 1;
    private static final int PAGE_SAFETY = 2;
    private static final int PAGE_PERIPH = 3;
    private static final int PAGE_MORE = 4;
    private static final int PAGE_STATS = 5;

    private static final int[] FPS_VALUES = SessionStreamSettings.FPS_OPTIONS;
    private static final String[] PRESET_NAMES = {"自动", "省流", "高清", "超清", "原画"};
    private static final String[] PRESET_SUBS = {"——", "3M", "8M", "14M", "30M"};
    private static final int[] PRESET_KBPS = {0, 3000, 8000, 14000, 30000};
    private static final int[] PRESET_HEIGHT = {0, 540, 720, 1080, 1080};

    private final ScreenActivity act;
    private final FrameLayout root;
    private final Handler h = new Handler(Looper.getMainLooper());

    private FrameLayout railHost;
    private LinearLayout rail;
    private FloatingBallView ball;
    private FrameLayout controlHost;
    private LinearLayout sheet;
    private LinearLayout sheetBody;
    private TextView sheetTitle;
    private ImageView backBtn;
    private ScrollView sheetScroll;
    private ScreenSurfaceView remote;
    private VirtualMousePanelController mousePanel;
    private PointerMouseController pointerPanel;

    private boolean railShown;
    private boolean panelShown;
    private boolean keysShown;
    private boolean pipMode;
    private boolean mouseShown;
    private boolean pointerPanelShown;
    private boolean showPointerButtons = true;
    private boolean autoHideToolbar = true;
    private int page = PAGE_ROOT;

    private final TextView[] statValues = new TextView[7];
    private TextView trafficHint;
    private TextView bitrateValue;
    private SeekBar bitrateBar;

    private final Runnable hideRailTask = new Runnable() {
        @Override public void run() { if (railShown) hideRail(); }
    };

    private final Runnable statsTick = new Runnable() {
        @Override public void run() {
            if (panelShown && page == PAGE_STATS) refreshStats();
            h.postDelayed(this, 1000);
        }
    };

    private String t(String zh) { return I18n.t(act, zh); }

    private String tf(String zh, Object... args) {
        try { return String.format(t(zh), args); }
        catch (Exception e) { return t(zh); }
    }

    ScreenOverlay(ScreenActivity a, ScreenSurfaceView view) {
        act = a;
        remote = view;
        root = new FrameLayout(a);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setClipChildren(false);

        // 1) 虚拟鼠标（屏幕触控模式）
        mousePanel = new VirtualMousePanelController(a, remote);
        mousePanel.setVisibility(View.GONE);
        mousePanel.setOnDismiss(new VirtualMousePanelController.OnDismiss() {
            @Override public void onDismiss() {
                // 参考 关闭/鼠标图标只是收起为球；功能开关仍由控制中心控制。
                updateInputOverlays();
            }
        });
        root.addView(mousePanel, fill());

        // 2) 指针模式鼠标按键面板
        pointerPanel = new PointerMouseController(a, new PointerMouseController.Host() {
            @Override public void pointerButton(int button, boolean down) {
                act.sessButtonAtCursor(button, down);
            }
            @Override public void pointerWheel(int dy) {
                act.sessWheel(dy);
            }
            @Override public void pointerChanged() { }
            @Override public void pointerInvalidate() { remote.invalidate(); }
        });
        pointerPanel.setVisibility(View.GONE);
        root.addView(pointerPanel, fill());

        // 3) 工具条 railHost
        railHost = new FrameLayout(a);
        railHost.setVisibility(View.GONE);
        railHost.addView(railContainer(), fill());
        root.addView(railHost, fill());

        // 4) 悬浮球
        ball = new FloatingBallView(a);
        ball.setOnTap(new FloatingBallView.OnTap() {
            @Override public void onTap() {
                if (panelShown || keysShown || pipMode) return;
                if (railShown) hideRail(); else showRail();
            }
        });
        root.addView(ball, wrapGravity(Gravity.TOP | Gravity.START));

        // 5) 控制中心
        controlHost = new FrameLayout(a);
        controlHost.setVisibility(View.GONE);
        View scrim = new View(a);
        scrim.setBackgroundColor(RemoteTheme.参考_SCRIM);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closePanel(); }
        });
        controlHost.addView(scrim, fill());
        sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable sheetBg = new GradientDrawable();
        sheetBg.setColor(RemoteTheme.参考_PANEL);
        if (isLandscape()) {
            float r = Ui.dp(a, 12);
            sheetBg.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        } else {
            float r = Ui.dp(a, 16);
            sheetBg.setCornerRadii(new float[]{r, r, r, r, 0, 0, 0, 0});
        }
        sheet.setBackground(sheetBg);

        FrameLayout header = new FrameLayout(a);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 44)));
        backBtn = new ImageView(a);
        backBtn.setImageResource(R.drawable.rem_ic_back);
        backBtn.setColorFilter(RemoteTheme.参考_WHITE);
        backBtn.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (page != PAGE_ROOT) { page = PAGE_ROOT; renderPage(); }
                else closePanel();
            }
        });
        header.addView(backBtn, new FrameLayout.LayoutParams(
                Ui.dp(a, 44), Ui.dp(a, 44), Gravity.START | Gravity.CENTER_VERTICAL));
        sheetTitle = new TextView(a);
        sheetTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
        sheetTitle.setTextColor(RemoteTheme.参考_WHITE);
        sheetTitle.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        sheetTitle.setGravity(Gravity.CENTER);
        sheetTitle.setSingleLine(true);
        header.addView(sheetTitle, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        ImageView closeBtn = new ImageView(a);
        closeBtn.setImageResource(R.drawable.rem_ic_close);
        closeBtn.setColorFilter(RemoteTheme.参考_TEXT70);
        closeBtn.setPadding(Ui.dp(a, 13), Ui.dp(a, 13), Ui.dp(a, 13), Ui.dp(a, 13));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closePanel(); }
        });
        header.addView(closeBtn, new FrameLayout.LayoutParams(
                Ui.dp(a, 44), Ui.dp(a, 44), Gravity.END | Gravity.CENTER_VERTICAL));
        sheet.addView(header);

        sheetScroll = new ScrollView(a);
        sheetScroll.setVerticalScrollBarEnabled(false);
        sheetScroll.setClipToPadding(false);
        sheetBody = new LinearLayout(a);
        sheetBody.setOrientation(LinearLayout.VERTICAL);
        sheetBody.setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), Ui.dp(a, 32));
        sheetScroll.addView(sheetBody, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheet.addView(sheetScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        controlHost.addView(sheet, sheetParams());
        root.addView(controlHost, fill());

        ball.post(new Runnable() {
            @Override public void run() { ball.placeInitial(); }
        });
        h.postDelayed(statsTick, 1000);
        updateInputOverlays();
    }

    View root() { return root; }

    private boolean isLandscape() {
        return act.getResources().getConfiguration().orientation == Configuration.ORIENTATION_LANDSCAPE;
    }

    private FrameLayout.LayoutParams fill() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    private FrameLayout.LayoutParams wrapGravity(int gravity) {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, gravity);
    }

    /* ------------------------------------------------------------ 工具条 */

    private LinearLayout railContainer() {
        if (rail != null) return rail;
        rail = new LinearLayout(act);
        buildRail();
        return rail;
    }

    private void buildRail() {
        if (rail == null) return;
        rail.removeAllViews();
        rail.setOrientation(isLandscape() ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        rail.setBackgroundColor(RemoteTheme.参考_TOOLBAR_BG);
        rail.setGravity(Gravity.CENTER);
        rail.addView(railItem("操作", R.drawable.rem_ic_operation, new Runnable() {
            @Override public void run() { hideRail(); openPanel(PAGE_ROOT); }
        }));
        rail.addView(railItem("键盘", R.drawable.rem_ic_keyboard, new Runnable() {
            @Override public void run() { hideRail(); act.sessToggleKeys(); }
        }));
        rail.addView(railItem("显示桌面", R.drawable.rem_ic_desktop, new Runnable() {
            @Override public void run() { hideRail(); act.sessShowDesktop(); }
        }));
        rail.addView(railItem("展示所有窗口", R.drawable.rem_ic_windows, new Runnable() {
            @Override public void run() { hideRail(); act.sessSwitchWindows(); }
        }));
    }

    private View railItem(String label, int icon, final Runnable action) {
        LinearLayout item = new LinearLayout(act);
        item.setOrientation(isLandscape() ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        if (!isLandscape()) {
            item.setOrientation(LinearLayout.VERTICAL);
        }
        item.setGravity(Gravity.CENTER);
        if (isLandscape()) {
            item.setPadding(Ui.dp(act, 2), Ui.dp(act, 10), Ui.dp(act, 2), Ui.dp(act, 10));
        } else {
            item.setPadding(Ui.dp(act, 4), Ui.dp(act, 8), Ui.dp(act, 4), Ui.dp(act, 6));
        }
        ImageView iv = new ImageView(act);
        iv.setImageResource(icon);
        iv.setColorFilter(RemoteTheme.参考_WHITE);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        item.addView(iv, new LinearLayout.LayoutParams(Ui.dp(act, 24), Ui.dp(act, 24)));
        TextView tv = new TextView(act);
        tv.setText(t(label));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, isLandscape() ? 9f : 10f);
        tv.setTextColor(RemoteTheme.参考_WHITE);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(!isLandscape());
        tv.setMaxLines(2);
        tv.setIncludeFontPadding(false);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = isLandscape() ? Ui.dp(act, 5) : Ui.dp(act, 4);
        item.addView(tv, tlp);
        Ui.press(item, Ui.round(act, Color.TRANSPARENT, 4, 0, 0));
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                h.removeCallbacks(hideRailTask);
                action.run();
            }
        });
        if (isLandscape()) {
            item.setLayoutParams(new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 76)));
        } else {
            item.setLayoutParams(new LinearLayout.LayoutParams(0, Ui.dp(act, 68), 1f));
        }
        return item;
    }

    private FrameLayout.LayoutParams railParams() {
        if (isLandscape()) {
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    Ui.dp(act, 72), ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.END | Gravity.BOTTOM);
            flp.bottomMargin = Ui.dp(act, 24);
            flp.rightMargin = Ui.dp(act, 6);
            return flp;
        }
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 68), Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        flp.bottomMargin = Ui.dp(act, 12);
        flp.leftMargin = Ui.dp(act, 12);
        flp.rightMargin = Ui.dp(act, 12);
        return flp;
    }

    private FrameLayout.LayoutParams sheetParams() {
        int margin = Ui.dp(act, 6);
        if (isLandscape()) {
            int w = Math.min(Ui.dp(act, 420),
                    (int) (act.getResources().getDisplayMetrics().widthPixels * 0.48f));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    w, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END);
            lp.rightMargin = margin; lp.topMargin = margin; lp.bottomMargin = margin;
            return lp;
        }
        int hgt = (int) (act.getResources().getDisplayMetrics().heightPixels * 0.76f);
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, hgt, Gravity.BOTTOM);
    }

    private void showRail() {
        if (railShown || panelShown || keysShown || pipMode) return;
        if (rail.getParent() instanceof ViewGroup) {
            ((ViewGroup) rail.getParent()).removeView(rail);
        }
        buildRail();
        rail.setLayoutParams(railParams());
        railHost.addView(rail);
        railHost.setVisibility(View.VISIBLE);
        ball.setVisibility(View.GONE);
        rail.animate().cancel();
        rail.setTranslationX(0f);
        rail.setTranslationY(0f);
        rail.setAlpha(0f);
        if (isLandscape()) {
            rail.setTranslationX(Ui.dp(act, 72));
            rail.animate().translationX(0f).alpha(1f).setDuration(160).start();
        } else {
            rail.setTranslationY(Ui.dp(act, 68));
            rail.animate().translationY(0f).alpha(1f).setDuration(160).start();
        }
        railShown = true;
        h.removeCallbacks(hideRailTask);
        if (autoHideToolbar) h.postDelayed(hideRailTask, 3000);
    }

    private void hideRail() {
        if (!railShown) return;
        railShown = false;
        h.removeCallbacks(hideRailTask);
        if (isLandscape()) {
            rail.animate().translationX(Ui.dp(act, 72)).alpha(0f).setDuration(140)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            if (!railShown) railHost.setVisibility(View.GONE);
                            if (!railShown && !panelShown && !keysShown && !pipMode) {
                                ball.setVisibility(View.VISIBLE);
                            }
                        }
                    }).start();
        } else {
            rail.animate().translationY(Ui.dp(act, 68)).alpha(0f).setDuration(140)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            if (!railShown) railHost.setVisibility(View.GONE);
                            if (!railShown && !panelShown && !keysShown && !pipMode) {
                                ball.setVisibility(View.VISIBLE);
                            }
                        }
                    }).start();
        }
    }

    void onVideoTouched() {
        if (railShown) hideRail();
    }

    /* ------------------------------------------------------------ 控制中心 */

    void openPanel(int target) {
        if (keysShown) act.sessHideKeysNow();
        hideRail();
        panelShown = true;
        page = target;
        ball.setVisibility(View.GONE);
        updateInputOverlays();
        controlHost.setVisibility(View.VISIBLE);
        renderPage();
        if (isLandscape()) {
            sheet.setTranslationX(Ui.dp(act, 60));
            sheet.setAlpha(0f);
            sheet.animate().translationX(0).alpha(1f).setDuration(180).start();
        } else {
            sheet.setTranslationY(Ui.dp(act, 90));
            sheet.setAlpha(0f);
            sheet.animate().translationY(0).alpha(1f).setDuration(180).start();
        }
    }

    private void closePanel() {
        if (!panelShown) return;
        panelShown = false;
        controlHost.setVisibility(View.GONE);
        if (!keysShown && !pipMode) ball.setVisibility(View.VISIBLE);
        updateInputOverlays();
    }

    boolean handleBack() {
        if (railShown) { hideRail(); return true; }
        if (!panelShown) return false;
        if (page != PAGE_ROOT) { page = PAGE_ROOT; renderPage(); }
        else closePanel();
        return true;
    }

    void syncKeys(boolean shown) {
        keysShown = shown;
        if (shown) {
            hideRail();
            if (panelShown) {
                panelShown = false;
                controlHost.setVisibility(View.GONE);
            }
            ball.setVisibility(View.GONE);
        } else if (!pipMode) {
            if (!panelShown) ball.setVisibility(View.VISIBLE);
        }
        updateInputOverlays();
    }

    void onOrientationChanged() {
        h.removeCallbacks(hideRailTask);
        rail.animate().cancel();
        if (railShown) {
            railShown = false;
            railHost.setVisibility(View.GONE);
        }
        rail.setTranslationX(0f);
        rail.setTranslationY(0f);
        rail.setAlpha(1f);
        buildRail();
        rail.setLayoutParams(railParams());
        railHost.setVisibility(railShown ? View.VISIBLE : View.GONE);
        sheet.setLayoutParams(sheetParams());
        if (panelShown) renderPage();
        mousePanel.resetPosition();
        if (!keysShown && !panelShown && !pipMode) ball.setVisibility(View.VISIBLE);
        ball.post(new Runnable() {
            @Override public void run() { ball.placeInitial(); }
        });
        updateInputOverlays();
    }

    void setPipMode(boolean inPip) {
        pipMode = inPip;
        if (inPip) {
            hideRail();
            if (panelShown) closePanel();
            ball.setVisibility(View.GONE);
        } else if (!keysShown) {
            ball.setVisibility(View.VISIBLE);
        }
        updateInputOverlays();
    }

    void onDestroy() {
        h.removeCallbacksAndMessages(null);
    }

    /** 控制中心里切换模式或开关后由 Activity 回调，立即同步两个输入浮层互斥显示。 */
    void onModeChanged() {
        updateInputOverlays();
    }

    boolean showPointerButtons() { return showPointerButtons; }

    /* ------------------------------------------------------------ 输入浮层显隐 */

    private void updateInputOverlays() {
        boolean base = !keysShown && !panelShown && !pipMode;
        boolean wantMouse = base && act.sessVirtualMouse() && !act.sessPointerMode();
        boolean wantPointerPanel = base && act.sessPointerMode() && showPointerButtons;
        if (wantMouse) {
            if (!mouseShown) {
                mousePanel.resetPosition();
            }
            mousePanel.setVisibility(View.VISIBLE);
            mouseShown = true;
        } else {
            if (mouseShown) mousePanel.setVisibility(View.GONE);
            mouseShown = false;
        }
        if (wantPointerPanel) {
            pointerPanel.setVisibility(View.VISIBLE);
            pointerPanelShown = true;
        } else {
            if (pointerPanelShown) pointerPanel.setVisibility(View.GONE);
            pointerPanelShown = false;
        }
        remote.setVirtualMouseActive(act.sessVirtualMouse() && !act.sessPointerMode());
    }

    /* ------------------------------------------------------------ 页面渲染 */

    private void renderPage() {
        if (sheetBody == null) return;
        for (int i = 0; i < statValues.length; i++) statValues[i] = null;
        trafficHint = null;
        bitrateValue = null;
        bitrateBar = null;
        sheetBody.removeAllViews();
        sheetScroll.scrollTo(0, 0);
        if (backBtn != null) backBtn.setVisibility(page == PAGE_ROOT ? View.INVISIBLE : View.VISIBLE);
        switch (page) {
            case PAGE_DISPLAY: buildDisplay(); break;
            case PAGE_SAFETY: buildSafety(); break;
            case PAGE_PERIPH: buildPeriph(); break;
            case PAGE_MORE: buildMore(); break;
            case PAGE_STATS: buildStats(); break;
            default: buildRoot(); break;
        }
    }

    private TextView tx(String zh, float sp, int color, boolean bold) {
        return Ui.text(act, t(zh), sp, color, bold);
    }

    private ImageView img(int res, int sizeDp, int tint) {
        ImageView iv = new ImageView(act);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setColorFilter(tint);
        iv.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, sizeDp), Ui.dp(act, sizeDp)));
        return iv;
    }

    private View vgap(int dp) {
        View v = new View(act);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, Ui.dp(act, dp)));
        return v;
    }

    private View hline() {
        View v = new View(act);
        v.setBackgroundColor(RemoteTheme.参考_DIVIDER);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Math.max(1, Ui.dp(act, 0.5f)));
        lp.leftMargin = Ui.dp(act, 12);
        lp.rightMargin = Ui.dp(act, 12);
        v.setLayoutParams(lp);
        return v;
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(act, RemoteTheme.参考_CARD, 8, 0, 0));
        return c;
    }

    private TextView sectionLabel(String zh) {
        TextView tv = tx(zh, 12f, RemoteTheme.参考_TEXT50, false);
        tv.setPadding(Ui.dp(act, 2), Ui.dp(act, 14), 0, Ui.dp(act, 8));
        return tv;
    }

    private View quickItem(String label, int icon, final Runnable action) {
        LinearLayout item = new LinearLayout(act);
        item.setOrientation(LinearLayout.VERTICAL);
        item.setGravity(Gravity.CENTER);
        item.setPadding(Ui.dp(act, 4), Ui.dp(act, 8), Ui.dp(act, 4), Ui.dp(act, 8));
        item.addView(img(icon, 24, RemoteTheme.参考_WHITE));
        TextView tv = tx(label, 9f, RemoteTheme.参考_WHITE, false);
        tv.setGravity(Gravity.CENTER);
        tv.setSingleLine(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(act, 6);
        item.addView(tv, tlp);
        Ui.press(item, Ui.round(act, Color.TRANSPARENT, 8, 0, 0));
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { action.run(); }
        });
        item.setLayoutParams(new LinearLayout.LayoutParams(
                Ui.dp(act, 68), ViewGroup.LayoutParams.WRAP_CONTENT));
        return item;
    }

    private View navRow(String title, String desc, int icon, final int target) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(act, 56));
        row.setPadding(Ui.dp(act, 13), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(act, 18), Ui.dp(act, 18));
        ilp.rightMargin = Ui.dp(act, 11);
        row.addView(img(icon, 18, RemoteTheme.参考_WHITE), ilp);
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tx(title, 13f, RemoteTheme.参考_WHITE, false));
        TextView d = tx(desc, 12f, RemoteTheme.参考_TEXT70, false);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        dlp.topMargin = Ui.dp(act, 1);
        col.addView(d, dlp);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(act, 12), Ui.dp(act, 12));
        clp.leftMargin = Ui.dp(act, 8);
        row.addView(img(R.drawable.rem_ic_chevron, 12, RemoteTheme.参考_TEXT50), clp);
        Ui.press(row, Ui.round(act, Color.TRANSPARENT, 0, 0, 0));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                page = target;
                renderPage();
            }
        });
        return row;
    }

    private View switchRow(String title, String desc, boolean checked, final ToggleSwitchView.OnChange cb) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(act, 52));
        row.setPadding(Ui.dp(act, 13), Ui.dp(act, 10), Ui.dp(act, 13), Ui.dp(act, 10));
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tx(title, 13f, RemoteTheme.参考_WHITE, false));
        if (desc != null && !desc.isEmpty()) {
            TextView d = tx(desc, 11f, RemoteTheme.参考_TEXT50, false);
            d.setLineSpacing(Ui.dp(act, 2), 1f);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dlp.topMargin = Ui.dp(act, 3);
            col.addView(d, dlp);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = Ui.dp(act, 12);
        row.addView(col, clp);
        final ToggleSwitchView sw = new ToggleSwitchView(act);
        sw.setCheckedSilent(checked);
        sw.setOnChange(cb);
        row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(act, 32), Ui.dp(act, 20)));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { sw.performClick(); }
        });
        return row;
    }

    private View infoRow(String key, String value) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(act, 46));
        row.setPadding(Ui.dp(act, 13), Ui.dp(act, 8), Ui.dp(act, 13), Ui.dp(act, 8));
        row.addView(tx(key, 13f, RemoteTheme.参考_WHITE, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.42f));
        TextView val = Ui.text(act, value, 12f, RemoteTheme.参考_TEXT70, false);
        val.setGravity(Gravity.END);
        row.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.58f));
        return row;
    }

    /* ------------------------------------------------------------ 根页 */

    private void buildRoot() {
        sheetTitle.setText(t("控制中心"));

        // 快捷操作横条
        LinearLayout stripCard = card();
        stripCard.setPadding(Ui.dp(act, 2), Ui.dp(act, 2), Ui.dp(act, 2), Ui.dp(act, 2));
        HorizontalScrollView hsv = new HorizontalScrollView(act);
        hsv.setHorizontalScrollBarEnabled(false);
        LinearLayout strip = new LinearLayout(act);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.addView(quickItem("退出远控", R.drawable.ic_close, new Runnable() {
            @Override public void run() { closePanel(); act.sessExit(); }
        }));
        strip.addView(quickItem("旋转屏幕", R.drawable.ic_refresh, new Runnable() {
            @Override public void run() { closePanel(); act.sessRotate(); }
        }));
        strip.addView(quickItem("声音", R.drawable.ic_volume, new Runnable() {
            @Override public void run() { act.sessToggleHostMute(); }
        }));
        strip.addView(quickItem("小窗模式", R.drawable.ic_window, new Runnable() {
            @Override public void run() { closePanel(); act.sessEnterPip(); }
        }));
        hsv.addView(strip, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        stripCard.addView(hsv, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sheetBody.addView(stripCard);

        // 操作区
        sheetBody.addView(sectionLabel("操作"));
        SegmentTabView modes = new SegmentTabView(act, RemoteTheme.参考_SUB, 8);
        modes.setTabs(new String[]{t("屏幕触控"), t("鼠标指针")}, null,
                act.sessPointerMode() ? 1 : 0, new SegmentTabView.OnPick() {
                    @Override public void onPick(int index) {
                        boolean on = index == 1;
                        if (on) {
                            act.sessApplyVirtualMouse(false);
                        }
                        act.sessSetPointerMode(on);
                        updateInputOverlays();
                        if (on && showPointerButtons) closePanel();
                        else renderPage();
                    }
                });
        sheetBody.addView(modes, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 48)));

        LinearLayout ops = card();
        ops.addView(switchRow("平板触控模式", "支持多点触控，建议玩原神、杀戮尖塔等游戏触屏版时开启。",
                act.sessFlatTouch(), new ToggleSwitchView.OnChange() {
                    @Override public void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser) {
                        act.sessSetFlatTouch(checked);
                    }
                }));
        ops.addView(hline());
        ops.addView(switchRow("虚拟鼠标", "在选中的屏幕触控模式下显示可拖动的鼠标按键球，点击展开面板。",
                act.sessVirtualMouse(), new ToggleSwitchView.OnChange() {
                    @Override public void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser) {
                        if (checked && act.sessPointerMode()) {
                            act.sessSetPointerMode(false);
                        }
                        act.sessApplyVirtualMouse(checked);
                        updateInputOverlays();
                        if (checked) closePanel();
                        else renderPage();
                    }
                }));
        ops.addView(hline());
        ops.addView(switchRow("显示鼠标按键", "鼠标指针模式下显示左/右/中键与滚轮条。",
                showPointerButtons, new ToggleSwitchView.OnChange() {
                    @Override public void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser) {
                        showPointerButtons = checked;
                        updateInputOverlays();
                        if (checked && act.sessPointerMode()) closePanel();
                        else renderPage();
                    }
                }));
        LinearLayout.LayoutParams opslp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        opslp.topMargin = Ui.dp(act, 10);
        sheetBody.addView(ops, opslp);

        // 入口卡片（参考 控制中心横向菜单列表：显示设置 / 安全设置 / 外设 / 更多）
        LinearLayout menu = card();
        menu.addView(navRow("显示设置", displaySummary(), R.drawable.rem_ic_display, PAGE_DISPLAY));
        menu.addView(hline());
        menu.addView(navRow("安全设置", safetySummary(), R.drawable.rem_ic_safety, PAGE_SAFETY));
        menu.addView(hline());
        menu.addView(navRow("外设", periphSummary(), R.drawable.rem_ic_periph, PAGE_PERIPH));
        menu.addView(hline());
        menu.addView(navRow("更多", t("连接信息") + " · " + t("自动隐藏工具栏"), R.drawable.rem_ic_more, PAGE_MORE));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(act, 14);
        sheetBody.addView(menu, mlp);
    }

    private String displaySummary() {
        SessionStreamSettings s = act.sessStream();
        String q;
        if (s.adaptive) q = t("自动");
        else if (s.kbps == 30000) q = t("原画") + " 30M";
        else if (s.kbps == 14000) q = t("超清") + " 14M";
        else if (s.kbps == 8000) q = t("高清") + " 8M";
        else if (s.kbps == 3000) q = t("省流") + " 3M";
        else q = Math.round(s.kbps / 1000f) + "M";
        return s.fps + t("帧") + " · " + q;
    }

    private String safetySummary() {
        return act.sessLockOnEnd() ? t("结束后锁屏已开启") : t("已关闭退出锁屏");
    }

    private String periphSummary() {
        int[] c = periphCounts();
        return t("键盘") + " " + (c[0] > 0 ? t("已连接") : t("未连接"))
                + " · " + t("鼠标") + " " + (c[1] > 0 ? t("已连接") : t("未连接"));
    }

    /* ------------------------------------------------------------ 显示页 */

    private void buildDisplay() {
        sheetTitle.setText(t("显示设置"));
        SessionStreamSettings s = act.sessStream();

        sheetBody.addView(sectionLabel("帧率与画面"));
        String[] fpsTitles = new String[FPS_VALUES.length];
        String[] fpsDescs = new String[FPS_VALUES.length];
        int fpsSel = 0;
        for (int i = 0; i < FPS_VALUES.length; i++) {
            fpsTitles[i] = String.valueOf(FPS_VALUES[i]);
            fpsDescs[i] = t("帧");
            if (FPS_VALUES[i] == s.fps) fpsSel = i;
        }
        SegmentTabView fps = new SegmentTabView(act, RemoteTheme.参考_SUB, 8);
        fps.setTabs(fpsTitles, fpsDescs, fpsSel, new SegmentTabView.OnPick() {
            @Override public void onPick(int index) {
                SessionStreamSettings st = act.sessStream();
                st.fps = FPS_VALUES[index];
                act.sessSaveAndPush();
                renderPage();
                act.sessToast(tf("帧率：%d fps（受被控端抓屏能力限制）", st.fps));
            }
        });
        sheetBody.addView(fps, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 48)));

        boolean custom = act.sessDisplayTab() == 1;
        SegmentTabView mode = new SegmentTabView(act, RemoteTheme.参考_SUB, 8);
        mode.setTabs(new String[]{t("预设画质"), t("自定义码率")}, null, custom ? 1 : 0,
                new SegmentTabView.OnPick() {
                    @Override public void onPick(int index) {
                        SessionStreamSettings st = act.sessStream();
                        act.sessSetDisplayTab(index);
                        if (index == 0) {
                            if (!isPresetKbps(st.kbps) || !st.adaptive && st.kbps == 0) {
                                st.adaptive = true;
                                st.kbps = 0;
                                st.height = 1080;
                            }
                        } else {
                            st.adaptive = false;
                            if (st.kbps <= 0 || isPresetKbps(st.kbps)) st.kbps = 10500;
                            st.height = ScreenActivity.resolveHeight(st.kbps, st.height);
                        }
                        act.sessSaveAndPush();
                        renderPage();
                    }
                });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 48));
        mlp.topMargin = Ui.dp(act, 10);
        sheetBody.addView(mode, mlp);

        if (!custom) {
            int sel = -1;
            if (s.adaptive) sel = 0;
            else {
                for (int i = 1; i < PRESET_KBPS.length; i++) {
                    if (s.kbps == PRESET_KBPS[i]) sel = i;
                }
            }
            String[] names = new String[PRESET_NAMES.length];
            String[] subs = new String[PRESET_NAMES.length];
            for (int i = 0; i < PRESET_NAMES.length; i++) {
                names[i] = t(PRESET_NAMES[i]);
                subs[i] = PRESET_SUBS[i];
            }
            SegmentTabView preset = new SegmentTabView(act, RemoteTheme.参考_SUB, 8);
            preset.setTabs(names, subs, Math.max(0, sel), new SegmentTabView.OnPick() {
                @Override public void onPick(int index) {
                    SessionStreamSettings st = act.sessStream();
                    if (index == 0) {
                        st.adaptive = true;
                        st.kbps = 0;
                        st.height = 1080;
                    } else {
                        st.adaptive = false;
                        st.height = PRESET_HEIGHT[index];
                        st.kbps = PRESET_KBPS[index];
                    }
                    act.sessSetDisplayTab(0);
                    act.sessSaveAndPush();
                    renderPage();
                    act.sessToast(t("画质：") + t(PRESET_NAMES[index])
                            + (index == 0 ? "（" + t("自适应") + "）" : "（" + PRESET_SUBS[index] + "）"));
                }
            });
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 48));
            plp.topMargin = Ui.dp(act, 8);
            sheetBody.addView(preset, plp);
        } else {
            LinearLayout box = new LinearLayout(act);
            box.setOrientation(LinearLayout.VERTICAL);
            box.setBackground(Ui.round(act, RemoteTheme.参考_SUB, 8, 0, 0));
            box.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
            int kbps = s.kbps > 0 ? s.kbps : 10500;
            int prog = Math.max(0, Math.min(59, (kbps - 500) / 500));
            bitrateValue = tx("", 12f, RemoteTheme.参考_WHITE, false);
            box.addView(bitrateValue);
            bitrateBar = new SeekBar(act);
            bitrateBar.setMax(59);
            bitrateBar.setProgress(prog);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                bitrateBar.setProgressTintList(ColorStateList.valueOf(RemoteTheme.参考_BLUE));
                bitrateBar.setThumbTintList(ColorStateList.valueOf(RemoteTheme.参考_WHITE));
                bitrateBar.setProgressBackgroundTintList(ColorStateList.valueOf(RemoteTheme.参考_TEXT30));
            }
            box.addView(bitrateBar, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 36)));
            LinearLayout ends = new LinearLayout(act);
            ends.setOrientation(LinearLayout.HORIZONTAL);
            ends.addView(tx("极致省流", 11f, RemoteTheme.参考_TEXT50, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView right = tx("超清画质", 11f, RemoteTheme.参考_TEXT50, false);
            right.setGravity(Gravity.END);
            ends.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            box.addView(ends);
            final Runnable refresh = new Runnable() {
                @Override public void run() {
                    int kb = 500 + bitrateBar.getProgress() * 500;
                    if (bitrateValue != null) bitrateValue.setText(tf("目标码率：%.1f Mbps", kb / 1000.0));
                    if (trafficHint != null) {
                        trafficHint.setText(tf("使用流量时，预估消耗：%s/分钟", (kb * 60 / 8 / 1024) + " MB"));
                    }
                }
            };
            bitrateBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) { refresh.run(); }
                @Override public void onStartTrackingTouch(SeekBar sb) { }
                @Override public void onStopTrackingTouch(SeekBar sb) {
                    SessionStreamSettings st = act.sessStream();
                    st.adaptive = false;
                    st.kbps = 500 + sb.getProgress() * 500;
                    st.height = ScreenActivity.resolveHeight(st.kbps, st.height);
                    act.sessSetDisplayTab(1);
                    act.sessSaveAndPush();
                    act.sessToast(tf("目标码率：%.1f Mbps", st.kbps / 1000.0));
                }
            });
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            blp.topMargin = Ui.dp(act, 8);
            sheetBody.addView(box, blp);
        }

        trafficHint = tx("", 12f, RemoteTheme.参考_TEXT50, false);
        trafficHint.setPadding(Ui.dp(act, 2), Ui.dp(act, 10), 0, 0);
        int estKb = s.adaptive ? 8000 : Math.max(500, s.kbps);
        trafficHint.setText(tf("使用流量时，预估消耗：%s/分钟", (estKb * 60 / 8 / 1024) + " MB"));
        if (bitrateValue != null) {
            bitrateValue.setText(tf("目标码率：%.1f Mbps", Math.max(500, s.kbps) / 1000.0));
        }
        sheetBody.addView(trafficHint);

        sheetBody.addView(sectionLabel("画面缩放"));
        SegmentTabView scale = new SegmentTabView(act, RemoteTheme.参考_SUB, 8);
        scale.setTabs(new String[]{t("适应窗口"), t("铺满屏幕"), t("原始比例")}, null,
                act.sessScaleMode(), new SegmentTabView.OnPick() {
                    @Override public void onPick(int index) {
                        act.sessSetScaleMode(index);
                        renderPage();
                    }
                });
        sheetBody.addView(scale, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 48)));

        sheetBody.addView(sectionLabel("多显示屏管理"));
        LinearLayout disp = card();
        LinearLayout screenRow = new LinearLayout(act);
        screenRow.setOrientation(LinearLayout.HORIZONTAL);
        screenRow.setGravity(Gravity.CENTER_VERTICAL);
        screenRow.setPadding(Ui.dp(act, 13), Ui.dp(act, 10), Ui.dp(act, 13), Ui.dp(act, 10));
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(Ui.dp(act, 18), Ui.dp(act, 18));
        silp.rightMargin = Ui.dp(act, 11);
        screenRow.addView(img(R.drawable.rem_ic_display, 18, RemoteTheme.参考_WHITE), silp);
        LinearLayout scol = new LinearLayout(act);
        scol.setOrientation(LinearLayout.VERTICAL);
        scol.addView(tx("主显示屏", 13f, RemoteTheme.参考_WHITE, false));
        String res = act.sessLastW() > 0 && act.sessLastH() > 0
                ? act.sessLastW() + " × " + act.sessLastH() + " · " + t("跟随被控端")
                : t("跟随被控端");
        TextView sd = Ui.text(act, res, 12f, RemoteTheme.参考_TEXT70, false);
        sd.setPadding(0, Ui.dp(act, 1), 0, 0);
        scol.addView(sd);
        screenRow.addView(scol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        screenRow.addView(tx("当前", 12f, RemoteTheme.参考_BLUE, false));
        disp.addView(screenRow);
        sheetBody.addView(disp);
        sheetBody.addView(vgap(12));
    }

    private boolean isPresetKbps(int kb) {
        for (int p : PRESET_KBPS) if (p != 0 && p == kb) return true;
        return false;
    }

    /* ------------------------------------------------------------ 安全 / 外设 / 更多 / 连接信息 */

    private void buildSafety() {
        sheetTitle.setText(t("安全设置"));
        LinearLayout c = card();
        c.addView(switchRow("远程结束后，被控端锁屏", "退出远程控制时，自动发送 Win+L 锁定被控端。",
                act.sessLockOnEnd(), new ToggleSwitchView.OnChange() {
                    @Override public void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser) {
                        act.sessSetLockOnEnd(checked);
                    }
                }));
        c.addView(hline());
        c.addView(switchRow("被控端静音", "开启后切换被控端的系统静音（音量键切换）。",
                act.sessHostMute(), new ToggleSwitchView.OnChange() {
                    @Override public void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser) {
                        act.sessToggleHostMute();
                    }
                }));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(act, 6);
        sheetBody.addView(c, clp);
        TextView hint = tx("为了您的隐私安全，建议在公共场合连接时注意周围环境，不要泄露连接码。",
                11f, RemoteTheme.参考_TEXT40, false);
        hint.setLineSpacing(Ui.dp(act, 3), 1f);
        hint.setPadding(Ui.dp(act, 4), Ui.dp(act, 14), Ui.dp(act, 4), 0);
        sheetBody.addView(hint);
    }

    private int[] periphCounts() {
        int kb = 0, mouse = 0, pad = 0, mic = 0;
        try {
            InputManager im = (InputManager) act.getSystemService(Context.INPUT_SERVICE);
            if (im != null) {
                for (int id : im.getInputDeviceIds()) {
                    InputDevice d = im.getInputDevice(id);
                    if (d == null) continue;
                    int src = d.getSources();
                    if ((src & InputDevice.SOURCE_MOUSE) == InputDevice.SOURCE_MOUSE
                            || (src & InputDevice.SOURCE_MOUSE_RELATIVE) == InputDevice.SOURCE_MOUSE_RELATIVE) mouse++;
                    else if ((src & InputDevice.SOURCE_GAMEPAD) == InputDevice.SOURCE_GAMEPAD
                            || (src & InputDevice.SOURCE_JOYSTICK) == InputDevice.SOURCE_JOYSTICK) pad++;
                    else if ((src & InputDevice.SOURCE_KEYBOARD) == InputDevice.SOURCE_KEYBOARD) kb++;
                }
            }
        } catch (Exception ignored) { }
        try {
            AudioManager am = (AudioManager) act.getSystemService(Context.AUDIO_SERVICE);
            if (am != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                mic = am.getDevices(AudioManager.GET_DEVICES_INPUTS).length;
            } else if (act.getPackageManager().hasSystemFeature(PackageManager.FEATURE_MICROPHONE)) {
                mic = 1;
            }
        } catch (Exception ignored) { }
        return new int[]{kb, mouse, pad, mic};
    }

    private void buildPeriph() {
        sheetTitle.setText(t("外设"));
        int[] c = periphCounts();
        LinearLayout pc = card();
        String[] labels = {"键盘", "鼠标", "手柄", "麦克风"};
        int[] counts = {c[0], c[1], c[2], c[3]};
        for (int i = 0; i < labels.length; i++) {
            if (i > 0) pc.addView(hline());
            pc.addView(periphRow(labels[i], counts[i] > 0));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(act, 6);
        sheetBody.addView(pc, lp);
        TextView hint = tx("显示当前手机已连接的输入设备；远程画面操作仍由触控与虚拟鼠标完成。",
                11f, RemoteTheme.参考_TEXT40, false);
        hint.setLineSpacing(Ui.dp(act, 3), 1f);
        hint.setPadding(Ui.dp(act, 4), Ui.dp(act, 14), Ui.dp(act, 4), 0);
        sheetBody.addView(hint);
    }

    private View periphRow(String label, boolean on) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(Ui.dp(act, 52));
        row.setPadding(Ui.dp(act, 13), Ui.dp(act, 10), Ui.dp(act, 13), Ui.dp(act, 10));
        row.addView(tx(label, 13f, RemoteTheme.参考_WHITE, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(tx(on ? "已连接" : "未连接", 12f,
                on ? RemoteTheme.参考_BLUE : RemoteTheme.参考_TEXT50, false));
        return row;
    }

    private void buildMore() {
        sheetTitle.setText(t("更多"));
        LinearLayout c = card();
        c.addView(navRow("连接信息", "查看当前延迟、帧率与分辨率", R.drawable.ic_wifi, PAGE_STATS));
        c.addView(hline());
        c.addView(switchRow("自动隐藏工具栏", autoHideToolbar
                        ? "开启后，工具条 3 秒无操作自动收起。" : "悬浮球与工具条始终显示。",
                autoHideToolbar, new ToggleSwitchView.OnChange() {
                    @Override public void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser) {
                        autoHideToolbar = checked;
                        h.removeCallbacks(hideRailTask);
                        if (checked && railShown) h.postDelayed(hideRailTask, 3000);
                        renderPage();
                    }
                }));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(act, 6);
        sheetBody.addView(c, lp);
    }

    private void buildStats() {
        sheetTitle.setText(t("连接信息"));
        LinearLayout c = card();
        String[] keys = {"连接状态", "当前延迟", "实时帧率", "远端画面", "码率档位", "连接地址", "编码方式"};
        for (int i = 0; i < keys.length; i++) {
            if (i > 0) c.addView(hline());
            View row = infoRow(keys[i], "");
            statValues[i] = findValueView(row);
            c.addView(row);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(act, 6);
        sheetBody.addView(c, lp);
        refreshStats();
    }

    private TextView findValueView(View row) {
        if (row instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) row;
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View ch = g.getChildAt(i);
                if (ch instanceof TextView) return (TextView) ch;
            }
        }
        return null;
    }

    private void refreshStats() {
        String[] vals = new String[7];
        vals[0] = act.sessConnected() ? t("已连接") : t("连接中");
        int rtt = act.sessLastRtt();
        vals[1] = rtt > 0 ? rtt + " ms" : "—";
        vals[2] = Math.round(act.sessLastFps()) + " fps";
        int w = act.sessLastW(), hh = act.sessLastH();
        vals[3] = w > 0 && hh > 0 ? w + " × " + hh : "—";
        vals[4] = act.sessStreamSummary();
        String ep = act.sessEndpointLabel();
        vals[5] = ep == null || ep.isEmpty() ? "—" : ep;
        vals[6] = t("JPEG 实时帧");
        for (int i = 0; i < statValues.length; i++) {
            if (statValues[i] != null && vals[i] != null) statValues[i].setText(vals[i]);
        }
    }
}
