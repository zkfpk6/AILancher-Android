package chinggu.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 手机端入口，结构对齐 Alma 安卓端：
 * 首次启动是整屏配对门（扫描二维码 / 粘贴配对链接），配对后是「设备」列表；
 * 不再用营销式首页 + 手动地址表单。
 */
public class MainActivity extends Activity {

    private static final String TAG = "PCRemote";
    private static final int REQ_SCAN = 31;

    private FrameLayout root;
    private boolean gate;
    private boolean addingDevice;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            getWindow().getDecorView().setSystemUiVisibility(0);
        }

        root = new FrameLayout(this);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);

        if (!handleIntent(getIntent())) {
            if (Prefs.hosts(this).isEmpty()) showGate(false);
            else showDevices();
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (!handleIntent(intent)) {
            if (Prefs.hosts(this).isEmpty()) showGate(false);
            else showDevices();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从扫码/远程页回来：首次配对门要自动落到设备列表；用户主动「添加设备」时保持配对门。
        if (gate && !addingDevice && !Prefs.hosts(this).isEmpty()) {
            showDevices();
        } else if (!gate) {
            showDevices();
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SCAN || res != RESULT_OK || data == null) return;
        String text = data.getStringExtra(ScanActivity.EXTRA_RESULT);
        if (TextUtils.isEmpty(text)) return;
        String url = normalize(text, "");
        if (url == null) {
            toast("二维码内容不是有效链接");
            return;
        }
        Target t = Target.parse(url);
        if (t == null) {
            toast("二维码内容不是 AILancher 配对链接");
            return;
        }
        toast("已按二维码配对");
        addingDevice = false;
        connect(url);
    }

    @Override
    public void onBackPressed() {
        if (gate && addingDevice) {
            showDevices();
            return;
        }
        super.onBackPressed();
    }

    /* ------------------------------------------------------------ 配对门 */

    private void showGate(boolean add) {
        gate = true;
        addingDevice = add;
        root.removeAllViews();

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setBackgroundColor(Ui.BG);
        col.setPadding(Ui.dp(this, 24), Ui.dp(this, 20), Ui.dp(this, 24), Ui.dp(this, 20));

        col.addView(space(1f));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.app_icon);
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setContentDescription("AILancher");
        col.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));

        TextView title = Ui.centered(this, add ? "添加设备" : "AILancher", 34, Ui.TEXT, true);
        title.setLetterSpacing(0.015f);
        LinearLayout.LayoutParams tlp = wrap();
        tlp.topMargin = Ui.dp(this, 26);
        col.addView(title, tlp);

        TextView sub = Ui.centered(this, add ? "扫描电脑上的二维码，或粘贴配对链接" : "扫描电脑二维码，管理服务与远程桌面", 15, Ui.MUTED, false);
        LinearLayout.LayoutParams slp = wrap();
        slp.topMargin = Ui.dp(this, 7);
        col.addView(sub, slp);

        col.addView(space(1f));

        TextView scan = Ui.centered(this, "扫描二维码", 17, Ui.ON_ACCENT, true);
        scan.setBackground(Ui.round(this, Ui.ACCENT, 14, 0, 0));
        scan.setGravity(Gravity.CENTER);
        scan.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivityForResult(new Intent(MainActivity.this, ScanActivity.class), REQ_SCAN);
            }
        });
        col.addView(scan, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 64)));

        TextView paste = Ui.centered(this, "粘贴配对链接", 15, Ui.ACCENT, false);
        paste.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
        paste.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showPaste(null); }
        });
        col.addView(paste);

        TextView hint = Ui.centered(this,
                "在电脑上打开 AILancher →「远程控制」，扫描页面上的二维码。",
                12, Ui.FAINT, false);
        hint.setLineSpacing(Ui.dp(this, 3), 1f);
        hint.setGravity(Gravity.CENTER);
        hint.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 24));
        col.addView(hint);

        FrameLayout wrap = new FrameLayout(this);
        wrap.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        if (add) {
            TextView close = Ui.centered(this, "✕", 14, Ui.MUTED, false);
            close.setBackground(Ui.circle(this, 0x1AFFFFFF, 0));
            close.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showDevices(); }
            });
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                    Ui.dp(this, 32), Ui.dp(this, 32));
            clp.gravity = Gravity.TOP | Gravity.END;
            clp.topMargin = Ui.dp(this, 16);
            clp.rightMargin = Ui.dp(this, 16);
            wrap.addView(close, clp);
        }

        root.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    private void showPaste(String prefill) {
        final EditText link = new EditText(this);
        link.setHint("ailauncher://p/…（短链接，不显示 IP 明文）");
        link.setHintTextColor(Ui.FAINT);
        link.setTextColor(Ui.TEXT);
        link.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        link.setSingleLine(false);
        link.setMinLines(2);
        link.setBackground(Ui.round(this, Ui.SURFACE_2, 12, Ui.STROKE, 1));
        link.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        String pre = prefill;
        if (TextUtils.isEmpty(pre)) pre = readClipboard();
        if (TextUtils.isEmpty(pre)) pre = Prefs.lastUrl(this);
        if (!TextUtils.isEmpty(pre)) link.setText(pre.trim());

        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Ui.dp(this, 20), Ui.dp(this, 10), Ui.dp(this, 20), 0);
        form.addView(link, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        new AlertDialog.Builder(this)
                .setTitle("粘贴配对链接")
                .setView(form)
                .setPositiveButton("连接", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String raw = link.getText() == null ? "" : link.getText().toString().trim();
                        String url = normalize(raw, "");
                        if (url == null) { toast("这不是有效的配对链接"); return; }
                        Target t = Target.parse(url);
                        if (t == null) {
                            toast("这不是有效的 AILancher 配对链接");
                            return;
                        }
                        addingDevice = false;
                        connect(url);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /* ------------------------------------------------------------ 设备列表 */

    private void showDevices() {
        gate = false;
        addingDevice = false;
        root.removeAllViews();

        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 22), Ui.dp(this, 26), Ui.dp(this, 22), Ui.dp(this, 26));
        scroll.addView(col, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.text(this, "设备", 32, Ui.TEXT, true);
        TextView sub = Ui.text(this, "点一下进入这台电脑的控制台", 12.5f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 5), 0, 0);
        titles.addView(title);
        titles.addView(sub);
        head.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView add = Ui.centered(this, "＋", 20, Ui.TEXT, false);
        add.setBackground(Ui.circle(this, Ui.SURFACE_2, Ui.STROKE));
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showGate(true); }
        });
        head.addView(add, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));
        col.addView(head);

        List<Prefs.Host> hosts = Prefs.hosts(this);
        TextView count = Ui.text(this, hosts.size() + " 台电脑", 11, Ui.FAINT, false);
        LinearLayout.LayoutParams clp = wrap();
        clp.topMargin = Ui.dp(this, 22);
        col.addView(count, clp);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        col.addView(list);

        for (final Prefs.Host h : hosts) {
            final Target t = Target.parse(h.url);
            if (t == null) continue;
            list.addView(hostCard(h, t), marginTop(10));
        }

        TextView addRow = Ui.centered(this, "＋ 添加设备", 14, Ui.ACCENT, false);
        addRow.setBackground(Ui.round(this, 0x0014161B, 16, Ui.STROKE, 1f));
        addRow.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showGate(true); }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 52));
        alp.topMargin = Ui.dp(this, 10);
        col.addView(addRow, alp);

        TextView footer = Ui.text(this,
                "服务指令、资源数据和远程画面全部端到端加密。\n仅直连、不经过中继；跨网络请自行使用 EasyTier 或 Tailscale 组网。",
                11, Ui.FAINT, false);
        footer.setLineSpacing(Ui.dp(this, 4), 1f);
        col.addView(footer, marginTop(28));

        TextView version = Ui.text(this, "AILancher 2.0.0", 10.5f, 0xFF454B59, false);
        col.addView(version, marginTop(10));

        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 设备列表只显示设备名；旧版本可能把 IP 写进 name，这里兜底换回 AILancher。 */
    private String deviceName(Prefs.Host h, Target t) {
        String name = h == null || h.name == null ? "" : h.name.trim();
        if (name.isEmpty() || name.matches("\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?")) {
            return t == null ? "AILancher" : t.display;
        }
        return name;
    }

    private View hostCard(final Prefs.Host h, final Target t) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(Ui.round(this, Ui.SURFACE, 16, Ui.STROKE, 1f));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 15), Ui.dp(this, 14), Ui.dp(this, 15));

        TextView dot = new TextView(this);
        boolean online = System.currentTimeMillis() - h.last < 10 * 60 * 1000L;
        dot.setBackground(Ui.circle(this, online ? Ui.ACCENT : 0xFF3A4150, 0));
        card.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 6), 0);
        String name = deviceName(h, t);
        TextView n = Ui.text(this, name, 16, Ui.TEXT, true);
        StringBuilder sb = new StringBuilder();
        int eps = h.endpoints.isEmpty() ? t.endpoints.size() : h.endpoints.size();
        sb.append(eps > 1 ? eps + " 个地址 · 自动选择" : "直连");
        if (h.lastLatency >= 0) sb.append(" · ").append(h.lastLatency).append("ms");
        if (h.last > 0) sb.append(" · ").append(ago(h.last));
        TextView s = Ui.text(this, sb.toString(), 11.5f, Ui.MUTED, false);
        s.setPadding(0, Ui.dp(this, 4), 0, 0);
        mid.addView(n);
        mid.addView(s);
        card.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView chev = Ui.centered(this, "›", 22, Ui.FAINT, false);
        card.addView(chev, new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)));

        final View.OnClickListener open = new View.OnClickListener() {
            @Override public void onClick(View v) {
                connect(t.url);
            }
        };
        card.setOnClickListener(open);
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                new AlertDialog.Builder(MainActivity.this)
                        .setTitle(deviceName(h, t))
                        .setItems(new String[]{"连接", "删除这台电脑"}, new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int which) {
                                if (which == 0) open.onClick(v);
                                else {
                                    Prefs.remove(MainActivity.this, t.url);
                                    showDevices();
                                }
                            }
                        })
                        .show();
                return true;
            }
        });
        return card;
    }

    private static String ago(long t) {
        long d = Math.max(0, System.currentTimeMillis() - t);
        if (d < 60 * 1000) return "刚刚";
        if (d < 60 * 60 * 1000) return (d / 60000) + " 分钟前";
        if (d < 24 * 60 * 60 * 1000) return (d / 3600000) + " 小时前";
        return new SimpleDateFormat("M月d日", Locale.CHINA).format(new Date(t));
    }

    /* ------------------------------------------------------------ 连接 */

    private void connect(String url) {
        Target t = Target.parse(url);
        if (t == null) { toast("地址无效"); return; }
        Prefs.remember(this, t, null);
        Intent i = new Intent(this, DashboardActivity.class);
        i.putExtra(DashboardActivity.EXTRA_URL, url);
        startActivity(i);
    }

    /** 把「分享/深链/启动参数」里的链接接住；返回 true 表示已处理。 */
    private boolean handleIntent(Intent intent) {
        String raw = extractUrl(intent);
        if (raw == null) return false;
        String url = normalize(raw, "");
        if (url == null) return false;
        Target t = Target.parse(url);
        if (t == null) return false;
        connect(url);
        return true;
    }

    /* ------------------------------------------------------------ 链接整理（沿用网页版规则） */

    static String normalize(String raw, String token) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.length() == 0) return null;
        String lower = s.toLowerCase(Locale.ROOT);
        int custom = lower.indexOf("ailauncher://");
        if (custom >= 0) {
            s = s.substring(custom).trim();
            while (s.length() > 0 && "\"'<>()[]（）【】".indexOf(s.charAt(0)) >= 0) s = s.substring(1);
            while (s.length() > 0 && "\"'<>()[]（）【】，。；;".indexOf(s.charAt(s.length() - 1)) >= 0) {
                s = s.substring(0, s.length() - 1);
            }
            return Target.parse(s) == null ? null : s;
        }
        int idx = -1;
        String[] marks = {"https://", "http://", "wss://", "ws://"};
        for (String m : marks) {
            int i = lower.indexOf(m);
            if (i >= 0 && (idx < 0 || i < idx)) idx = i;
        }
        if (idx > 0) s = s.substring(idx);
        s = s.trim();
        while (s.length() > 0 && "\"'<>()[]（）【】".indexOf(s.charAt(0)) >= 0) s = s.substring(1);
        while (s.length() > 0 && "\"'<>()[]（）【】，。；;".indexOf(s.charAt(s.length() - 1)) >= 0) {
            s = s.substring(0, s.length() - 1);
        }
        if (s.length() == 0) return null;
        lower = s.toLowerCase(Locale.ROOT);
        if (lower.startsWith("wss://")) s = "https://" + s.substring(6);
        else if (lower.startsWith("ws://")) s = "http://" + s.substring(5);
        else if (!lower.contains("://")) s = "http://" + s;

        Uri u;
        try {
            u = Uri.parse(s);
        } catch (Exception e) {
            return null;
        }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) return null;
        String host = u.getHost();
        if (host == null || host.length() == 0) return null;
        String t = token == null ? "" : token.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.length() > 0 && !s.contains("#")) s = s + "#" + Uri.encode(t);
        return s;
    }

    /** 地址框（可能只有地址）+ 配对码框 → 完整链接。 */
    static String resolve(String address, String code) {
        if (address == null || address.trim().isEmpty()) return null;
        String a = address.trim();
        String c = code == null ? "" : code.trim();
        Target t = Target.parse(a);
        if (t != null && !t.code.isEmpty()) {
            return t.url;
        }
        if (c.isEmpty()) return normalize(a, "");
        if (a.contains("#")) return normalize(a, "");
        return normalize(a, c);
    }

    private String extractUrl(Intent intent) {
        if (intent == null) return null;
        try {
            String action = intent.getAction();
            if (Intent.ACTION_VIEW.equals(action)) {
                Uri data = intent.getData();
                if (data != null) {
                    String q = data.getQueryParameter("url");
                    if (!TextUtils.isEmpty(q)) return q;
                    if ("ailauncher".equalsIgnoreCase(data.getScheme())) {
                        return data.toString();
                    }
                    String ssp = data.toString();
                    int i = ssp.indexOf("url=");
                    if (i >= 0) return Uri.decode(ssp.substring(i + 4));
                }
            }
            if (Intent.ACTION_SEND.equals(action)) {
                String text = intent.getStringExtra(Intent.EXTRA_TEXT);
                if (!TextUtils.isEmpty(text) && text.contains("://")) return text;
            }
            String extra = intent.getStringExtra("url");
            if (!TextUtils.isEmpty(extra)) return extra;
        } catch (Exception e) {
            Log.w(TAG, "extractUrl failed", e);
        }
        return null;
    }

    private String readClipboard() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) return null;
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) return null;
            CharSequence cs = clip.getItemAt(0).coerceToText(this);
            return cs == null ? null : cs.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /* ------------------------------------------------------------ 工具 */

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams marginTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, dp);
        return lp;
    }

    private View space(float weight) {
        View v = new View(this);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, 1, weight));
        return v;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}

