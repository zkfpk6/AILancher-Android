package chinggu.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.SharedPreferences;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * 全屏远程会话外壳，结构对齐网易 UU 远程的真实会话界面：
 *
 * <p>竖屏底部一行 4 项（展示所有窗口 / 显示桌面 / 键盘 / 操作），横屏同一组自动变成右侧竖排
 * rail；画面始终全屏铺在下面，工具条不占画面宽度。操作面板是底部抽屉（横屏为右侧抽屉），
 * 里面是隐私条 / 功能磁贴 / 操作模式 / 显示·安全·外设·更多 二级页；键盘是独立矮抽屉，
 * 底部三个页签（输入法 / 快捷键 / 电脑键盘）。所有参数都下发到电脑真实生效，没有会员门槛。</p>
 */
public class RemoteActivity extends BaseActivity implements RemoteClient.Listener, RemoteView.Input {

    static final String EXTRA_URL = "url";

    private static final int PAGE_ROOT = 0;
    private static final int PAGE_DISPLAY = 1;
    private static final int PAGE_SECURITY = 2;
    private static final int PAGE_PERIPH = 3;
    private static final int PAGE_MORE = 4;

    private Target target;
    private RemoteClient client;
    private RemoteView view;
    private EditText keyboard;
    private FrameLayout root;
    private FrameLayout toolHost, sheetHost, keysHost;
    private RemoteSessionUi sessionUi;
    private LinearLayout toolbar, sheet, sheetBody, keysSheet, keysBody, keysTabs;
    private TextView sheetTitle, statusText, toastText, displayValue, keysTitle, connBanner;
    private ScrollView sheetScroll;
    private FrameLayout sheetBack;
    private double lastFps = 0;
    private int lastRtt = -1;
    private LinearLayout overlay;
    private TextView overlayText;
    private StreamSettings stream;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean firstFrame;
    private boolean pointerMode;
    private boolean chromeShown;
    private boolean keysShown;
    private boolean landscape;
    private boolean keyboardSuppress;
    private int lastW, lastH;
    private int page = PAGE_ROOT;
    private int lastRenderedPage = -1;
    private int rootScrollY = 0;
    private int displayTab = 0;      // 0=预设画质 1=自定义码率
    private int keysTab = 0;         // 0=输入法 1=快捷键 2=电脑键盘
    private boolean keyEdit;
    private boolean flatTouch, virtualMouse, keyMapOn, antiOcclude;
    private boolean autoUnlock, lockOnEnd, hostMute, safeRelay;
    private final List<Shortcut> shortcuts = new ArrayList<Shortcut>();
    private final List<Integer> latchedMods = new ArrayList<Integer>();

