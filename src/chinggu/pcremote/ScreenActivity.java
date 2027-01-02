package chinggu.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.pm.ActivityInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 远程会话 Activity（整体重写版）。
 *
 * 这里只做生命周期、连接和输入互斥调度：
 *  - ScreenSurfaceView：画面视口 + 参考 手势状态机（触控/指针模式、300ms 长按、双指右键/滚轮/缩放）；
 *  - ScreenOverlay：悬浮球、工具条、控制中心、虚拟鼠标球与指针按键面板；
 *  - ScreenKeyboardController：输入法/快捷键/电脑键盘抽屉；
 *  - RemoteClient：网络连接与 JSON 输入协议。
 * 不再保留旧自研 toolHost / sheetHost / keysHost / 。
 */
public class ScreenActivity extends BaseActivity implements RemoteClient.Listener, ScreenSurfaceView.Session {
    static final String EXTRA_URL = "url";

    private Target target;
    private RemoteClient client;
    private ScreenSurfaceView view;
    private ScreenOverlay sessionUi;
    private ScreenKeyboardController keyboardPane;
    private FrameLayout root;
    private LinearLayout overlay;
    private TextView overlayText;
    private TextView toastText;
    private TextView connBanner;
    private SessionStreamSettings stream;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean firstFrame;
    private boolean pointerMode;
    private boolean flatTouch;
    private boolean virtualMouse;
    private boolean lockOnEnd;
    private boolean hostMute;
    private boolean landscape;
    private boolean viewOnly;
    private int displayTab;
    private int lastW, lastH;
    private double lastFps;
    private int lastRtt = -1;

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

        String url = getIntent().getStringExtra(EXTRA_URL);
        target = Target.parse(url);
        if (target == null) {
            Toast.makeText(this, "配对链接无效", Toast.LENGTH_LONG).show();
            finish();
            return;
        }
        Prefs.remember(this, target, null);
        stream = SessionStreamSettings.load(this);
        boolean presetKbps = stream.kbps == 0 || stream.kbps == 8000
                || stream.kbps == 14000 || stream.kbps == 30000;
        displayTab = stream.adaptive || presetKbps ? 0 : 1;
        landscape = getResources().getConfiguration().orientation
                == Configuration.ORIENTATION_LANDSCAPE;

        root = new FrameLayout(this);
        root.setBackgroundColor(RemoteTheme.CANVAS);

        view = new ScreenSurfaceView(this, this);
        view.setPointerMode(pointerMode);
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        sessionUi = new ScreenOverlay(this, view);
        root.addView(sessionUi.root(), fill());

        keyboardPane = new ScreenKeyboardController(this, new ScreenKeyboardController.Host() {
            @Override public void kbText(String s) {
                if (client != null && !viewOnly) client.text(s);
            }
            @Override public void kbTap(int vk) {
                if (client != null && !viewOnly) client.tapKey(vk, 0);
            }
            @Override public void kbKey(int vk, boolean down) {
                if (client != null && !viewOnly) client.key(vk, 0, down);
            }
            @Override public void kbShortcut(int[] codes, String combo) {
                if (client == null || viewOnly || codes == null || codes.length == 0) return;
                for (int i = 0; i < codes.length - 1; i++) client.key(codes[i], 0, true);
                client.tapKey(codes[codes.length - 1], 0);
                for (int i = codes.length - 2; i >= 0; i--) client.key(codes[i], 0, false);
                toast("已发送 " + combo);
            }
            @Override public void kbVisibility(boolean shown) {
                sessionUi.syncKeys(shown);
                if (!shown) hideSystemBars();
            }
            @Override public void kbToast(String s) { toast(s); }
        });
        root.addView(keyboardPane.root(), fill());

        root.addView(buildToast());
        root.addView(buildConnBanner());
        root.addView(buildOverlay());
        setContentView(root);
        hideSystemBars();

