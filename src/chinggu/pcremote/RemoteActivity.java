package chinggu.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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
import android.view.Window;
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
import android.widget.TextView;
import android.widget.Toast;

/**
 * 远程画面，结构对齐 Alma 的 ScreenFullView：
 * 画面全屏、无常驻上下栏；顶部一个小把手，点一下/下拉才露出关闭、状态、指针模式、旋转、按键；
 * 左下角常驻一个键盘键；按键收进底部弹出的按键页。轻点画面收起工具条。
 */
public class RemoteActivity extends BaseActivity implements RemoteClient.Listener, RemoteView.Input {

    static final String EXTRA_URL = "url";

    private Target target;
    private RemoteClient client;
    private RemoteView view;
    private EditText keyboard;
    private FrameLayout root;
    private LinearLayout chromeBar, keysSheet, actionsRow;
    private TextView titleText, statusText, pointerBtn, qualityBtn, ctrlBtn, toastText;
    private View keyboardBtn;
    private LinearLayout overlay;
    private TextView overlayText;
    private Dialog streamDialog;
    private LinearLayout streamPanel;
    private StreamSettings stream;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean ctrlLatch;
    private boolean firstFrame;
    private boolean pointerMode;
    private boolean chromeShown;
    private boolean keysShown;
    private boolean actionsShown;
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
        // 捕获系统输入法的真实提交事件（commitText / 删除 / 回车键），不依赖 EditText 文本回填，
        // 避免输入法组词时 setText("") 打断输入导致“键盘点不动”。
        EditText e = new EditText(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
                InputConnection base = super.onCreateInputConnection(outAttrs);
                if (base == null) return null;
                return new InputConnectionWrapper(base, true) {
                    @Override public boolean commitText(CharSequence text, int newCursorPosition) {
                        sendCommittedText(text);
                        return true;
                    }
                    @Override public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                        if (client != null) {
                            for (int i = 0; i < Math.max(beforeLength, afterLength); i++) client.tapKey(8, takeMods());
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
        e.setBackground(null);
        e.setTextColor(Color.TRANSPARENT);
        e.setCursorVisible(false);
        e.setAlpha(0.01f);
        e.setFocusable(true);
        e.setFocusableInTouchMode(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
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
                client.tapKey(13, takeMods());
                start = i + 1;
            }
        }
        if (start < s.length()) client.text(s.substring(start));
    }

    private boolean handleRemoteKey(int keyCode) {
        if (client == null) return false;
        switch (keyCode) {
            case KeyEvent.KEYCODE_DEL: client.tapKey(8, takeMods()); return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: client.tapKey(13, takeMods()); return true;
            case KeyEvent.KEYCODE_ESCAPE: client.tapKey(27, takeMods()); return true;
            case KeyEvent.KEYCODE_TAB: client.tapKey(9, takeMods()); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: client.tapKey(37, takeMods()); return true;
            case KeyEvent.KEYCODE_DPAD_UP: client.tapKey(38, takeMods()); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: client.tapKey(39, takeMods()); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: client.tapKey(40, takeMods()); return true;
            default: return false;
        }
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
        chromeBar.setOrientation(LinearLayout.VERTICAL);
        chromeBar.setBackground(Ui.round(this, Ui.SURFACE_2, 24, Ui.OUTLINE_VAR, 1f));
        chromeBar.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 4));
        chromeBar.setElevation(Ui.dp(this, 8));
        chromeBar.setAlpha(0f);
        chromeBar.setTranslationY(-Ui.dp(this, 18));
        chromeBar.setVisibility(View.GONE);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(Ui.iconButton(this, R.drawable.ic_close, Ui.TEXT, 44, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 4), 0);
        titleText = Ui.text(this, target.display, 15f, Ui.TEXT, true);
        titleText.setSingleLine(true);
        titleText.setEllipsize(TextUtils.TruncateAt.END);
        statusText = Ui.text(this, "连接中…", 11.5f, Ui.MUTED, false);
        statusText.setSingleLine(true);
        statusText.setEllipsize(TextUtils.TruncateAt.END);
        statusText.setPadding(0, Ui.dp(this, 2), 0, 0);
        mid.addView(titleText);
        mid.addView(statusText);
        top.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        top.addView(Ui.iconButton(this, R.drawable.ic_tune, Ui.TEXT, 44, new View.OnClickListener() {
            @Override public void onClick(View v) { showStreamDialog(); }
        }));
        top.addView(Ui.iconButton(this, R.drawable.ic_more, Ui.TEXT, 44, new View.OnClickListener() {
            @Override public void onClick(View v) { toggleActions(); }
        }));
        chromeBar.addView(top, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        actionsRow = new LinearLayout(this);
        actionsRow.setOrientation(LinearLayout.HORIZONTAL);
        actionsRow.setGravity(Gravity.CENTER_VERTICAL);
        actionsRow.setPadding(Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 4));
        actionsRow.setVisibility(View.GONE);

