package chinggu.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ActivityInfo;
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
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 远程画面，结构对齐 Alma 的 ScreenFullView：
 * 画面全屏、无常驻上下栏；顶部一个小把手，点一下/下拉才露出关闭、状态、指针模式、旋转、按键；
 * 左下角常驻一个键盘键；按键收进底部弹出的按键页。轻点画面收起工具条。
 */
public class RemoteActivity extends Activity implements RemoteClient.Listener, RemoteView.Input {

    static final String EXTRA_URL = "url";

    private Target target;
    private RemoteClient client;
    private RemoteView view;
    private EditText keyboard;
    private FrameLayout root;
    private LinearLayout chromeBar, keysSheet;
    private TextView titleText, statusText, pointerBtn, qualityBtn, ctrlBtn, toastText, keyboardBtn;
    private LinearLayout overlay;
    private TextView overlayText;
    private AlertDialog streamDialog;
    private LinearLayout streamPanel;
    private StreamSettings stream;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean ctrlLatch;
    private boolean firstFrame;
    private boolean pointerMode;
    private boolean chromeShown;
    private boolean keysShown;
    private int lastW, lastH;
    private boolean sendingText;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            WindowManager.LayoutParams lp = getWindow().getAttributes();
            lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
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
        stream = StreamSettings.load(this);

        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        view = new RemoteView(this);
        view.setInput(this);
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, android.view.MotionEvent e) {
                if (e.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                    hideChrome();
                    hideKeys();
                }
                return false;
            }
        });
        root.addView(view, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        keyboard = buildKeyboard();
        FrameLayout.LayoutParams klp = new FrameLayout.LayoutParams(1, 1);
        klp.gravity = Gravity.BOTTOM;
        root.addView(keyboard, klp);

        root.addView(buildHandle());
        root.addView(buildChrome());
        root.addView(buildKeyboardButton());
        root.addView(buildKeysSheet());
        root.addView(buildToast());
        root.addView(buildOverlay());

        setContentView(root);

        client = new RemoteClient(this, target, this);
        client.start();
    }

    /* ------------------------------------------------------------ 界面构建 */

    private EditText buildKeyboard() {
        EditText e = new EditText(this);
        e.setBackground(null);
        e.setTextColor(Color.TRANSPARENT);
        e.setCursorVisible(false);
        e.setAlpha(0f);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (sendingText) return;
                String text = s.toString();
                if (text.isEmpty()) return;
                sendingText = true;
                try {
                    int start = 0;
                    for (int i = 0; i < text.length(); i++) {
                        char ch = text.charAt(i);
                        if (ch == '\n') {
                            if (i > start && client != null) client.text(text.substring(start, i));
                            if (client != null) client.tapKey(13, takeMods());
                            start = i + 1;
                        }
                    }
                    if (start < text.length() && client != null) client.text(text.substring(start));
                } finally {
                    keyboard.setText("");
                    sendingText = false;
                }
            }
        });
        e.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (client == null) return false;
                if (event.getAction() != KeyEvent.ACTION_DOWN) return true;
                switch (keyCode) {
                    case KeyEvent.KEYCODE_DEL: client.tapKey(8, takeMods()); return true;
                    case KeyEvent.KEYCODE_ENTER: client.tapKey(13, takeMods()); return true;
                    case KeyEvent.KEYCODE_ESCAPE: client.tapKey(27, takeMods()); return true;
                    case KeyEvent.KEYCODE_TAB: client.tapKey(9, takeMods()); return true;
                    case KeyEvent.KEYCODE_DPAD_LEFT: client.tapKey(37, takeMods()); return true;
                    case KeyEvent.KEYCODE_DPAD_UP: client.tapKey(38, takeMods()); return true;
                    case KeyEvent.KEYCODE_DPAD_RIGHT: client.tapKey(39, takeMods()); return true;
                    case KeyEvent.KEYCODE_DPAD_DOWN: client.tapKey(40, takeMods()); return true;
                    default: return false;
                }
            }
        });
        return e;
    }

    /** 顶部小把手：Alma 的屏幕页平时只留这一小条，点一下才下来工具条。 */
    private View buildHandle() {
        FrameLayout tap = new FrameLayout(this);
        tap.setBackground(Ui.round(this, 0x66000000, 12, 0x33FFFFFF, 0.6f));
        View pill = new View(this);
        pill.setBackground(Ui.pill(this, 0xCCFFFFFF, 0));
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                Ui.dp(this, 34), Ui.dp(this, 4), Gravity.CENTER);
        tap.addView(pill, plp);
        tap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleChrome(); }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(this, 64), Ui.dp(this, 22));
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(this, 8);
        tap.setLayoutParams(lp);
        return tap;
    }

    private View buildChrome() {
        chromeBar = new LinearLayout(this);
        chromeBar.setOrientation(LinearLayout.HORIZONTAL);
        chromeBar.setGravity(Gravity.CENTER_VERTICAL);
        chromeBar.setBackground(Ui.round(this, 0xF014161B, 16, 0x2FFFFFFF, 0.8f));
        chromeBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        chromeBar.setAlpha(0f);
        chromeBar.setTranslationY(-Ui.dp(this, 18));
        chromeBar.setVisibility(View.GONE);

        TextView close = Ui.centered(this, "✕", 14, Ui.TEXT, false);
        close.setBackground(Ui.circle(this, 0x22FFFFFF, 0));
        close.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        chromeBar.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 6), 0);
        titleText = Ui.text(this, target.display, 13.5f, Ui.TEXT, true);
        titleText.setSingleLine(true);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        statusText = Ui.text(this, "连接中…", 10.5f, Ui.MUTED, false);
        statusText.setSingleLine(true);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        statusText.setPadding(0, Ui.dp(this, 2), 0, 0);
        mid.addView(titleText);
        mid.addView(statusText);
        chromeBar.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        pointerBtn = barButton("指针", Ui.TEXT);
        pointerBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pointerMode = !pointerMode;
                view.setPointerMode(pointerMode);
                pointerBtn.setText(pointerMode ? "指针" : "触摸");
                pointerBtn.setTextColor(pointerMode ? Ui.ACCENT : Ui.TEXT);
                toast(pointerMode ? "指针模式：滑动移动光标，轻点=单击" : "触摸模式：点哪里点哪里");
            }
        });
        chromeBar.addView(pointerBtn, barParams());

        final TextView scale = barButton("适应", Ui.TEXT);
        scale.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int m = (view.scaleMode() + 1) % 3;
                view.setScaleMode(m);
                scale.setText(m == 0 ? "适应" : (m == 1 ? "铺满" : "1:1"));
                scale.setTextColor(m == 0 ? Ui.TEXT : Ui.ACCENT);
                toast(m == 0 ? "适应：整块桌面可见" : (m == 1 ? "铺满：裁掉上下/左右黑边" : "1:1：按原始像素显示"));
            }
        });
        chromeBar.addView(scale, barParams());

        TextView rotate = barButton("旋转", Ui.TEXT);
        rotate.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { rotateScreen(); }
        });
        chromeBar.addView(rotate, barParams());

        TextView keys = barButton("按键", Ui.TEXT);
        keys.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleKeys(); }
        });
        chromeBar.addView(keys, barParams());

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP;
        lp.leftMargin = Ui.dp(this, 10);
        lp.rightMargin = Ui.dp(this, 10);
        lp.topMargin = Ui.dp(this, 38);
        chromeBar.setLayoutParams(lp);
        return chromeBar;
    }

    private TextView barButton(String text, int color) {
        TextView t = Ui.centered(this, text, 12, color, false);
        t.setBackground(Ui.round(this, 0x22FFFFFF, 10, 0, 0));
        t.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        return t;
    }

    private LinearLayout.LayoutParams barParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 34));
        lp.rightMargin = Ui.dp(this, 6);
        return lp;
    }

    /** 左下角常驻键盘键（Alma 同位置）。 */
    private View buildKeyboardButton() {
        keyboardBtn = Ui.centered(this, "⌨", 19, Ui.TEXT, false);
        keyboardBtn.setBackground(Ui.circle(this, 0x9914161B, 0x33FFFFFF));
        keyboardBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showKeyboard(); }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(this, 48), Ui.dp(this, 48));
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.leftMargin = Ui.dp(this, 16);
        lp.bottomMargin = Ui.dp(this, 20);
        keyboardBtn.setLayoutParams(lp);
        return keyboardBtn;
    }

    /** 底部按键页：Esc/Tab/Enter/Ctrl/Alt/方向键/画质/断开。 */
    private View buildKeysSheet() {
        keysSheet = new LinearLayout(this);
        keysSheet.setOrientation(LinearLayout.VERTICAL);
        keysSheet.setBackground(Ui.round(this, 0xF514161B, 20, 0x2FFFFFFF, 0.8f));
        keysSheet.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 14));
        keysSheet.setVisibility(View.GONE);
        keysSheet.setTranslationY(Ui.dp(this, 220));

        LinearLayout row1 = new LinearLayout(this);
        row1.setOrientation(LinearLayout.HORIZONTAL);
        row1.setGravity(Gravity.CENTER_VERTICAL);
        row1.addView(key("Esc", 27), keyParams());
        row1.addView(key("Tab", 9), keyParams());
        row1.addView(key("⏎", 13), keyParams());

        ctrlBtn = Ui.centered(this, "Ctrl", 12, Ui.TEXT, false);
        ctrlBtn.setBackground(Ui.round(this, 0x22FFFFFF, 10, 0, 0));
        ctrlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ctrlLatch = !ctrlLatch;
                ctrlBtn.setBackground(Ui.round(RemoteActivity.this,
                        ctrlLatch ? 0xFF2F5D8C : 0x22FFFFFF, 10, 0, 0));
                if (ctrlLatch) toast("Ctrl 已锁定：下一次按键会带上 Ctrl");
            }
        });
        row1.addView(ctrlBtn, keyParams());
        row1.addView(key("Alt", 18), keyParams());
        row1.addView(key("←", 37), keyParams());
        row1.addView(key("↑", 38), keyParams());
        row1.addView(key("↓", 40), keyParams());
        row1.addView(key("→", 39), keyParams());
        keysSheet.addView(row1);

        LinearLayout row2 = new LinearLayout(this);
        row2.setOrientation(LinearLayout.HORIZONTAL);
        row2.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams r2lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        r2lp.topMargin = Ui.dp(this, 8);
        keysSheet.addView(row2, r2lp);

        qualityBtn = Ui.centered(this, "画面·" + stream.badge(), 12, Ui.TEXT, false);
        qualityBtn.setBackground(Ui.round(this, 0x22FFFFFF, 10, 0, 0));
        qualityBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                showStreamDialog();
            }
        });
        row2.addView(qualityBtn, keyParams());

        TextView disconnect = Ui.centered(this, "断开", 12, Ui.DANGER, false);
        disconnect.setBackground(Ui.round(this, 0x22FFFFFF, 10, 0, 0));
        disconnect.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        row2.addView(disconnect, keyParams());

        TextView more = Ui.centered(this, "收起", 12, Ui.MUTED, false);
        more.setBackground(Ui.round(this, 0x11FFFFFF, 10, 0, 0));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { hideKeys(); }
        });
        row2.addView(more, keyParams());

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.BOTTOM;
        lp.leftMargin = Ui.dp(this, 10);
        lp.rightMargin = Ui.dp(this, 10);
        lp.bottomMargin = Ui.dp(this, 10);
        keysSheet.setLayoutParams(lp);
        return keysSheet;
    }

    private TextView key(final String label, final int code) {
        TextView b = Ui.centered(this, label, 12, Ui.TEXT, false);
        b.setBackground(Ui.round(this, 0x22FFFFFF, 10, 0, 0));
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (client != null) client.tapKey(code, takeMods());
            }
        });
        return b;
    }

    /** 协议里 mods 的 bit1 是 Ctrl；锁定只对下一次按键生效。 */
    private int takeMods() {
        int m = ctrlLatch ? 2 : 0;
        if (ctrlLatch) {
            ctrlLatch = false;
            if (ctrlBtn != null) ctrlBtn.setBackground(Ui.round(this, 0x22FFFFFF, 10, 0, 0));
        }
        return m;
    }

    private LinearLayout.LayoutParams keyParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1f);
        lp.rightMargin = Ui.dp(this, 5);
        return lp;
    }

    private View buildToast() {
        toastText = Ui.centered(this, "", 12, Ui.TEXT, false);
        toastText.setBackground(Ui.round(this, 0xF020242D, 12, Ui.STROKE, 1));
        toastText.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 8));
        toastText.setAlpha(0f);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = Ui.dp(this, 70);
        toastText.setLayoutParams(lp);
        return toastText;
    }

    private View buildOverlay() {
        overlay = new LinearLayout(this);
        overlay.setOrientation(LinearLayout.VERTICAL);
        overlay.setGravity(Gravity.CENTER);
        overlay.setBackgroundColor(0xCC000000);

        ProgressBar bar = new ProgressBar(this);
        bar.setIndeterminateDrawable(getResources().getDrawable(android.R.drawable.progress_indeterminate_horizontal));
        bar.getIndeterminateDrawable().setColorFilter(Ui.ACCENT, android.graphics.PorterDuff.Mode.SRC_IN);
        bar.setIndeterminate(true);
        overlay.addView(bar, new LinearLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 6)));

        overlayText = Ui.centered(this, "连接中…", 14, Ui.TEXT, true);
        overlayText.setPadding(0, Ui.dp(this, 14), 0, 0);
        overlay.addView(overlayText);

        TextView hint = Ui.centered(this,
                "轻点=单击 · 长按=右键 · 按住拖动=拖拽 · 双指=滚动/缩放", 11, Ui.MUTED, false);
        hint.setPadding(0, Ui.dp(this, 8), 0, 0);
        overlay.addView(hint);

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        overlay.setLayoutParams(lp);
        return overlay;
    }

    private void toggleChrome() {
        if (chromeShown) { hideChrome(); return; }
        hideKeys();
        chromeShown = true;
        chromeBar.setVisibility(View.VISIBLE);
        chromeBar.animate().alpha(1f).translationY(0).setDuration(160).start();
        ui.removeCallbacks(hideChromeRunnable);
        ui.postDelayed(hideChromeRunnable, 4000);
    }

    private void hideChrome() {
        if (!chromeShown) return;
        chromeShown = false;
        ui.removeCallbacks(hideChromeRunnable);
        chromeBar.animate().alpha(0f).translationY(-Ui.dp(this, 18)).setDuration(150)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!chromeShown) chromeBar.setVisibility(View.GONE);
                    }
                }).start();
    }

    private final Runnable hideChromeRunnable = new Runnable() {
        @Override public void run() { hideChrome(); }
    };

    private void toggleKeys() {
        if (keysShown) { hideKeys(); return; }
        hideChrome();
        keysShown = true;
        keysSheet.setVisibility(View.VISIBLE);
        keysSheet.animate().translationY(0).setDuration(180).start();
        keyboardBtn.setVisibility(View.GONE);
    }

    private void hideKeys() {
        if (!keysShown) return;
        keysShown = false;
        keysSheet.animate().translationY(Ui.dp(this, 220)).setDuration(160)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!keysShown) keysSheet.setVisibility(View.GONE);
                    }
                }).start();
        keyboardBtn.setVisibility(View.VISIBLE);
    }

    private void rotateScreen() {
        int o = getResources().getConfiguration().orientation;
        if (o == android.content.res.Configuration.ORIENTATION_LANDSCAPE) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_PORTRAIT);
            toast("竖屏");
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE);
            toast("横屏");
        }
    }

    /* ------------------------------------------------------------ 画面参数（手机侧自主配置） */

    private void showStreamDialog() {
        if (streamDialog != null && streamDialog.isShowing()) return;
        streamPanel = new LinearLayout(this);
        streamPanel.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 20);
        streamPanel.setPadding(pad, Ui.dp(this, 10), pad, Ui.dp(this, 6));
        fillStreamPanel();
        ScrollView scroll = new ScrollView(this);
        scroll.addView(streamPanel);
        streamDialog = new AlertDialog.Builder(this)
                .setTitle("画面参数（手机侧设置）")
                .setView(scroll)
                .setPositiveButton("完成", null)
                .create();
        streamDialog.show();
    }

    private void fillStreamPanel() {
        if (streamPanel == null || stream == null) return;
        streamPanel.removeAllViews();

        streamPanel.addView(sectionLabel("模式"));
        final String[] modes = {"自适应（默认）", "固定"};
        streamPanel.addView(buttonRow(modes, stream.adaptive ? 0 : 1, new int[]{0, 1}, new Runnable() {
            @Override public void run() {
                if (stream == null) return;
                stream.adaptive = (lastStreamChoice == 0);
                if (stream.adaptive) stream.ladderIndex = StreamSettings.nearestLadder(stream.height, stream.fps);
                applyStreamChange();
            }
        }));

        streamPanel.addView(sectionLabel("分辨率（16:9）"));
        String[] res = new String[StreamSettings.HEIGHT_LABELS.length];
        int curRes = 0;
        for (int i = 0; i < StreamSettings.HEIGHT_OPTIONS.length; i++) {
            res[i] = StreamSettings.HEIGHT_LABELS[i] + "  " + (StreamSettings.HEIGHT_OPTIONS[i] * 16 / 9)
                    + "×" + StreamSettings.HEIGHT_OPTIONS[i];
            if (StreamSettings.HEIGHT_OPTIONS[i] == stream.height) curRes = i;
        }
        streamPanel.addView(buttonRow(res, stream.adaptive ? -1 : curRes, new int[]{0, 1, 2, 3}, new Runnable() {
            @Override public void run() {
                if (stream == null) return;
                stream.adaptive = false;
                stream.height = StreamSettings.HEIGHT_OPTIONS[Math.max(0, Math.min(3, lastStreamChoice))];
                applyStreamChange();
            }
        }));

        streamPanel.addView(sectionLabel("帧率"));
        String[] fps = new String[StreamSettings.FPS_OPTIONS.length];
        int curFps = 0;
        for (int i = 0; i < StreamSettings.FPS_OPTIONS.length; i++) {
            fps[i] = StreamSettings.FPS_OPTIONS[i] + " fps";
            if (StreamSettings.FPS_OPTIONS[i] == stream.fps) curFps = i;
        }
        streamPanel.addView(buttonRow(fps, stream.adaptive ? -1 : curFps, new int[]{0, 1, 2, 3}, new Runnable() {
            @Override public void run() {
                if (stream == null) return;
                stream.adaptive = false;
                stream.fps = StreamSettings.FPS_OPTIONS[Math.max(0, Math.min(3, lastStreamChoice))];
                applyStreamChange();
            }
        }));

        TextView info = Ui.text(this,
                "当前：" + stream.summary() + "\n\n"
                        + "自适应：由手机根据实测帧率与延迟自动升降档（默认）。\n"
                        + "固定：始终使用所选分辨率与帧率。\n"
                        + "画面参数只由手机侧配置并下发给电脑，电脑端不设画质档位。",
                12f, Ui.MUTED, false);
        info.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
        info.setLineSpacing(Ui.dp(this, 3), 1f);
        streamPanel.addView(info);
    }

    private int lastStreamChoice = 0;

    private TextView sectionLabel(String text) {
        TextView t = Ui.text(this, text, 12f, Ui.MUTED, true);
        t.setPadding(Ui.dp(this, 2), Ui.dp(this, 14), 0, Ui.dp(this, 8));
        return t;
    }

    /** 一行等宽选项按钮：点击后把索引写进 lastStreamChoice 再回调。 */
    private LinearLayout buttonRow(String[] labels, int selected, final int[] values, final Runnable onPick) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < labels.length; i++) {
            final int val = values[i];
            boolean sel = selected == i;
            TextView chip = Ui.centered(this, labels[i], labels.length > 2 ? 11f : 12.5f, sel ? Ui.ON_ACCENT : Ui.TEXT, sel);
            chip.setBackground(Ui.round(this, sel ? Ui.ACCENT : 0x22FFFFFF, 10, 0, 0));
            chip.setPadding(Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9));
            chip.setSingleLine(true);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    lastStreamChoice = val;
                    onPick.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            lp.rightMargin = i == labels.length - 1 ? 0 : Ui.dp(this, 6);
            row.addView(chip, lp);
        }
        return row;
    }

    private void applyStreamChange() {
        if (stream == null) return;
        stream.save(this);
        if (client != null) client.setStream(stream.adaptive, stream.height, stream.fps);
        stream = StreamSettings.load(this);
        if (qualityBtn != null) qualityBtn.setText("画面·" + stream.badge());
        fillStreamPanel();
        toast("画面：" + stream.summary());
    }

    private void showKeyboard() {
        hideChrome();
        hideKeys();
        keyboard.setAlpha(0f);
        keyboard.requestFocus();
        android.view.inputmethod.InputMethodManager im =
                (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.showSoftInput(keyboard, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
    }

    private void toast(String s) {
        if (toastText == null) return;
        toastText.setText(s);
        toastText.animate().alpha(1f).setDuration(120).start();
        ui.removeCallbacks(hideToast);
        ui.postDelayed(hideToast, 1800);
    }

    private final Runnable hideToast = new Runnable() {
        @Override public void run() {
            toastText.animate().alpha(0f).setDuration(220).start();
        }
    };

    private void showOverlay(String text) {
        overlayText.setText(text);
        overlay.setVisibility(View.VISIBLE);
    }

    private void hideOverlay() {
        overlay.setVisibility(View.GONE);
    }

    /* ------------------------------------------------------------ RemoteClient.Listener */

    @Override
    public void onConnecting(final String label) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                statusText.setText(label);
                if (!firstFrame) showOverlay(label);
            }
        });
    }

    @Override
    public void onReady(final String hostLabel) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (hostLabel != null && !hostLabel.isEmpty()) titleText.setText(hostLabel);
                statusText.setText("🔒 已加密 · 等待画面…");
                Prefs.rename(RemoteActivity.this, target.url, hostLabel);
            }
        });
    }

    @Override
    public void onRetry(final String label) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                statusText.setText(label);
                if (!firstFrame) showOverlay(label);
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
    public void onStatus(final String host, final int w, final int h, final int fps, final boolean adaptive) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (host != null && !host.isEmpty()) {
                    titleText.setText(host);
                    Prefs.rename(RemoteActivity.this, target.url, host);
                }
                // 电脑回显的是手机侧下发的参数（可能已被自适应升降档）；同步回本地显示。
                stream = StreamSettings.load(RemoteActivity.this);
                if (qualityBtn != null) qualityBtn.setText("画面·" + stream.badge());
                if (streamDialog != null && streamDialog.isShowing()) fillStreamPanel();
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
                if (!firstFrame) {
                    firstFrame = true;
                    hideOverlay();
                    statusText.setText("🔒 " + w + "×" + h);
                }
            }
        });
    }

    @Override
    public void onStats(final double fps, final int rttMs, final long frames) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                int w = lastW, h = lastH;
                String res = (w > 0 && h > 0) ? (w + "×" + h) : "";
                statusText.setText("🔒 " + (res.isEmpty() ? "" : res + " · ")
                        + Math.round(fps) + " fps · " + (rttMs > 0 ? rttMs + " ms" : "—"));
            }
        });
    }

    @Override
    public void onToast(String message) {
        toast(message);
    }

    /* ------------------------------------------------------------ RemoteView.Input */

    @Override
    public void move(float x, float y) {
        if (client != null) client.pointerMove(x, y);
    }

    @Override
    public void button(float x, float y, int button, boolean down) {
        if (client == null) return;
        if (down) client.pointer(x, y, button, true);
        else client.pointerUp(x, y, button);
    }

    @Override
    public void click(float x, float y, int button) {
        if (client == null) return;
        client.pointer(x, y, button, true);
        client.pointerUp(x, y, button);
    }

    @Override
    public void wheel(int dy) {
        if (client != null) client.wheel(dy);
    }

    @Override
    public void haptic() {
        view.performHapticFeedback(android.view.HapticFeedbackConstants.KEYBOARD_TAP);
    }

    /* ------------------------------------------------------------ 生命周期 */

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
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.statusBars() | WindowInsets.Type.navigationBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            View decor = getWindow().getDecorView();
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
        finish();
    }

    @Override
    protected void onDestroy() {
        if (client != null) client.stop();
        super.onDestroy();
    }
}