        client = new RemoteClient(this, target, this);
        client.start();
    }

    private FrameLayout.LayoutParams fill() {
        return new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
    }

    @Override
    public void onConfigurationChanged(Configuration cfg) {
        super.onConfigurationChanged(cfg);
        boolean land = cfg.orientation == Configuration.ORIENTATION_LANDSCAPE;
        landscape = land;
        if (sessionUi != null) sessionUi.onOrientationChanged();
        if (keyboardPane != null) keyboardPane.setOrientation(land);
        hideSystemBars();
    }

    /* ------------------------------------------------------------ 状态提示层 */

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
                "轻点=单击 · 长按/拖动=左键拖拽 · 双指轻点=右键 · 双指滑动=滚轮 · 捏合=缩放",
                11, RemoteTheme.MUTED, false);
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        overlay.addView(hint);
        overlay.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return overlay;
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

    private void showConnBanner(String text) {
        if (connBanner == null) return;
        connBanner.setText(text);
        connBanner.setVisibility(View.VISIBLE);
    }

    private void hideConnBanner() {
        if (connBanner != null) connBanner.setVisibility(View.GONE);
    }

    private void showOverlay(String text) {
        overlayText.setText(text);
        overlay.setVisibility(View.VISIBLE);
    }

    private void hideOverlay() { overlay.setVisibility(View.GONE); }

    /* ------------------------------------------------------------ 网络回调 */

    @Override
    public void onConnecting(final String label) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String ep = endpointLabel();
                if (!firstFrame) showOverlay(ep.isEmpty() ? label : "正在连接 " + ep + " · " + label);
            }
        });
    }

    @Override
    public void onReady(final String hostLabel) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                hideConnBanner();
                String clean = Target.sanitizeHost(hostLabel);
                if (!clean.isEmpty()) Prefs.rename(ScreenActivity.this, target.url, clean);
            }
        });
    }

    @Override
    public void onRetry(final String label) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String ep = endpointLabel();
                String text = ep.isEmpty() ? label : label + " · " + ep;
                if (!firstFrame) showOverlay(text);
                else {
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
                new AlertDialog.Builder(ScreenActivity.this)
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
                if (!clean.isEmpty()) Prefs.rename(ScreenActivity.this, target.url, clean);
                lastW = w;
                lastH = h;
                stream = SessionStreamSettings.load(ScreenActivity.this);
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
        lastFps = fps;
        lastRtt = rttMs;
    }

    @Override
    public void onToast(final String message) {
        runOnUiThread(new Runnable() {
            @Override public void run() { toast(message); }
        });
    }

    /* ------------------------------------------------------------ ScreenSurfaceView 输入回调 */

    @Override public void moveAbs(float nx, float ny) {
        if (client != null && !viewOnly) client.pointerMove(nx, ny);
    }

    @Override public void button(float nx, float ny, int button, boolean down) {
        if (client == null || viewOnly) return;
        if (down) client.pointer(nx, ny, button, true);
        else client.pointerUp(nx, ny, button);
    }

    @Override public void wheel(int dy) {
        if (client != null && !viewOnly) client.wheel(dy);
    }

    @Override public void haptic() {
        if (view != null) {
            view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
        }
    }

    @Override public void onVideoTouched() {
        if (keyboardPane != null && keyboardPane.isShown()) keyboardPane.hide();
        if (sessionUi != null) sessionUi.onVideoTouched();
    }

    /* ------------------------------------------------------------ ScreenOverlay 桥接 */

    void sessToast(String s) { toast(s); }

    void sessShowDesktop() {
        comboKey(91, 68);
        toast("已切到 Windows 桌面");
    }

    void sessSwitchWindows() {
        comboKey(91, 9);
        toast("已打开任务视图");
    }

    void sessToggleKeys() {
        if (keyboardPane == null) return;
        if (keyboardPane.isShown()) keyboardPane.hide();
        else keyboardPane.show();
    }

    void sessHideKeysNow() {
        if (keyboardPane != null) keyboardPane.hideNow();
    }

    void sessSetPointerMode(boolean on) {
        pointerMode = on;
        if (on) {
            virtualMouse = false;
            view.setVirtualMouseActive(false);
        }
        view.setPointerMode(on);
        toast(on ? "鼠标指针模式：单指绝对移动光标，轻点单击，长按拖拽" : "屏幕触控模式");
    }

    boolean sessPointerMode() { return pointerMode; }

    void sessSetFlatTouch(boolean on) {
        flatTouch = on;
        toast(on ? "平板触控模式已开启" : "平板触控模式已关闭");
    }

    boolean sessFlatTouch() { return flatTouch; }

    void sessApplyVirtualMouse(boolean on) {
        virtualMouse = on;
        if (on) {
            pointerMode = false;
            view.setPointerMode(false);
        }
        view.setVirtualMouseActive(on);
        toast(on ? "虚拟鼠标已开启：点击鼠标球展开按键，拖动左上鼠标图标移动光标" : "虚拟鼠标已关闭");
    }

    boolean sessVirtualMouse() { return virtualMouse; }

    void sessButtonAtCursor(int button, boolean down) {
        if (view != null) view.sendButtonAtCursor(button, down);
    }

    void sessWheel(int dy) {
        if (view != null) view.sendWheel(dy);
    }

    void sessToggleHostMute() {
        hostMute = !hostMute;
        if (client != null) client.tapKey(173, 0);
        toast(hostMute ? "已切换被控端系统静音" : "已切换被控端系统静音");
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

    void sessRotate() {
        int o = getResources().getConfiguration().orientation;
        if (o == Configuration.ORIENTATION_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            toast("竖屏");
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            toast("横屏");
        }
    }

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

    SessionStreamSettings sessStream() { return stream; }

    void sessSaveAndPush() {
        if (stream != null) stream.save(ScreenActivity.this);
        pushStream();
    }

    private void pushStream() {
        if (client != null) client.setStream(stream.adaptive,
                resolveHeight(stream.kbps, stream.height), stream.fps, stream.kbps);
    }

    static int resolveHeight(int kbps, int fallback) {
        if (kbps <= 0) return fallback;
        if (kbps >= 12000) return 1080;
        if (kbps >= 6000) return 720;
        if (kbps >= 2800) return 540;
        return 360;
    }

    int sessLastW() { return lastW; }
    int sessLastH() { return lastH; }
    double sessLastFps() { return lastFps; }
    int sessLastRtt() { return lastRtt; }
    boolean sessConnected() { return client != null && client.isReady(); }
    String sessEndpointLabel() { return endpointLabel(); }
    String sessStreamSummary() { return stream == null ? "" : stream.summary(ScreenActivity.this); }

    private String endpointLabel() {
        String ep = client == null ? "" : client.currentEndpoint();
        if (ep == null || ep.isEmpty()) {
            ep = target == null ? "" : target.endpoints.get(0).label();
        }
        return ep == null ? "" : ep;
    }

    private void comboKey(final int mod, final int code) {
        if (client == null) return;
        client.key(mod, 0, true);
        client.key(code, 0, true);
        client.key(code, 0, false);
        client.key(mod, 0, false);
    }

    /* ------------------------------------------------------------ 生命周期 */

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
    protected void onResume() {
        super.onResume();
        hideSystemBars();
    }

    @Override
    protected void onStop() {
        if (client != null) {
            client.stop();
            client = null;
        }
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (sessionUi != null) sessionUi.onDestroy();
        if (client != null) client.stop();
        super.onDestroy();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @SuppressWarnings("deprecation")
    private void hideSystemBars() {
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
        if (keyboardPane != null && keyboardPane.isShown()) {
            keyboardPane.hide();
            return;
        }
        if (sessionUi != null && sessionUi.handleBack()) return;
        finish();
    }

    @Override
    public void onPictureInPictureModeChanged(boolean inPip, Configuration cfg) {
        super.onPictureInPictureModeChanged(inPip, cfg);
        if (sessionUi != null && !inPip) {
            sessionUi.setPipMode(false);
            hideSystemBars();
        } else if (sessionUi != null) {
            sessionUi.setPipMode(true);
        }
    }
}