    /* ------------------------------------------------------------ 生命周期 */

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R
                    ? WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
                    : WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            getWindow().setAttributes(lp);
        }
        hideSystemBars();

        String url = getIntent().getStringExtra(EXTRA_URL);
        target = Target.parse(url);
        if (target == null) {
            Toast.makeText(this, "配对链接无效", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Prefs.remember(this, target, null);
        stream = StreamSettings.load(this);
        // 码率不落在三个预设档上就是上次用了自定义滑杆，直接回到自定义页签。
        boolean presetKbps = stream.kbps == 0 || stream.kbps == 8000
                || stream.kbps == 14000 || stream.kbps == 30000;
        displayTab = stream.adaptive || presetKbps ? 0 : 1;
        loadShortcuts();

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        view = new RemoteView(this);
        view.setInput(this);
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    if (keysShown) hideKeys();
                    if (chromeShown) hideChrome();
                    if (toolbar != null) toolbar.setVisibility(View.VISIBLE);
                    if (sessionUi != null) sessionUi.onVideoTouched();
                }
                return false;
            }
        });
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        keyboard = buildKeyboard();

        toolHost = new FrameLayout(this);
        root.addView(toolHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        sheetHost = new FrameLayout(this);
        sheetHost.setVisibility(View.GONE);
        root.addView(sheetHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        keysHost = new FrameLayout(this);
        keysHost.setVisibility(View.GONE);
        root.addView(keysHost, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        root.addView(buildToast());
        root.addView(buildConnBanner());
        root.addView(buildOverlay());

        setContentView(root);

        landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;
        buildShell();
        // UU 重做：旧自研工具条/抽屉整体退场，新会话壳（悬浮球 + 右侧工具条 + 控制中心）接管浮层。
        toolHost.setVisibility(View.GONE);
        sheetHost.setVisibility(View.GONE);
        sessionUi = new RemoteSessionUi(this);
        int shellIndex = root.indexOfChild(toastText);
        root.addView(sessionUi.root(), shellIndex < 0 ? root.getChildCount() : shellIndex,
                new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT));

        client = new RemoteClient(this, target, this);
        client.start();
        ui.postDelayed(statusTick, 1000);
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        boolean land = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE;
        if (land == landscape) return;
        landscape = land;
        // 方向变化时整块外壳按新方向重建：rail ↔ 底部工具条、底部抽屉 ↔ 右侧抽屉。
        // 旧实现只重排弹窗，导致「按旧宽度排版、左侧被裁掉」以及旋转后必须重连。
        boolean wasSheet = chromeShown, wasKeys = keysShown;
        hidePanelNow();
        hideKeysNow();
        buildShell();
        if (wasSheet) showPanel();
        if (wasKeys) toggleKeys();
        if (sessionUi != null) sessionUi.onOrientationChanged();
    }

    /* ------------------------------------------------------------ 外壳 */

    private void buildShell() {
        toolHost.removeAllViews();
        sheetHost.removeAllViews();
        keysHost.removeAllViews();
        toolbar = new LinearLayout(this);
        toolbar.setOrientation(landscape ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER);
        toolbar.setBackgroundColor(RemoteTheme.CHROME_BG);
        toolbar.setElevation(landscape ? 0 : Ui.dp(this, 8));

        toolbar.addView(toolItem(landscape ? "所有窗口" : "展示所有窗口", R.drawable.ic_layers, new Runnable() {
            @Override public void run() { comboKey(91, 9); toast("已打开任务视图"); }
        }), toolParams(0));
        toolbar.addView(toolItem("显示桌面", R.drawable.ic_home, new Runnable() {
            @Override public void run() { comboKey(91, 68); toast("已切到 Windows 桌面"); }
        }), toolParams(1));
        toolbar.addView(toolItem("键盘", R.drawable.ic_terminal, new Runnable() {
            @Override public void run() { toggleKeys(); }
        }), toolParams(2));
        toolbar.addView(toolItem("操作", R.drawable.ic_tune, new Runnable() {
            @Override public void run() { toggleChrome(); }
        }), toolParams(3));

        FrameLayout.LayoutParams tlp;
        if (landscape) {
            tlp = new FrameLayout.LayoutParams(Ui.dp(this, 60), ViewGroup.LayoutParams.MATCH_PARENT);
            tlp.gravity = Gravity.END;
        } else {
            tlp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 58));
            tlp.gravity = Gravity.BOTTOM;
        }
        toolHost.addView(toolbar, tlp);
        toolHost.setOnApplyWindowInsetsListener(new View.OnApplyWindowInsetsListener() {
            @Override public WindowInsets onApplyWindowInsets(View v, WindowInsets in) {
                int bottom = 0, right = 0;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    android.graphics.Insets b = in.getInsets(WindowInsets.Type.navigationBars());
                    bottom = Math.max(0, b.bottom);
                    right = Math.max(0, b.right);
                } else {
                    bottom = Math.max(0, in.getSystemWindowInsetBottom());
                    right = Math.max(0, in.getSystemWindowInsetRight());
                }
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) toolbar.getLayoutParams();
                if (landscape) {
                    lp.width = Ui.dp(RemoteActivity.this, 60) + right;
                } else {
                    lp.height = Ui.dp(RemoteActivity.this, 58) + bottom;
                }
                toolbar.setLayoutParams(lp);
                toolbar.setPadding(0, 0, 0, 0);
                return in;
            }
        });
        toolHost.requestApplyInsets();

        // 抽屉宿主：竖屏底部、横屏右侧，内部始终可点外部关闭。
        sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(Ui.round(this, RemoteTheme.SURFACE, landscape ? 0 : 22, RemoteTheme.BORDER, 1f));
        if (landscape) {
            sheet.setBackground(Ui.round(this, RemoteTheme.SURFACE, 20, RemoteTheme.BORDER, 1f));
        }
        sheet.setElevation(Ui.dp(this, 12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 2));
        final FrameLayout back = Ui.iconButton(this, R.drawable.ic_back, RemoteTheme.TEXT, 40,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (page == PAGE_ROOT) hideChrome(); else { page = PAGE_ROOT; renderSheet(); }
                    }
                });
        head.addView(back);
        sheetBack = back;
        sheetTitle = Ui.title(this, "操作", 17f, RemoteTheme.TEXT);
        LinearLayout.LayoutParams htlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        htlp.leftMargin = Ui.dp(this, 4);
        head.addView(sheetTitle, htlp);
        head.addView(Ui.iconButton(this, R.drawable.ic_close, RemoteTheme.MUTED, 40,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { hideChrome(); }
                }));
        sheet.addView(head);

        sheetBody = new LinearLayout(this);
        sheetBody.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        sheetBody.setPadding(pad, 0, pad, Ui.dp(this, 10));
        ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setClipToPadding(false);
        sc.addView(sheetBody);
        sheetScroll = sc;
        sheet.addView(sc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        View scrim = new View(this);
        scrim.setBackgroundColor(RemoteTheme.SCRIM_SOFT);
        scrim.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideChrome(); }
        });
        sheetHost.addView(scrim, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams slp;
        if (landscape) {
            int w = (int) (getResources().getDisplayMetrics().widthPixels * 0.46f);
            w = Math.max(Ui.dp(this, 420), Math.min(Ui.dp(this, 640), w));
            slp = new FrameLayout.LayoutParams(w, ViewGroup.LayoutParams.MATCH_PARENT);
            slp.gravity = Gravity.END;
        } else {
            slp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0);
            slp.gravity = Gravity.BOTTOM;
            slp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.70f);
        }
        sheetHost.addView(sheet, slp);
        renderSheet();

        // 键盘抽屉（对齐 UU 4.52.0）：实底 #111114、顶部紧凑页签、下方键盘体。
        keysSheet = new LinearLayout(this);
        keysSheet.setOrientation(LinearLayout.VERTICAL);
        keysSheet.setBackground(Ui.round(this, RemoteTheme.UU_KEYBOARD_BG, 14, RemoteTheme.UU_DIVIDER, 1f));
        keysSheet.setElevation(Ui.dp(this, 10));
        keysSheet.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 8));
        keysTabs = new LinearLayout(this);
        keysTabs.setOrientation(LinearLayout.HORIZONTAL);
        keysTabs.setGravity(Gravity.CENTER_VERTICAL);
        keysSheet.addView(keysTabs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40)));
        keysBody = new LinearLayout(this);
        keysBody.setOrientation(LinearLayout.VERTICAL);
        ScrollView ksc = new ScrollView(this);
        ksc.setVerticalScrollBarEnabled(false);
        ksc.addView(keysBody);
        keysSheet.addView(ksc, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        keysHost.addView(keysSheet, keysParams());
        keysHost.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideKeys(); }
        });
        renderKeys();
    }

    private void applyKeysInsets() {
        keysSheet.setPadding(keysSheet.getPaddingLeft(), keysSheet.getPaddingTop(),
                keysSheet.getPaddingRight(), Ui.dp(this, 4));
    }

    private FrameLayout.LayoutParams keysParams() {
        FrameLayout.LayoutParams lp;
        if (landscape) {
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300));
            lp.gravity = Gravity.BOTTOM;
            lp.leftMargin = Ui.dp(this, 8);
            lp.rightMargin = Ui.dp(this, 8);
            lp.bottomMargin = Ui.dp(this, 10);
        } else {
            lp = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 300));
            lp.gravity = Gravity.BOTTOM;
            lp.bottomMargin = Ui.dp(this, 10);
            lp.leftMargin = Ui.dp(this, 8);
            lp.rightMargin = Ui.dp(this, 8);
        }
        return lp;
    }

    private View toolItem(String label, int icon, final Runnable act) {
        // 用 compound drawable 把图标钉在文字上方，避免竖排 rail 里图标和文字挤到一行。
        TextView item = new TextView(this);
        item.setText(label);
        item.setTextSize(landscape ? 8.5f : 9.5f);
        item.setTextColor(RemoteTheme.TEXT);
        item.setGravity(Gravity.CENTER);
        item.setMaxLines(landscape ? 2 : 1);
        item.setIncludeFontPadding(false);
        item.setCompoundDrawablePadding(Ui.dp(this, landscape ? 3 : 4));
        android.graphics.drawable.Drawable d = getResources().getDrawable(icon, getTheme());
        int sz = Ui.dp(this, landscape ? 21 : 22);
        d.setBounds(0, 0, sz, sz);
        item.setCompoundDrawables(null, d, null, null);
        item.setPadding(Ui.dp(this, 2), Ui.dp(this, landscape ? 6 : 8), Ui.dp(this, 2), Ui.dp(this, landscape ? 6 : 6));
        Ui.press(item, Ui.round(this, Color.TRANSPARENT, 10, 0, 0));
        item.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { act.run(); }
        });
        return item;
    }
    private LinearLayout.LayoutParams toolParams(int index) {
        if (landscape) {
            return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 76));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        return lp;
    }

    /* ------------------------------------------------------------ 操作抽屉 */

    private void renderSheet() {
        if (sheetBody == null) return;
        // 开关/分段变化会重建整页；同页重建要保留滚动位置，否则抽屉会突然跳回顶部。
        final int keepY = sheetScroll == null ? 0 : sheetScroll.getScrollY();
        final boolean samePage = lastRenderedPage == page;
        if (page != PAGE_ROOT && lastRenderedPage == PAGE_ROOT) rootScrollY = keepY;
        lastRenderedPage = page;
        sheetBody.removeAllViews();
        if (page == PAGE_ROOT) {
            sheetTitle.setText("操作");
            renderRoot();
        } else if (page == PAGE_DISPLAY) {
            sheetTitle.setText("显示");
            renderDisplay();
        } else if (page == PAGE_SECURITY) {
            sheetTitle.setText("安全");
            renderSecurity();
        } else if (page == PAGE_PERIPH) {
            sheetTitle.setText("外设");
            renderPeriph();
        } else {
            sheetTitle.setText("更多");
            renderMore();
        }
        if (sheetBack != null) {
            sheetBack.setVisibility(page == PAGE_ROOT ? View.GONE : View.VISIBLE);
        }
        if (sheetScroll != null) {
            sheetScroll.post(new Runnable() {
                @Override public void run() {
                    int target = page == PAGE_ROOT ? rootScrollY : (samePage ? keepY : 0);
                    sheetScroll.scrollTo(0, target);
                }
            });
        }
    }

    private void renderRoot() {
        LinearLayout banner = new LinearLayout(this);
        banner.setOrientation(LinearLayout.HORIZONTAL);
        banner.setGravity(Gravity.CENTER_VERTICAL);
        banner.setBackground(Ui.round(this, RemoteTheme.WARN_SOFT, 12, RemoteTheme.WARN_BORDER, 1f));
        banner.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        banner.addView(Ui.icon(this, R.drawable.ic_info, 18, RemoteTheme.WARN),
                new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18)));
        TextView bt = Ui.text(this, "隐私安全状态需关注", 12.5f, RemoteTheme.WARN, true);
        LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        btlp.leftMargin = Ui.dp(this, 8);
        banner.addView(bt, btlp);
        banner.addView(Ui.icon(this, R.drawable.ic_chevron, 16, RemoteTheme.WARN));
        banner.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { page = PAGE_SECURITY; renderSheet(); }
        });
        sheetBody.addView(banner, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 两行磁贴，每行 3 个（UU 的 6 个功能磁贴）。
        sheetBody.addView(tileRow(new String[]{"退出远控", "旋转屏幕", "声音"},
                new int[]{R.drawable.ic_close, R.drawable.ic_refresh, R.drawable.ic_volume},
                new Runnable[]{new Runnable() { public void run() { finish(); } },
                        new Runnable() { public void run() { rotateScreen(); } },
                        new Runnable() { public void run() { hostMute = !hostMute; renderSheet();
                            toast(hostMute ? "已请求被控端静音（需电脑端支持）" : "已取消被控端静音"); } }}));
        sheetBody.addView(tileRow(new String[]{"仅观看", "小窗模式", "全屏窗口"},
                new int[]{R.drawable.ic_eye, R.drawable.ic_window, R.drawable.ic_expand},
                new Runnable[]{new Runnable() { public void run() { setViewOnly(!viewOnly); } },
                        new Runnable() { public void run() { toast("小窗模式：请用系统多任务把远控切为浮窗"); } },
                        new Runnable() { public void run() { toast("已是全屏窗口模式"); } }}));

        sheetBody.addView(sectionRow("操作"));
        sheetBody.addView(switchRow("启用按键映射", "把屏幕上的虚拟按键映射成键盘/鼠标操作，需要电脑端提供方案。",
                keyMapOn, new Runnable() {
                    @Override public void run() {
                        keyMapOn = !keyMapOn;
                        renderSheet();
                        if (keyMapOn) toast("按键映射需要电脑端方案，当前版本暂未下发");
                    }
                }));

        sheetBody.addView(pad(Ui.dp(this, 10)));
        sheetBody.addView(segRow(new String[]{"屏幕触控", "鼠标指针"}, pointerMode ? 1 : 0, 12f,
                new SegPick() {
                    @Override public void pick(int v) {
                        pointerMode = v == 1;
                        if (!pointerMode && virtualMouse) {
                            // 回到屏幕触控必须真正退回直点：先关浮层再改绘制模式，
                            // 否则 setPointerMode(true) 会把光标留在画面上，点哪都不跳。
                            virtualMouse = false;
                            hideMousePanel();
                        }
                        view.setPointerMode(pointerMode);
                        renderSheet();
                        toast(pointerMode ? "鼠标指针：滑动移动光标，轻点=单击" : "屏幕触控：点哪里点哪里");
                    }
                }));

        sheetBody.addView(switchRow("平板触控模式", "支持多点触控，建议玩原神、杀戮尖塔等游戏触屏版时开启。",
                flatTouch, new Runnable() {
                    @Override public void run() {
                        flatTouch = !flatTouch;
                        renderSheet();
                        toast(flatTouch ? "平板触控模式已开（多点触控随电脑端能力生效）" : "平板触控模式已关");
                    }
                }));
        sheetBody.addView(switchRow("虚拟鼠标", "右侧浮出鼠标球，展开后是左右键、滚轮和中键。",
                virtualMouse, new Runnable() {
                    @Override public void run() { toggleVirtualMouse(); }
                }));

        sheetBody.addView(pad(Ui.dp(this, 8)));
        sheetBody.addView(navRow("显示", "帧率、画质、码率、被控端屏幕", R.drawable.ic_tune, PAGE_DISPLAY));
        sheetBody.addView(navRow("安全", "自动解锁、结束后锁屏、被控端静音", R.drawable.ic_settings, PAGE_SECURITY));
        sheetBody.addView(navRow("外设", "手柄、键盘、鼠标、麦克风", R.drawable.ic_remote, PAGE_PERIPH));
        sheetBody.addView(navRow("更多", "文件传输、网络状态、安全中转", R.drawable.ic_more, PAGE_MORE));
        sheetBody.addView(pad(Ui.dp(this, 12)));
    }

    private void renderDisplay() {
        sheetBody.addView(sectionRow("帧率与画面"));
        sheetBody.addView(fpsTabs());

        sheetBody.addView(pad(Ui.dp(this, 14)));
        sheetBody.addView(segRow(new String[]{"预设画质", "自定义码率"}, displayTab, 13f,
                new SegPick() {
                    @Override public void pick(int v) { displayTab = v; renderSheet(); }
                }));

        if (displayTab == 0) {
            sheetBody.addView(pad(Ui.dp(this, 12)));
            sheetBody.addView(presetRow());
            String kbps = stream.adaptive ? "自动" : String.valueOf(stream.kbps);
            sheetBody.addView(hint("当前：" + stream.summary(this) + "\n使用流量时，按当前档位预估消耗："
                    + estimateText() + "。"));
        } else {
            sheetBody.addView(pad(Ui.dp(this, 14)));
            sheetBody.addView(customBitrate());
        }

        sheetBody.addView(pad(Ui.dp(this, 16)));
        sheetBody.addView(sectionRow("多显示屏管理"));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, RemoteTheme.SURFACE_2, 14, 0, 0));
        card.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 6));
        TextView vp = Ui.text(this, "虚拟屏 1", 13.5f, RemoteTheme.TEXT, true);
        card.addView(vp, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44)));
        card.addView(infoRow("分辨率", lastW > 0 && lastH > 0
                ? "跟随被控端 (" + lastW + " × " + lastH + ")" : "跟随被控端"));
        card.addView(infoRow("缩放", "100% (推荐)"));
        card.addView(infoRow("方向", lastW > 0 && lastH > 0 && lastW >= lastH ? "横向" : "横向"));
        card.addView(switchRow("自适应防遮挡", "开启后，跟随当前显示屏分辨率的画面将会避开摄像头等遮挡区域。",
                antiOcclude, new Runnable() {
                    @Override public void run() { antiOcclude = !antiOcclude; renderSheet(); }
                }));
        sheetBody.addView(card);
        sheetBody.addView(pad(Ui.dp(this, 12)));
    }

    /** 帧率：与 UU「帧率与画面」一致的全档位横向页签（15–144 帧，受控端抓屏能力限制）。 */
    private View fpsTabs() {
        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < StreamSettings.FPS_OPTIONS.length; i++) {
            final int f = StreamSettings.FPS_OPTIONS[i];
            boolean sel = f == stream.fps;
            TextView chip = Ui.centered(this, f + " 帧", 12.5f,
                    sel ? RemoteTheme.ON_PRIMARY_CONTAINER : RemoteTheme.MUTED, sel);
            chip.setBackground(Ui.round(this,
                    sel ? RemoteTheme.PRIMARY_CONTAINER : RemoteTheme.SURFACE_2, 999,
                    sel ? RemoteTheme.PRIMARY : 0, sel ? 1.2f : 0));
            chip.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
            chip.setSingleLine(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    stream.adaptive = false;
                    stream.fps = f;
                    stream.save(RemoteActivity.this);
                    pushStream();
                    renderSheet();
                    toast("帧率：" + stream.fps + " fps（受被控端抓屏能力限制）");
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) lp.leftMargin = Ui.dp(this, 8);
            row.addView(chip, lp);
        }
        hs.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return hs;
    }

    private View presetRow() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        String[] names = {"自动", "省流", "高清", "超清", "原画"};
        String[] subs = {"——", "3M", "8M", "14M", "30M"};
        final int[] h = {-1, 540, 720, 1080, 1080};
        final int[] k = {0, 3000, 8000, 14000, 30000};
        int selected = -1;
        if (stream.adaptive) {
            selected = 0;
        } else {
            if (stream.kbps == 30000) selected = 4;
            else if (stream.kbps == 14000) selected = 3;
            else if (stream.kbps == 8000) selected = 2;
            else if (stream.kbps == 3000) selected = 1;
        }
        for (int i = 0; i < names.length; i++) {
            final int idx = i;
            LinearLayout c = new LinearLayout(this);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER);
            boolean on = i == selected;
            c.setBackground(Ui.round(this, on ? RemoteTheme.PRIMARY_CONTAINER : RemoteTheme.SURFACE_3,
                    12, on ? RemoteTheme.PRIMARY : 0, on ? 1.5f : 0));
            c.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 10));
            c.addView(Ui.centered(this, names[i], 13f,
                    on ? RemoteTheme.ON_PRIMARY_CONTAINER : RemoteTheme.TEXT, on));
            TextView sub = Ui.centered(this, subs[i], 10f,
                    on ? RemoteTheme.ON_PRIMARY_CONTAINER : RemoteTheme.FAINT, false);
            sub.setPadding(0, Ui.dp(this, 4), 0, 0);
            c.addView(sub);
            c.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx == 0) {
                        stream.adaptive = true;
                        stream.kbps = 0;
                    } else {
                        stream.adaptive = false;
                        stream.height = h[idx];
                        stream.kbps = k[idx];
                    }
                    stream.save(RemoteActivity.this);
                    pushStream();
                    renderSheet();
                    toast("画质：" + names[idx] + (idx == 0 ? "（自适应）" : "（" + k[idx] / 1000 + "Mbps）"));
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = i == names.length - 1 ? 0 : Ui.dp(this, 8);
            row.addView(c, lp);
        }
        return row;
    }

    private View customBitrate() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int kbps = stream.kbps > 0 ? stream.kbps : 8000;
        int progress = Math.max(0, Math.min(59, (kbps - 500) / 500));
        final TextView value = Ui.text(this, "", 13f, RemoteTheme.TEXT, true);
        box.addView(value);
        SeekBar bar = new SeekBar(this);
        bar.setMax(59);
        bar.setProgress(progress);
        box.addView(bar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40)));
        LinearLayout ends = new LinearLayout(this);
        ends.setOrientation(LinearLayout.HORIZONTAL);
        ends.addView(Ui.text(this, "极致省流", 10.5f, RemoteTheme.FAINT, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView right = Ui.text(this, "30Mbps", 10.5f, RemoteTheme.FAINT, false);
        right.setGravity(Gravity.END);
        ends.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        box.addView(ends);
        final Runnable refresh = new Runnable() {
            @Override public void run() {
                int kb = 500 + bar.getProgress() * 500;
                value.setText("目标码率 " + (kb / 1000.0) + " Mbps · 约 " + (kb * 60 / 8 / 1024) + " MB/分钟");
            }
        };
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int p, boolean fromUser) {
                refresh.run();
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { }
            @Override public void onStopTrackingTouch(SeekBar sb) {
                stream.adaptive = false;
                stream.kbps = 500 + sb.getProgress() * 500;
                stream.save(RemoteActivity.this);
                pushStream();
                toast("目标码率 " + (stream.kbps / 1000.0) + " Mbps（由电脑端编码质量闭环逼近）");
            }
        });
        refresh.run();
        return box;
    }

    private void renderSecurity() {
        sheetBody.addView(switchRow("自动解锁被控端", "记住 Windows 开机密码，连接后自动登录系统。密码只在本地加密存储。",
                autoUnlock, new Runnable() {
                    @Override public void run() {
                        autoUnlock = !autoUnlock;
                        renderSheet();
                        toast(autoUnlock ? "需要电脑端保存登录凭据，当前版本暂未下发" : "已关闭自动解锁");
                    }
                }));
        sheetBody.addView(switchRow("远程结束后，被控端锁屏", "退出远控时把 Windows 会话锁上。",
                lockOnEnd, new Runnable() {
                    @Override public void run() {
                        lockOnEnd = !lockOnEnd;
                        renderSheet();
                        if (lockOnEnd) comboKey(91, 76);
                    }
                }));
        sheetBody.addView(switchRow("被控端静音运行", "开启后会将被控端设置为静音，控制端仍能播放被控端声音。",
                hostMute, new Runnable() {
                    @Override public void run() {
                        hostMute = !hostMute;
                        renderSheet();
                        toast(hostMute ? "已请求被控端静音（需电脑端静音通道）" : "已恢复被控端声音");
                    }
                }));
        sheetBody.addView(pad(Ui.dp(this, 14)));
        sheetBody.addView(hint("隐私提示：远控期间请确认被控端周围环境与屏幕内容，避免泄露密码、聊天记录等隐私信息。"));
    }

    private void renderPeriph() {
        sheetBody.addView(listRow("手柄", "", "无", R.drawable.ic_remote));
        sheetBody.addView(listRow("键盘", "", "无", R.drawable.ic_terminal));
        sheetBody.addView(listRow("鼠标", "", "无", R.drawable.ic_tune));
        sheetBody.addView(listRow("麦克风", "", "无", R.drawable.ic_volume));
        sheetBody.addView(pad(Ui.dp(this, 12)));
        sheetBody.addView(hint("外设直通需要电脑端枚举 USB/HID 设备，当前版本只展示手机侧外设状态。"));
    }

    private void renderMore() {
        sheetBody.addView(listRow("文件传输", "在手机与电脑之间传文件", "暂未开放", R.drawable.ic_folder));
        LinearLayout net = listRow("网络状态", "", (lastRtt > 0 ? lastRtt + " ms" : "—"), R.drawable.ic_wifi);
        net.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toast("延迟 " + (lastRtt > 0 ? lastRtt + " ms" : "测量中") + " · 当前地址 " + endpointLabel()); }
        });
        sheetBody.addView(net);
        sheetBody.addView(switchRow("使用安全中转连接", "远控卡顿时，可尝试开启以优化远控体验，仅本次远控生效。",
                safeRelay, new Runnable() {
                    @Override public void run() {
                        safeRelay = !safeRelay;
                        renderSheet();
                        toast(safeRelay ? "安全中转需要服务端支持，当前版本暂未下发" : "已关闭安全中转");
                    }
                }));
        sheetBody.addView(pad(Ui.dp(this, 14)));
        statusText = Ui.text(this, panelStatusText(endpointLabel(), lastRtt), 11.5f, RemoteTheme.FAINT, false);
        statusText.setLineSpacing(Ui.dp(this, 2), 1f);
        sheetBody.addView(statusText);
    }

    /* ------------------------------------------------------------ 通用控件 */

    private View tileRow(String[] labels, int[] icons, Runnable[] acts) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, Ui.dp(this, 12), 0, 0);
        for (int i = 0; i < labels.length; i++) {
            final Runnable act = acts[i];
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setBackground(Ui.round(this, RemoteTheme.SURFACE_2, 12, 0, 0));
            tile.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 10));
            tile.addView(Ui.icon(this, icons[i], 20, RemoteTheme.TEXT));
            TextView tv = Ui.centered(this, labels[i], 10f, RemoteTheme.MUTED, false);
            tv.setSingleLine(true);
            tv.setPadding(0, Ui.dp(this, 6), 0, 0);
            tile.addView(tv);
            Ui.press(tile, Ui.round(this, RemoteTheme.SURFACE_2, 12, 0, 0));
            tile.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { act.run(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 72), 1f);
            lp.rightMargin = i == labels.length - 1 ? 0 : Ui.dp(this, 8);
            row.addView(tile, lp);
        }
        return row;
    }

    private View navRow(String title, String desc, int icon, final int targetPage) {
        LinearLayout row = listRow(title, desc, "", icon);
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { page = targetPage; renderSheet(); }
        });
        return row;
    }

    private LinearLayout listRow(String title, String desc, String trailing, int icon) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        if (icon != 0) {
            row.addView(Ui.icon(this, icon, 20, RemoteTheme.MUTED),
                    new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        }
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 12);
        col.addView(Ui.text(this, title, 14f, RemoteTheme.TEXT, false));
        if (desc != null && !desc.isEmpty()) {
            TextView d = Ui.text(this, desc, 11f, RemoteTheme.FAINT, false);
            d.setPadding(0, Ui.dp(this, 3), 0, 0);
            col.addView(d);
        }
        row.addView(col, clp);
        if (trailing != null && !trailing.isEmpty()) {
            row.addView(Ui.text(this, trailing, 12f, RemoteTheme.MUTED, false));
        }
        row.addView(Ui.icon(this, R.drawable.ic_chevron, 16, RemoteTheme.FAINT),
                new LinearLayout.LayoutParams(Ui.dp(this, 16), Ui.dp(this, 16)));
        Ui.press(row, Ui.round(this, Color.TRANSPARENT, 10, 0, 0));
        row.addView(divider(), new LinearLayout.LayoutParams(0, 0));
        return row;
    }

    private View infoRow(String k, String v) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        row.addView(Ui.text(this, k, 13f, RemoteTheme.MUTED, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.4f));
        TextView val = Ui.text(this, v, 13f, RemoteTheme.TEXT, false);
        val.setGravity(Gravity.END);
        row.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 0.6f));
        return row;
    }

    private View switchRow(String title, String desc, boolean on, final Runnable toggle) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 14f, RemoteTheme.TEXT, false));
        if (desc != null && !desc.isEmpty()) {
            TextView d = Ui.text(this, desc, 11f, RemoteTheme.FAINT, false);
            d.setPadding(0, Ui.dp(this, 4), 0, 0);
            d.setLineSpacing(Ui.dp(this, 2), 1f);
            col.addView(d);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = Ui.dp(this, 12);
        row.addView(col, clp);

        FrameLayout sw = new FrameLayout(this);
        sw.setBackground(Ui.round(this, on ? RemoteTheme.PRIMARY : RemoteTheme.SURFACE_3, 999, 0, 0));
        View thumb = new View(this);
        thumb.setBackground(Ui.round(this, on ? RemoteTheme.ON_PRIMARY : RemoteTheme.MUTED, 999, 0, 0));
        int size = Ui.dp(this, 20);
        FrameLayout.LayoutParams thp = new FrameLayout.LayoutParams(size, size);
        thp.gravity = on ? Gravity.END : Gravity.START;
        thp.rightMargin = Ui.dp(this, 3);
        thp.leftMargin = Ui.dp(this, 3);
        thp.topMargin = Ui.dp(this, 3);
        thp.bottomMargin = Ui.dp(this, 3);
        sw.addView(thumb, thp);
        row.addView(sw, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 26)));
        sw.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggle.run(); }
        });
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggle.run(); }
        });
        return row;
    }

    private View sectionRow(String text) {
        TextView t = Ui.text(this, text, 11.5f, RemoteTheme.FAINT, true);
        t.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 6));
        return t;
    }

    private View hint(String text) {
        TextView t = Ui.text(this, text, 11f, RemoteTheme.UU_TEXT50, false);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        t.setPadding(0, Ui.dp(this, 10), 0, 0);
        return t;
    }

    private View pad(int h) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, h));
        return v;
    }

    private View divider() {
        View v = new View(this);
        v.setBackgroundColor(RemoteTheme.BORDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 1));
        return v;
    }

    private View segRow(String[] labels, int selected, float sp, final SegPick cb) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setBackground(Ui.round(this, RemoteTheme.SURFACE_2, 12, 0, 0));
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean sel = i == selected;
            TextView chip = Ui.centered(this, labels[i], sp,
                    sel ? RemoteTheme.ON_PRIMARY_CONTAINER : RemoteTheme.MUTED, sel);
            chip.setBackground(Ui.round(this, sel ? RemoteTheme.PRIMARY_CONTAINER : 0, 9, 0, 0));
            chip.setPadding(Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10));
            chip.setSingleLine(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { cb.pick(idx); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0,
                    ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            row.addView(chip, lp);
        }
        return row;
    }

    private interface SegPick { void pick(int v); }

    private String estimateText() {
        int kb = stream.adaptive ? 8000 : stream.kbps;
        if (kb <= 0) kb = 8000;
        return (kb * 60 / 8 / 1024) + " MB/分钟";
    }

    /* ------------------------------------------------------------ 抽屉开合 */

    private void showPanel() {
        if (chromeShown) return;
        if (keysShown) hideKeys();
        chromeShown = true;
        if (toolbar != null) toolbar.setVisibility(View.GONE);
        page = PAGE_ROOT;
        rootScrollY = 0;
        renderSheet();
        if (sheetBody != null) sheetBody.scrollTo(0, 0);
        sheetHost.setVisibility(View.VISIBLE);
        if (landscape) {
            sheet.setTranslationX(Ui.dp(this, 40));
            sheet.animate().translationX(0).alpha(1f).setDuration(180).start();
        } else {
            sheet.setTranslationY(Ui.dp(this, 80));
            sheet.animate().translationY(0).alpha(1f).setDuration(180).start();
        }
    }

    private void hidePanelNow() {
        chromeShown = false;
        if (sheetHost != null) sheetHost.setVisibility(View.GONE);
        if (toolbar != null) toolbar.setVisibility(View.VISIBLE);
    }

    private void hideChrome() {
        if (!chromeShown) return;
        chromeShown = false;
        final View targetView = sheet;
        targetView.animate().translationY(landscape ? 0 : Ui.dp(this, 80))
                .translationX(landscape ? Ui.dp(this, 40) : 0)
                .alpha(0f).setDuration(150)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!chromeShown && sheetHost != null) sheetHost.setVisibility(View.GONE);
                        if (!chromeShown && !keysShown && toolbar != null) toolbar.setVisibility(View.VISIBLE);
                    }
                }).start();
    }

    private void toggleChrome() { if (chromeShown) hideChrome(); else showPanel(); }

    /* ------------------------------------------------------------ 键盘抽屉 */

    private void renderKeys() {
        if (keysBody == null) return;
        keysBody.removeAllViews();
        keysTabs.removeAllViews();
        // 三页签共用同一高度：切换页签时面板与页签位置保持不动（避免页签上下跳）。
        FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) keysSheet.getLayoutParams();
        klp.height = Ui.dp(this, landscape ? 300 : 370);
        keysSheet.setLayoutParams(klp);
        String[] tabs = {"输入法", "快捷键", "电脑键盘"};
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            boolean sel = keysTab == i;
            TextView tv = Ui.centered(this, tabs[i], 11.5f,
                    sel ? RemoteTheme.UU_WHITE : RemoteTheme.UU_TEXT70, sel);
            tv.setBackground(Ui.round(this, sel ? RemoteTheme.UU_BLUE : RemoteTheme.UU_KEY, 8, 0, 0));
            tv.setClickable(true);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { keysTab = idx; renderKeys(); }
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    Ui.dp(this, tabs[i].length() > 3 ? 96 : 80), Ui.dp(this, 32));
            tlp.rightMargin = Ui.dp(this, 8);
            keysTabs.addView(tv, tlp);
        }

        if (keysTab == 0) {
            if (keyboard.getParent() instanceof ViewGroup) {
                ((ViewGroup) keyboard.getParent()).removeView(keyboard);
            }
            keysBody.addView(keyboard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));
            keysBody.addView(hint("点输入框拉起系统输入法，输入内容实时发送到 Windows；支持回车换行。"));
        } else if (keysTab == 1) {
            renderShortcuts();
        } else {
            renderPcKeyboard();
        }
    }

    private void renderShortcuts() {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Ui.dp(this, 8), 0, 0);
        head.addView(Ui.text(this, keyEdit ? "长按拖动快捷键可移动位置哦" : "点按快捷键直接发送到 Windows",
                11f, RemoteTheme.UU_TEXT50, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView action = Ui.text(this, keyEdit ? "完成" : "编辑", 12f, RemoteTheme.UU_BLUE, true);
        action.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        action.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                keyEdit = !keyEdit;
                if (!keyEdit) saveShortcuts();
                renderKeys();
            }
        });
        head.addView(action);
        keysBody.addView(head);
        if (keyEdit) {
            TextView add = Ui.text(this, "＋ 添加", 12f, RemoteTheme.UU_BLUE, true);
            add.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
            add.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { addShortcutDialog(); }
            });
            keysBody.addView(add);
        }

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < shortcuts.size(); i += 3) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(this, 8), 0, 0);
            for (int j = 0; j < 3; j++) {
                final int idx = i + j;
                if (idx >= shortcuts.size()) {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                    continue;
                }
                Shortcut sc = shortcuts.get(idx);
                LinearLayout tile = new LinearLayout(this);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(Ui.round(this, RemoteTheme.UU_KEY, 10, 0, 0));
                tile.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 6));
                tile.addView(Ui.centered(this, sc.combo, 11.5f, RemoteTheme.UU_WHITE, true));
                TextView n = Ui.centered(this, sc.name, 10f, RemoteTheme.UU_TEXT60, false);
                n.setPadding(0, Ui.dp(this, 4), 0, 0);
                tile.addView(n);
                if (keyEdit) tile.setAlpha(0.7f);
                tile.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (keyEdit) {
                            shortcuts.remove(idx);
                            renderKeys();
                        } else {
                            sendShortcut(shortcuts.get(idx));
                        }
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 58), 1f);
                lp.rightMargin = j == 2 ? 0 : Ui.dp(this, 8);
                row.addView(tile, lp);
            }
            grid.addView(row);
        }
        keysBody.addView(grid);
    }

    private void renderPcKeyboard() {
        keysBody.addView(hint("组合键模式：先点亮 Ctrl / Shift / Alt / Win，再按字符键发送组合；再点一次取消。"));
        final String[][] rows = {
                {"Esc", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "Back"},
                {"Tab", "Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "Enter"},
                {"Shift", "A", "S", "D", "F", "G", "H", "J", "K", "L", ";", "'"},
                {"Ctrl", "Z", "X", "C", "V", "B", "N", "M", ",", ".", "/", "Space"}
        };
        LinearLayout mods = new LinearLayout(this);
        mods.setOrientation(LinearLayout.HORIZONTAL);
        String[] modNames = {"Ctrl", "Shift", "Alt", "Win"};
        final int[] modCodes = {17, 16, 18, 91};
        for (int i = 0; i < modNames.length; i++) {
            final int code = modCodes[i];
            boolean on = latchedMods.contains(code);
            TextView tv = Ui.centered(this, modNames[i], 11.5f,
                    on ? RemoteTheme.UU_WHITE : RemoteTheme.UU_TEXT70, on);
            tv.setBackground(Ui.round(this, on ? RemoteTheme.UU_BLUE : RemoteTheme.UU_KEY, 8, 0, 0));
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (latchedMods.contains(code)) latchedMods.remove(Integer.valueOf(code));
                    else latchedMods.add(Integer.valueOf(code));
                    renderKeys();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1f);
            lp.rightMargin = i == modNames.length - 1 ? 0 : Ui.dp(this, 6);
            mods.addView(tv, lp);
        }
        keysBody.addView(mods, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 34)));

        for (final String[] row : rows) {
            LinearLayout r = new LinearLayout(this);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(0, Ui.dp(this, 5), 0, 0);
            for (int i = 0; i < row.length; i++) {
                final String label = row[i];
                TextView k = Ui.centered(this, label, label.length() > 1 ? 9.5f : 10.5f,
                        RemoteTheme.UU_WHITE, false);
                k.setSingleLine(true);
                k.setBackground(Ui.round(this, RemoteTheme.UU_KEY, 6, 0, 0));
                k.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { tapPcKey(label); }
                });
                float weight = label.equals("Space") ? 2.4f
                        : (label.equals("Back") || label.equals("Enter") || label.equals("Shift")
                        || label.equals("Ctrl")) ? 1.25f : 1f;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 40), weight);
                lp.rightMargin = i == row.length - 1 ? 0 : Ui.dp(this, 3);
                r.addView(k, lp);
            }
            keysBody.addView(r);
        }
    }

    private void tapPcKey(String label) {
        int code = pcKeyCode(label);
        if (code == 0) return;
        sendKeyCombo(code);
    }

    private void sendKeyCombo(int code) {
        if (client == null) return;
        for (Integer m : latchedMods) client.key(m, 0, true);
        client.tapKey(code, 0);
        for (int i = latchedMods.size() - 1; i >= 0; i--) client.key(latchedMods.get(i), 0, false);
        boolean had = !latchedMods.isEmpty();
        latchedMods.clear();
        if (had) renderKeys();
    }

    private int pcKeyCode(String label) {
        if (label.length() == 1) {
            char c = Character.toUpperCase(label.charAt(0));
            if (c >= 'A' && c <= 'Z') return c;
            if (c >= '0' && c <= '9') return c;
            if (label.equals(",")) return 188;
            if (label.equals(".")) return 190;
            if (label.equals("/")) return 191;
            if (label.equals(";")) return 186;
            if (label.equals("'")) return 222;
        }
        if (label.equals("Esc")) return 27;
        if (label.equals("Tab")) return 9;
        if (label.equals("Enter")) return 13;
        if (label.equals("Back")) return 8;
        if (label.equals("Space")) return 32;
        if (label.equals("Shift")) return 16;
        if (label.equals("Ctrl")) return 17;
        if (label.equals("Alt")) return 18;
        if (label.equals("Win")) return 91;
        return 0;
    }

    /* ------------------------------------------------------------ 快捷键数据 */

    private static final class Shortcut {
        String combo;
        String name;
        int[] codes;
        Shortcut(String combo, String name, int... codes) {
            this.combo = combo; this.name = name; this.codes = codes;
        }
    }

    private void loadShortcuts() {
        shortcuts.clear();
        String raw = shortcutPrefs().getString("list", "");
        if (raw != null && !raw.isEmpty()) {
            String[] items = raw.split("\\|");
            for (String it : items) {
                String[] p = it.split("~");
                if (p.length < 3) continue;
                String[] cs = p[2].split(",");
                int[] codes = new int[cs.length];
                try {
                    for (int i = 0; i < cs.length; i++) codes[i] = Integer.parseInt(cs[i]);
                } catch (Exception e) { continue; }
                shortcuts.add(new Shortcut(p[0], p[1], codes));
            }
        }
        if (shortcuts.isEmpty()) {
            shortcuts.add(new Shortcut("Ctrl+C", "复制", 17, 67));
            shortcuts.add(new Shortcut("Ctrl+V", "粘贴", 17, 86));
            shortcuts.add(new Shortcut("Alt+Tab", "切换应用", 18, 9));
            shortcuts.add(new Shortcut("Ctrl+A", "全选", 17, 65));
            shortcuts.add(new Shortcut("Ctrl+Z", "撤销", 17, 90));
            shortcuts.add(new Shortcut("Ctrl+X", "剪切", 17, 88));
            shortcuts.add(new Shortcut("Ctrl+S", "保存", 17, 83));
            shortcuts.add(new Shortcut("Win+D", "桌面", 91, 68));
            shortcuts.add(new Shortcut("Win+Tab", "所有窗口", 91, 9));
            shortcuts.add(new Shortcut("Alt+F4", "关闭窗口", 18, 115));
            shortcuts.add(new Shortcut("Win+L", "锁屏", 91, 76));
            shortcuts.add(new Shortcut("Tab", "Tab", 9));
        }
    }

    private SharedPreferences shortcutPrefs() {
        return getSharedPreferences("ail_remote", MODE_PRIVATE);
    }

    private void saveShortcuts() {
        StringBuilder sb = new StringBuilder();
        for (Shortcut s : shortcuts) {
            if (sb.length() > 0) sb.append('|');
            sb.append(s.combo).append('~').append(s.name).append('~');
            for (int i = 0; i < s.codes.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(s.codes[i]);
            }
        }
        shortcutPrefs().edit().putString("list", sb.toString()).apply();
    }

    private void sendShortcut(Shortcut s) {
        if (client == null || s.codes.length == 0) return;
        for (int i = 0; i < s.codes.length - 1; i++) client.key(s.codes[i], 0, true);
        client.tapKey(s.codes[s.codes.length - 1], 0);
        for (int i = s.codes.length - 2; i >= 0; i--) client.key(s.codes[i], 0, false);
        toast("已发送 " + s.combo);
    }

    private void addShortcutDialog() {
        final EditText name = new EditText(this);
        name.setHint("名称（最多 5 个字）");
        name.setTextSize(13);
        final EditText combo = new EditText(this);
        combo.setHint("按键组合，如 Ctrl+Alt+D");
        combo.setTextSize(13);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        box.setPadding(p, p / 2, p, 0);
        box.addView(combo);
        box.addView(name);
        new AlertDialog.Builder(this)
                .setTitle("添加快捷键")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String c = combo.getText().toString().trim();
                        String n = name.getText().toString().trim();
                        int[] codes = parseCombo(c);
                        if (codes.length == 0) { toast("按键组合无法识别"); return; }
                        if (n.isEmpty()) n = c;
                        shortcuts.add(new Shortcut(c, n, codes));
                        saveShortcuts();
                        renderKeys();
                    }
                }).show();
    }

    private int[] parseCombo(String text) {
        if (text == null || text.isEmpty()) return new int[0];
        String[] parts = text.split("\\+");
        List<Integer> out = new ArrayList<Integer>();
        for (String raw : parts) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            String up = s.toUpperCase();
            int code = 0;
            if (up.equals("CTRL")) code = 17;
            else if (up.equals("SHIFT")) code = 16;
            else if (up.equals("ALT")) code = 18;
            else if (up.equals("WIN")) code = 91;
            else if (up.equals("ESC")) code = 27;
            else if (up.equals("TAB")) code = 9;
            else if (up.equals("ENTER")) code = 13;
            else if (up.equals("SPACE")) code = 32;
            else if (up.startsWith("F") && up.length() <= 3) {
                try { int n = Integer.parseInt(up.substring(1)); if (n >= 1 && n <= 12) code = 111 + n; }
                catch (Exception ignored) { }
            } else if (s.length() == 1) {
                char c = Character.toUpperCase(s.charAt(0));
                if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) code = c;
            }
            if (code != 0) out.add(Integer.valueOf(code));
        }
        int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
        return arr;
    }

    /* ------------------------------------------------------------ 输入 */

    private EditText buildKeyboard() {
        // 可见输入框：键盘面板里直接可点、可聚焦，系统输入法才有确定的落点。
        // commitText 负责软键盘最终上屏文字；TextWatcher 兜底硬件键盘 / adb input text
        // 这类不经过 commitText 的输入（模拟器与外接键盘实测都会走这条）。
        EditText e = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
                InputConnection base = super.onCreateInputConnection(outAttrs);
                if (base == null) return null;
                return new InputConnectionWrapper(base, true) {
                    @Override public boolean commitText(CharSequence text, int newCursorPosition) {
                        sendCommittedText(text);
                        return true;
                    }
                    @Override public boolean setComposingText(CharSequence text, int newCursorPosition) {
                        // 组词中的拼音不能发到 Windows，等 commitText 再发。
                        return true;
                    }
                    @Override public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                        if (client != null) {
                            for (int i = 0; i < Math.max(beforeLength, afterLength); i++) client.tapKey(8, 0);
                        }
                        return true;
                    }
                    @Override public boolean sendKeyEvent(KeyEvent event) {
                        if (event != null && event.getAction() == KeyEvent.ACTION_DOWN) {
                            if (handleRemoteKey(event.getKeyCode())) return true;
                        }
                        return super.sendKeyEvent(event);
                    }
                };
            }
        };
        e.setBackground(Ui.round(this, RemoteTheme.UU_KEY, 10, 0, 0));
        e.setHint("点这里输入文字，实时发送到 Windows");
        e.setHintTextColor(RemoteTheme.UU_TEXT50);
        e.setTextColor(RemoteTheme.UU_WHITE);
        e.setTextSize(13);
        e.setCursorVisible(true);
        e.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        e.setFocusable(true);
        e.setFocusableInTouchMode(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
        e.addTextChangedListener(new android.text.TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (keyboardSuppress) return;
                // 只发“本次新增/删除”的部分：整段重发会把已输入的字符再发一遍（实测 x,y 变成 xxy）。
                if (before > 0 && client != null) {
                    for (int i = 0; i < before; i++) client.tapKey(8, 0);
                }
                if (count > 0) sendCommittedText(s.subSequence(start, start + count));
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        e.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event != null && event.getAction() == KeyEvent.ACTION_DOWN) {
                    return handleRemoteKey(keyCode);
                }
                return true;
            }
        });
        return e;
    }

    private void sendCommittedText(CharSequence text) {
        if (client == null || text == null) return;
        String s = text.toString();
        if (s.isEmpty()) return;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\n') {
                if (i > start) client.text(s.substring(start, i));
                client.tapKey(13, 0);
                start = i + 1;
            }
        }
        if (start < s.length()) client.text(s.substring(start));
    }

    private boolean handleRemoteKey(int keyCode) {
        if (client == null) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DEL: client.tapKey(8, 0); return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: client.tapKey(13, 0); return true;
            case KeyEvent.KEYCODE_ESCAPE: client.tapKey(27, 0); return true;
            case KeyEvent.KEYCODE_TAB: client.tapKey(9, 0); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: client.tapKey(37, 0); return true;
            case KeyEvent.KEYCODE_DPAD_UP: client.tapKey(38, 0); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: client.tapKey(39, 0); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: client.tapKey(40, 0); return true;
            default: return false;
        }
    }

    /** 按下修饰键 → 敲键 → 释放，用于 Win+D / Win+Tab / Win+L 这类组合键。 */
    private void comboKey(final int mod, final int code) {
        if (client == null) return;
        client.key(mod, 0, true);
        client.key(code, 0, true);
        client.key(code, 0, false);
        client.key(mod, 0, false);
    }

    /** 仅观看：本期明确不做，只提示，不改状态、不假装已生效。 */
    private void setViewOnly(boolean on) {
        toast("仅观看：本期不做");
    }

    private boolean viewOnly;
    private VirtualMousePanel mousePanel;

    /** 虚拟鼠标浮层：1:1 复刻 UU「屏幕触控 + 虚拟鼠标」，打开后先是一个鼠标球，点开才是按键面板。 */
    private void toggleVirtualMouse() {
        virtualMouse = !virtualMouse;
        if (virtualMouse) {
            // UU 的「屏幕触控 + 虚拟鼠标」仍然是直接点桌面；虚拟鼠标只是叠加的实体键，
            // 不能像旧版那样把整块屏幕切成触控板，否则竖屏下点哪都不准。
            view.setPointerMode(false);
            showMousePanel();
            toast("虚拟鼠标已开启：点右侧鼠标球展开按键");
        } else {
            hideMousePanel();
            view.setPointerMode(pointerMode);
        }
        renderSheet();
    }

    private void showMousePanel() {
        if (mousePanel == null) {
            mousePanel = new VirtualMousePanel(this, view);
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
            int index = Math.min(root.getChildCount(), Math.max(1, root.indexOfChild(view) + 1));
            root.addView(mousePanel, index, lp);
        }
        mousePanel.setExpanded(false);
        mousePanel.setVisibility(View.VISIBLE);
    }

    private void hideMousePanel() {
        if (mousePanel != null) {
            mousePanel.setExpanded(false);
            mousePanel.setVisibility(View.GONE);
        }
    }

    /* ------------------------------------------------------------ 杂项 */

    private View buildToast() {
        toastText = Ui.centered(this, "", 12, RemoteTheme.TEXT, false);
        toastText.setBackground(Ui.round(this, RemoteTheme.TOAST_BG, 12, RemoteTheme.BORDER, 1));
        toastText.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        toastText.setAlpha(0f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(this, 28);
        toastText.setLayoutParams(lp);
        return toastText;
    }

    /**
     * 断线横幅：首帧之后连接断掉时不能再用全屏遮罩，否则用户只看到「画面还在但怎么点都不动」。
     * 横幅常驻在顶部，明确告诉用户正在重连；恢复首帧后自动收起。
     */
    private View buildConnBanner() {
        connBanner = Ui.centered(this, "", 12, RemoteTheme.TEXT, true);
        connBanner.setBackground(Ui.round(this, RemoteTheme.CONN_BANNER_BG, 999, RemoteTheme.BORDER, 1));
        connBanner.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        connBanner.setVisibility(View.GONE);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(this, 18);
        connBanner.setLayoutParams(lp);
        return connBanner;
    }

    private void showConnBanner(String text) {
        if (connBanner == null) return;
        connBanner.setText(text);
        connBanner.setVisibility(View.VISIBLE);
    }

    private void hideConnBanner() {
        if (connBanner != null) connBanner.setVisibility(View.GONE);
    }

    private View buildOverlay() {
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(RemoteTheme.SCRIM);
        ProgressBar bar = new ProgressBar(this);
        bar.setIndeterminateDrawable(getResources().getDrawable(
                android.R.drawable.progress_indeterminate_horizontal));
        bar.getIndeterminateDrawable().setColorFilter(RemoteTheme.PRIMARY,
                android.graphics.PorterDuff.Mode.SRC_IN);
        bar.setIndeterminate(true);
        overlay.addView(bar, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 6)));
        overlayText = Ui.centered(this, "连接中…", 14, RemoteTheme.TEXT, true);
        overlayText.setPadding(0, Ui.dp(this, 14), 0, 0);
        overlay.addView(overlayText);
        TextView hint = Ui.centered(this,
                "轻点=单击 · 长按=右键 · 按住拖动=拖拽 · 双指=滚动/缩放", 11, RemoteTheme.MUTED, false);
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        overlay.addView(hint);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return overlay;
    }

    private void toggleKeys() {
        if (keysShown) { hideKeys(); return; }
        if (chromeShown) hideChrome();
        keysShown = true;
        // 工具栏保持可见：键盘抽屉要能再点一次「键盘」关掉，UU 也是这个行为。
        if (toolbar != null) toolbar.setVisibility(View.VISIBLE);
        if (sessionUi != null) sessionUi.syncKeys(true);
        keysHost.setVisibility(View.VISIBLE);
        keysSheet.setTranslationY(Ui.dp(this, 40));
        keysSheet.setAlpha(0f);
        keysSheet.animate().translationY(0).alpha(1f).setDuration(160).start();
        renderKeys();
        if (keysTab == 0) showKeyboard();
    }

    private void hideKeysNow() {
        keysShown = false;
        if (keysHost != null) keysHost.setVisibility(View.GONE);
        if (toolbar != null) toolbar.setVisibility(View.VISIBLE);
        if (sessionUi != null) sessionUi.syncKeys(false);
    }

    private void hideKeys() {
        if (!keysShown) return;
        keysShown = false;
        if (sessionUi != null) sessionUi.syncKeys(false);
        if (keyboard != null) {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(keyboard.getWindowToken(), 0);
        }
        keysSheet.animate().translationY(Ui.dp(this, 40)).alpha(0f).setDuration(140)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!keysShown && keysHost != null) keysHost.setVisibility(View.GONE);
                        if (!keysShown && toolbar != null) toolbar.setVisibility(View.VISIBLE);
                    }
                }).start();
    }

    private void showKeyboard() {
        keyboard.requestFocus();
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) {
            im.showSoftInput(keyboard, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
            keyboard.postDelayed(new Runnable() {
                @Override public void run() {
                    android.view.inputmethod.InputMethodManager mm =
                            (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (mm != null) mm.showSoftInput(keyboard, android.view.inputmethod.InputMethodManager.SHOW_FORCED);
                }
            }, 120);
        }
    }

    private void rotateScreen() {
        int o = getResources().getConfiguration().orientation;
        if (o == Configuration.ORIENTATION_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            toast("竖屏");
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            toast("横屏");
        }
        hidePanelNow();
    }

    private void pushStream() {
        if (client != null) client.setStream(stream.adaptive, resolveHeight(stream.kbps, stream.height),
                stream.fps, stream.kbps);
    }

    /**
     * 码率决定实际编码分辨率：JPEG 每帧体积随像素数线性增长，1080p 在 8M 档根本压不进去。
     * 8M ≈ 720p、4.5M ≈ 540p、3M 以下 ≈ 360p，和 UU「高清 8M」实际输出一致。
     */
    static int resolveHeight(int kbps, int fallback) {
        if (kbps <= 0) return fallback;
        if (kbps >= 12000) return 1080;
        if (kbps >= 6000) return 720;
        if (kbps >= 2800) return 540;
        return 360;
    }

    private void toast(String s) {
        if (toastText == null) return;
        toastText.setText(I18n.t(this, s));
        toastText.animate().alpha(1f).setDuration(120).start();
        ui.removeCallbacks(hideToast);
        ui.postDelayed(hideToast, 1800);
    }

    private final Runnable hideToast = new Runnable() {
        @Override public void run() { toastText.animate().alpha(0f).setDuration(220).start(); }
    };

    private void showOverlay(String text) {
        overlayText.setText(text);
        overlay.setVisibility(View.VISIBLE);
    }

    private void hideOverlay() { overlay.setVisibility(View.GONE); }

    /* ------------------------------------------------------------ 状态 */

    private final Runnable statusTick = new Runnable() {
        @Override public void run() {
            if (statusText != null && client != null && client.isReady()) {
                statusText.setText(panelStatusText(endpointLabel(), client.rtt()));
            }
            ui.postDelayed(this, 1000);
        }
    };

    private String panelStatusText(String ep, int rtt) {
        if (ep == null) ep = "";
        String base = ep + " · " + (lastW > 0 ? lastW + "×" + lastH + " · " : "")
                + Math.round(lastFps) + " fps";
        return base + " · " + (rtt > 0 ? rtt + " ms" : "测量中…");
    }

    private String endpointLabel() {
        String ep = client == null ? "" : client.currentEndpoint();
        if (ep == null || ep.isEmpty()) {
            ep = target == null ? "" : target.endpoints.get(0).label();
        }
        return ep == null ? "" : ep;
    }

    @Override
    public void onConnecting(final String label) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String ep = endpointLabel();
                String text = (ep.isEmpty() ? label : "正在连接 " + ep + " · " + label);
                if (!firstFrame) showOverlay(text);
            }
        });
    }

    @Override
    public void onReady(final String hostLabel) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                hideConnBanner();
                String clean = Target.sanitizeHost(hostLabel);
                if (!clean.isEmpty()) Prefs.rename(RemoteActivity.this, target.url, clean);
                if (statusText != null) statusText.setText(panelStatusText(endpointLabel(),
                        client == null ? -1 : client.rtt()));
            }
        });
    }

    @Override
    public void onRetry(final String label) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String ep = endpointLabel();
                String text = ep.isEmpty() ? label : label + " · " + ep;
                if (!firstFrame) {
                    showOverlay(text);
                } else {
                    // 已经有画面：不打遮罩，改成顶部常驻横幅，并保留最后一帧。
                    showConnBanner("连接中断 · 正在重连");
                    toast(text);
                }
            }
        });
    }

    @Override
    public void onFatal(final String message) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                showOverlay(message);
                overlayText.setText(message);
                new AlertDialog.Builder(RemoteActivity.this)
                        .setTitle("连接失败")
                        .setMessage(message)
                        .setPositiveButton("返回设备", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) { finish(); }
                        })
                        .setCancelable(false)
                        .show();
            }
        });
    }

    @Override
    public void onStatus(final String host, final int w, final int h, final int fps,
                         final boolean adaptive) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String clean = Target.sanitizeHost(host);
                if (!clean.isEmpty()) Prefs.rename(RemoteActivity.this, target.url, clean);
                lastW = w;
                lastH = h;
                stream = StreamSettings.load(RemoteActivity.this);
                if (page == PAGE_DISPLAY && chromeShown) renderSheet();
            }
        });
    }

    @Override
    public void onFrame(final Bitmap bmp, final int w, final int h) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                view.setFrame(bmp, w, h);
                lastW = w;
                lastH = h;
                hideConnBanner();
                if (!firstFrame) {
                    firstFrame = true;
                    hideOverlay();
                }
            }
        });
    }

    @Override
    public void onStats(final double fps, final int rttMs, final long frames) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                lastFps = fps;
                lastRtt = rttMs;
                if (statusText != null) statusText.setText(panelStatusText(endpointLabel(), rttMs));
            }
        });
    }

    @Override
    public void onToast(String message) { toast(message); }

    /* ------------------------------------------------------------ 输入回调 */

    @Override public void move(float x, float y) {
        if (client != null && !viewOnly) client.pointerMove(x, y);
    }

    @Override public void button(float x, float y, int button, boolean down) {
        if (client == null || viewOnly) return;
        if (down) client.pointer(x, y, button, true);
        else client.pointerUp(x, y, button);
    }

    @Override public void click(float x, float y, int button) {
        if (client == null || viewOnly) return;
        client.pointer(x, y, button, true);
        client.pointerUp(x, y, button);
    }

    @Override public void wheel(int dy) {
        if (client != null && !viewOnly) client.wheel(dy);
    }

    @Override public void haptic() {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /* ------------------------------------------------------------ 生命周期 */

    /* ------------------------------------------------------------ UU 会话壳桥接 */

    RemoteView sessRemoteView() { return view; }

    void sessToast(String s) { toast(s); }

    void sessShowDesktop() {
        comboKey(91, 68);
        toast("已切到 Windows 桌面");
    }

    void sessSwitchWindows() {
        comboKey(91, 9);
        toast("已打开任务视图");
    }

    void sessToggleKeys() { toggleKeys(); }

    void sessHideKeysNow() { if (keysShown) hideKeysNow(); }

    void sessSetPointerMode(boolean on) {
        pointerMode = on;
        view.setPointerMode(virtualMouse ? false : on);
        toast(on ? "鼠标指针模式" : "屏幕触控模式");
    }

    boolean sessPointerMode() { return pointerMode; }

    void sessSetFlatTouch(boolean on) {
        flatTouch = on;
        toast(on ? "已开启平板触控模式" : "已关闭平板触控模式");
    }

    boolean sessFlatTouch() { return flatTouch; }

    void sessApplyVirtualMouse(boolean on) {
        virtualMouse = on;
        view.setPointerMode(on ? false : pointerMode);
        toast(on ? "虚拟鼠标已开启：点按鼠标球展开按键" : "虚拟鼠标已关闭");
    }

    boolean sessVirtualMouse() { return virtualMouse; }

    void sessToggleHostMute() {
        hostMute = !hostMute;
        if (client != null) client.tapKey(173, 0);
        toast(hostMute ? "已开启被控端静音" : "已取消被控端静音");
    }

    boolean sessHostMute() { return hostMute; }

    void sessSetLockOnEnd(boolean on) {
        lockOnEnd = on;
        toast(on ? "远程结束将锁定被控端" : "已关闭退出锁屏");
    }

    boolean sessLockOnEnd() { return lockOnEnd; }

    void sessExit() {
        if (lockOnEnd && client != null) {
            comboKey(91, 76);
            ui.postDelayed(new Runnable() {
                @Override public void run() { finish(); }
            }, 300);
        } else {
            finish();
        }
    }

    void sessRotate() { rotateScreen(); }

    void sessEnterPip() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                enterPictureInPictureMode(new android.app.PictureInPictureParams.Builder()
                        .setAspectRatio(new android.util.Rational(16, 9)).build());
            } catch (Exception e) {
                toast("当前设备不支持小窗模式");
            }
        } else {
            toast("当前设备不支持小窗模式");
        }
    }

    void sessSetScaleMode(int mode) {
        view.setScaleMode(mode);
        toast(mode == 0 ? "画面缩放：适应窗口" : (mode == 1 ? "画面缩放：铺满屏幕" : "画面缩放：原始比例"));
    }

    int sessScaleMode() { return view.scaleMode(); }

    int sessDisplayTab() { return displayTab; }

    void sessSetDisplayTab(int tab) { displayTab = tab; }

    StreamSettings sessStream() { return stream; }

    void sessSaveAndPush() {
        if (stream != null) stream.save(RemoteActivity.this);
        pushStream();
    }

    int sessLastW() { return lastW; }
    int sessLastH() { return lastH; }
    double sessLastFps() { return lastFps; }
    int sessLastRtt() { return lastRtt; }
    boolean sessConnected() { return client != null && client.isReady(); }
    String sessEndpointLabel() { return endpointLabel(); }
    String sessStreamSummary() { return stream == null ? "" : stream.summary(RemoteActivity.this); }
    @Override
    protected void onResume() {
        super.onResume();
        hideSystemBars();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
        // 必须先取 decorView：Activity 还在 onCreate 且尚未 setContentView 时 DecorView 未安装，
        // 直接 getInsetsController() 会 NPE（Android 16 上必现，打开全屏远程即崩溃）。
        View decor = getWindow().getDecorView();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            decor.setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                            | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    public void onBackPressed() {
        // 键盘抽屉在最上层：返回先收起键盘，再交给会话壳（关控制中心/收起工具栏）。
        if (keysHost != null && keysHost.getVisibility() == View.VISIBLE) { hideKeysNow(); return; }
        if (keysShown) { hideKeys(); return; }
        if (sessionUi != null && sessionUi.handleBack()) return;
        if (chromeShown) {
            if (page != PAGE_ROOT) { page = PAGE_ROOT; renderSheet(); }
            else hideChrome();
            return;
        }
        finish();
    }

    @Override
    protected void onStart() {
        super.onStart();
        if (target != null && client == null) {
            firstFrame = false;
            client = new RemoteClient(this, target, this);
            client.start();
        }
    }

    @Override
    protected void onStop() {
        // 退到后台/锁屏立即断开，别让远程画面在后台继续占网速。
        if (client != null) {
            client.stop();
            client = null;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(statusTick);
        if (sessionUi != null) sessionUi.onDestroy();
        if (client != null) client.stop();
        super.onDestroy();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration cfg) {
        super.onPictureInPictureModeChanged(inPip, cfg);
        if (sessionUi != null) sessionUi.setPipMode(inPip);
    }
}