        pointerBtn = actionChip("触摸");
        pointerBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                pointerMode = !pointerMode;
                view.setPointerMode(pointerMode);
                pointerBtn.setText(pointerMode ? "指针" : "触摸");
                pointerBtn.setTextColor(pointerMode ? Ui.PRIMARY : Ui.TEXT);
                toast(pointerMode ? "指针模式：滑动移动光标，轻点=单击" : "触摸模式：点哪里点哪里");
            }
        });
        actionsRow.addView(pointerBtn, actionParams());

        final TextView scale = actionChip("适应");
        scale.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                int m = (view.scaleMode() + 1) % 3;
                view.setScaleMode(m);
                scale.setText(m == 0 ? "适应" : (m == 1 ? "铺满" : "1:1"));
                scale.setTextColor(m == 0 ? Ui.TEXT : Ui.PRIMARY);
                toast(m == 0 ? "适应：整块桌面可见" : (m == 1 ? "铺满：裁掉上下/左右黑边" : "1:1：按原始像素显示"));
            }
        });
        actionsRow.addView(scale, actionParams());

        TextView rotate = actionChip("旋转");
        rotate.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { rotateScreen(); }
        });
        actionsRow.addView(rotate, actionParams());

        TextView keys = actionChip("功能键");
        keys.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { toggleKeys(); }
        });
        actionsRow.addView(keys, actionParams());



        hs.addView(actionsRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        chromeBar.addView(hs, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP;
        lp.leftMargin = Ui.dp(this, 10);
        lp.rightMargin = Ui.dp(this, 10);
        lp.topMargin = Ui.dp(this, 34);
        chromeBar.setLayoutParams(lp);
        return chromeBar;
    }

    private TextView actionChip(String text) {
        TextView t = Ui.centered(this, text, 12.5f, Ui.TEXT, false);
        t.setBackground(Ui.round(this, Ui.SURFACE_3, 999, 0, 0));
        t.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        t.setSingleLine(true);
        return t;
    }

    private LinearLayout.LayoutParams actionParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 36));
        lp.rightMargin = Ui.dp(this, 6);
        return lp;
    }

    private void toggleActions() {
        actionsRow.setVisibility(actionsShown ? View.GONE : View.VISIBLE);
        actionsShown = !actionsShown;
        if (actionsShown) {
            ui.removeCallbacks(hideChromeRunnable);
            ui.postDelayed(hideChromeRunnable, 6000);
        }
    }
    /** 左下角常驻键盘 FAB（Material 3）。 */
    private View buildKeyboardButton() {
        FrameLayout fab = new FrameLayout(this);
        fab.setBackground(Ui.round(this, Ui.PRIMARY_CONTAINER, 16, 0, 0));
        fab.setElevation(Ui.dp(this, 6));
        fab.addView(Ui.icon(this, R.drawable.ic_terminal, 24, Ui.ON_PRIMARY_CONTAINER));
        fab.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showKeyboard(); }
        });
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                Ui.dp(this, 56), Ui.dp(this, 56));
        lp.gravity = Gravity.BOTTOM | Gravity.START;
        lp.leftMargin = Ui.dp(this, 18);
        lp.bottomMargin = Ui.dp(this, 26);
        fab.setLayoutParams(lp);
        keyboardBtn = fab;
        return fab;
    }
    /** 顶部胶囊里的快捷键区：只放特殊按键，系统输入法键盘区不再混入画面/断开等功能。 */
    private View buildKeysSheet() {
        keysSheet = new LinearLayout(this);
        keysSheet.setOrientation(LinearLayout.HORIZONTAL);
        keysSheet.setGravity(Gravity.CENTER_VERTICAL);
        keysSheet.setBackground(Ui.round(this, Ui.SURFACE_2, 24, Ui.OUTLINE_VAR, 1f));
        keysSheet.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
        keysSheet.setElevation(Ui.dp(this, 8));
        keysSheet.setVisibility(View.GONE);
        keysSheet.setTranslationY(-Ui.dp(this, 60));

        keysSheet.addView(key("Esc", 27), keyParams());
        keysSheet.addView(key("Tab", 9), keyParams());
        keysSheet.addView(key("⏎", 13), keyParams());
        ctrlBtn = Ui.centered(this, "Ctrl", 11.5f, Ui.TEXT, false);
        ctrlBtn.setBackground(Ui.round(this, Ui.SURFACE_3, 999, 0, 0));
        ctrlBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                ctrlLatch = !ctrlLatch;
                ctrlBtn.setBackground(Ui.round(RemoteActivity.this,
                        ctrlLatch ? Ui.SECONDARY_CONTAINER : Ui.SURFACE_3, 999, 0, 0));
                ctrlBtn.setTextColor(ctrlLatch ? Ui.ON_SECONDARY_CONTAINER : Ui.TEXT);
                if (ctrlLatch) toast("Ctrl 已锁定：下一次按键会带上 Ctrl");
            }
        });
        keysSheet.addView(ctrlBtn, keyParams());
        keysSheet.addView(key("Alt", 18), keyParams());
        keysSheet.addView(key("←", 37), keyParams());
        keysSheet.addView(key("↑", 38), keyParams());
        keysSheet.addView(key("↓", 40), keyParams());
        keysSheet.addView(key("→", 39), keyParams());

        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP;
        lp.leftMargin = Ui.dp(this, 10);
        lp.rightMargin = Ui.dp(this, 10);
        lp.topMargin = Ui.dp(this, 44);
        keysSheet.setLayoutParams(lp);
        return keysSheet;
    }

    private TextView key(final String label, final int code) {
        TextView b = Ui.centered(this, label, 12, Ui.TEXT, false);
        b.setBackground(Ui.round(this, Ui.SURFACE_3, 999, 0, 0));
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
            if (ctrlBtn != null) { ctrlBtn.setBackground(Ui.round(this, Ui.SURFACE_3, 999, 0, 0)); ctrlBtn.setTextColor(Ui.TEXT); }
        }
        return m;
    }

    private LinearLayout.LayoutParams keyParams() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f);
        lp.rightMargin = Ui.dp(this, 3);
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
        if (actionsShown) {
            actionsShown = false;
            actionsRow.setVisibility(View.GONE);
        }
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
        if (chromeShown) hideChrome();
        keysShown = true;
        keysSheet.setVisibility(View.VISIBLE);
        keysSheet.animate().translationY(0).setDuration(180).start();
    }

    private void hideKeys() {
        if (!keysShown) return;
        keysShown = false;
        keysSheet.animate().translationY(-Ui.dp(this, 60)).setDuration(160)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!keysShown) keysSheet.setVisibility(View.GONE);
                    }
                }).start();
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
        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(Ui.round(this, Ui.SURFACE_1, 28, Ui.OUTLINE_VAR, 1f));
        sheet.setPadding(Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 18));

        View handle = new View(this);
        handle.setBackground(Ui.round(this, Ui.SURFACE_4, 999, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        sheet.addView(handle, hlp);

        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 4), 0);
        TextView title = Ui.title(this, "画面参数", 19f, Ui.TEXT);
        header.addView(title, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        header.addView(Ui.iconButton(this, R.drawable.ic_close, Ui.MUTED, 44, new View.OnClickListener() {
            @Override public void onClick(View v) { if (streamDialog != null) streamDialog.dismiss(); }
        }));
        sheet.addView(header);

        streamPanel = new LinearLayout(this);
        streamPanel.setOrientation(LinearLayout.VERTICAL);
        int pad = Ui.dp(this, 14);
        streamPanel.setPadding(pad, 0, pad, 0);
        fillStreamPanel();

        ScrollView scroll = new ScrollView(this);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(streamPanel);
        sheet.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(sheet);
        d.setCanceledOnTouchOutside(true);
        d.show();
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
        }
        streamDialog = d;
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
            res[i] = StreamSettings.HEIGHT_LABELS[i];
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
                "当前：" + stream.summary() + "\n自适应会按帧率与延迟自动升降档。",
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
            chip.setBackground(Ui.round(this, sel ? Ui.ACCENT : Ui.SURFACE_3, 999, 0, 0));
            chip.setPadding(Ui.dp(this, 4), Ui.dp(this, 11), Ui.dp(this, 4), Ui.dp(this, 11));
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
        keyboard.setAlpha(0.01f);
        if (chromeShown) hideChrome();
        if (keysShown) hideKeys();
        keyboard.setFocusable(true);
        keyboard.setFocusableInTouchMode(true);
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
                statusText.setText("已连接 · 等待画面…");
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
                    statusText.setText(w + "×" + h);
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
                statusText.setText((res.isEmpty() ? "" : res + " · ")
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
