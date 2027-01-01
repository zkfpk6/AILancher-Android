package chinggu.pcremote;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.text.TextUtils;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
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

/** 入口：Material 3 设备列表与配对流程。 */
public class MainActivity extends BaseActivity {
    private static final String TAG = "PCRemote";
    private static final int REQ_SCAN = 31;

    private FrameLayout root;
    private boolean gate;
    private boolean addingDevice;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        I18n.apply(this);
        Theme.sync(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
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
        I18n.apply(this);
        Theme.sync(this);
        UpdatePrompt.maybe(this);
        if (gate && !addingDevice && !Prefs.hosts(this).isEmpty()) showDevices();
        else if (!gate) showDevices();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_SCAN || res != RESULT_OK || data == null) return;
        String text = data.getStringExtra(ScanActivity.EXTRA_RESULT);
        if (TextUtils.isEmpty(text)) return;
        String url = normalize(text, "");
        if (!Target.isPairing(url)) {
            toast(t("不是 AILancher 配对二维码，请扫 Windows 远程页上的配对码"));
            return;
        }
        addingDevice = false;
        connect(url);
    }

    @Override
    public void onBackPressed() {
        if (gate && addingDevice) { showDevices(); return; }
        super.onBackPressed();
    }

    private String t(String zh) { return I18n.t(this, zh); }

    /* ------------------------------------------------------------ 首次配对/添加设备 */

    private void showGate(boolean add) {
        gate = true;
        addingDevice = add;
        root.removeAllViews();

        FrameLayout page = new FrameLayout(this);
        page.setBackgroundColor(Ui.BG);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(Ui.dp(this, 24), Ui.dp(this, 48), Ui.dp(this, 24), Ui.dp(this, 32));

        if (add) {
            LinearLayout top = Ui.row(this);
            top.setPadding(0, 0, 0, 0);
            top.addView(Ui.iconButton(this, R.drawable.ic_close, Ui.TEXT, 44f, new View.OnClickListener() {
                @Override public void onClick(View v) { showDevices(); }
            }));
            FrameLayout.LayoutParams tlp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tlp.gravity = Gravity.TOP;
            page.addView(top, tlp);
        }

        col.addView(Ui.vspace(this, add ? 36 : 96));

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_remote);
        icon.setColorFilter(Ui.ON_PRIMARY_CONTAINER);
        FrameLayout ic = new FrameLayout(this);
        ic.setBackground(Ui.round(this, Ui.PRIMARY_CONTAINER, 28, 0, 0));
        ic.addView(icon, new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.CENTER));
        col.addView(ic, new LinearLayout.LayoutParams(Ui.dp(this, 88), Ui.dp(this, 88)));

        TextView title = Ui.title(this, add ? t("添加设备") : "AILancher", 30, Ui.TEXT);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 24);
        col.addView(title, tlp);

        TextView sub = Ui.centered(this, t("扫描 Windows 二维码，或粘贴配对链接"), 14, Ui.MUTED, false);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 8);
        col.addView(sub, slp);

        col.addView(Ui.vspace(this, 56));

        LinearLayout scan = Ui.button(this, R.drawable.ic_search, t("扫描二维码"), Ui.BTN_FILLED,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivityForResult(new Intent(MainActivity.this, ScanActivity.class), REQ_SCAN);
                    }
                });
        scan.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 56)));
        col.addView(scan);

        LinearLayout paste = Ui.button(this, 0, t("粘贴配对链接"), Ui.BTN_TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { showPaste(); }
        });
        paste.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));
        LinearLayout.LayoutParams plp = (LinearLayout.LayoutParams) paste.getLayoutParams();
        plp.topMargin = Ui.dp(this, 8);
        col.addView(paste);

        page.addView(col, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Insets.applyPage(this, page, null, null, col);
    }

    private void showPaste() {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(this, Ui.SURFACE_3, 28, 0, 0));
        box.setPadding(Ui.dp(this, 24), Ui.dp(this, 22), Ui.dp(this, 24), Ui.dp(this, 16));
        box.addView(Ui.title(this, t("粘贴配对链接"), 20, Ui.TEXT));
        final EditText link = Ui.textField(this, "ailauncher://p/…", true);
        link.setMinLines(2);
        link.setHintTextColor(Ui.FAINT);
        link.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        String pre = readClipboard();
        if (TextUtils.isEmpty(pre)) pre = Prefs.lastUrl(this);
        if (!TextUtils.isEmpty(pre)) link.setText(pre.trim());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 16);
        box.addView(link, lp);
        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, Ui.dp(this, 12), 0, 0);
        actions.addView(Ui.textButton(this, t("取消"), new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        }));
        TextView done = Ui.centered(this, t("连接"), 13.5f, Ui.ON_PRIMARY, true);
        done.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        done.setMinHeight(Ui.dp(this, 40));
        Ui.press(done, Ui.round(this, Ui.PRIMARY, 999, 0, 0));
        done.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String raw = link.getText() == null ? "" : link.getText().toString().trim();
                String url = normalize(raw, "");
                String bad = Target.pairingError(url);
                if (bad != null) {
                    toast(t("配对码无效") + "：" + t(bad));
                    return;
                }
                d.dismiss();
                addingDevice = false;
                connect(url);
            }
        });
        actions.addView(done);
        box.addView(actions);
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(this, 340), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 40)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams attrs = w.getAttributes();
            attrs.dimAmount = 0.55f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(attrs);
        }
        d.show();
    }

    /* ------------------------------------------------------------ 设备列表 */

    private void showDevices() {
        gate = false;
        addingDevice = false;
        root.removeAllViews();

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Ui.BG);
        page.setPadding(Ui.dp(this, 0), Ui.dp(this, 8), Ui.dp(this, 0), 0);

        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), 0);
        LinearLayout brandRow = Ui.row(this);
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.app_icon);
        brandRow.addView(mark, new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
        TextView brand = Ui.title(this, "AILancher", 18, Ui.TEXT);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.leftMargin = Ui.dp(this, 9);
        brandRow.addView(brand, blp);
        bar.addView(brandRow, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        bar.addView(Ui.iconButton(this, R.drawable.ic_settings, Ui.MUTED, 44f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SettingsActivity.class));
            }
        }));
        bar.addView(Ui.iconButton(this, R.drawable.ic_add, Ui.TEXT, 44f, new View.OnClickListener() {
            @Override public void onClick(View v) { showGate(true); }
        }));
        page.addView(bar);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 20), Ui.dp(this, 18), Ui.dp(this, 20), Ui.dp(this, Ui.S24));
        scroll.addView(col, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView big = Ui.title(this, t("设备"), 31, Ui.TEXT);
        col.addView(big);
        List<Prefs.Host> hosts = Prefs.hosts(this);
        TextView count = Ui.text(this, hosts.size() + " " + t("台设备"), 13, Ui.MUTED, false);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clp.topMargin = Ui.dp(this, 6);
        col.addView(count, clp);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        llp.topMargin = Ui.dp(this, 18);
        col.addView(list, llp);

        if (hosts.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.addView(Ui.icon(this, R.drawable.ic_remote, 30, Ui.FAINT));
            TextView et = Ui.centered(this, t("还没有设备"), 15, Ui.TEXT, true);
            et.setPadding(0, Ui.dp(this, 10), 0, 0);
            empty.addView(et);
            col.addView(empty, llp);
        }

        for (final Prefs.Host h : hosts) {
            final Target target = Target.parse(h.url);
            if (target == null) continue;
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.topMargin = Ui.dp(this, 10);
            list.addView(hostCard(h, target), lp);
        }

        LinearLayout add = Ui.button(this, R.drawable.ic_add, t("添加设备"), Ui.BTN_OUTLINED,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { showGate(true); }
                });
        add.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 48)));
        LinearLayout.LayoutParams alp = (LinearLayout.LayoutParams) add.getLayoutParams();
        alp.topMargin = Ui.dp(this, 14);
        col.addView(add);

        page.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(page, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        Insets.applyPage(this, page, bar, null, col);
    }

    private String deviceName(Prefs.Host h, Target t) {
        String name = h == null || h.name == null ? "" : h.name.trim();
        if (name.isEmpty() || name.matches("\\d{1,3}(?:\\.\\d{1,3}){3}(?::\\d+)?")) {
            return t == null ? "Windows" : t.display;
        }
        String clean = Target.sanitizeHost(name);
        return clean.isEmpty() ? (t == null ? "Windows" : t.display) : clean;
    }

    private View hostCard(final Prefs.Host h, final Target t) {
        LinearLayout card = Ui.cardClickable(this, new View.OnClickListener() {
            @Override public void onClick(View v) { connect(t.url); }
        });
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16));

        FrameLayout avatar = new FrameLayout(this);
        avatar.setBackground(Ui.round(this, Ui.PRIMARY_CONTAINER, 16, 0, 0));
        avatar.addView(Ui.icon(this, R.drawable.ic_remote, 22, Ui.ON_PRIMARY_CONTAINER));
        card.addView(avatar, new LinearLayout.LayoutParams(Ui.dp(this, 46), Ui.dp(this, 46)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 6), 0);
        TextView n = Ui.title(this, deviceName(h, t), 16.5f, Ui.TEXT);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(n);
        StringBuilder sb = new StringBuilder();
        if (h.lastEndpoint != null && !h.lastEndpoint.isEmpty()) sb.append(h.lastEndpoint);
        else {
            int eps = h.endpoints.isEmpty() ? t.endpoints.size() : h.endpoints.size();
            sb.append(eps > 1 ? eps + " " + t("个地址") : t("直连"));
        }
        if (h.lastLatency >= 0) sb.append(" · ").append(h.lastLatency).append(" ms");
        if (h.last > 0) sb.append(" · ").append(ago(h.last));
        TextView s = Ui.text(this, sb.toString(), 12, Ui.MUTED, false);
        s.setSingleLine(false);
        s.setMaxLines(2);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setPadding(0, Ui.dp(this, 4), 0, 0);
        mid.addView(s);
        card.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        card.addView(Ui.iconButton(this, R.drawable.ic_more, Ui.FAINT, 36f, new View.OnClickListener() {
            @Override public void onClick(View v) { deviceMenu(h, t); }
        }));
        return card;
    }

    private void deviceMenu(final Prefs.Host h, final Target t) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.round(this, Ui.SURFACE_3, 28, 0, 0));
        box.setPadding(Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 12));
        box.addView(Ui.listRow(this, R.drawable.ic_remote, t("连接"), deviceName(h, t), null, false,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { d.dismiss(); connect(t.url); }
                }));
        box.addView(Ui.listRow(this, R.drawable.ic_delete, t("删除这台设备"), null, null, false,
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        d.dismiss();
                        Prefs.remove(MainActivity.this, t.url);
                        showDevices();
                    }
                }));
        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(this, 320), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 40)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams attrs = w.getAttributes();
            attrs.dimAmount = 0.55f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(attrs);
        }
        d.show();
    }

    private String ago(long t) {
        long d = Math.max(0, System.currentTimeMillis() - t);
        if (d < 60 * 1000) return I18n.t(this, "刚刚");
        if (d < 60 * 60 * 1000) {
            long m = d / 60000;
            return I18n.isEn(this) ? m + I18n.t(this, " 分钟前") : m + " 分钟前";
        }
        if (d < 24 * 60 * 60 * 1000) {
            long h = d / 3600000;
            return I18n.isEn(this) ? h + I18n.t(this, " 小时前") : h + " 小时前";
        }
        return new SimpleDateFormat(I18n.isEn(this) ? "MMM d" : "M月d日",
                I18n.isEn(this) ? Locale.ENGLISH : Locale.CHINA).format(new Date(t));
    }

    /* ------------------------------------------------------------ 连接 */

    private void connect(String url) {
        Target t = Target.parse(url);
        if (t == null) { toast(t("地址无效")); return; }
        Prefs.remember(this, t, null);
        Intent i = new Intent(this, DashboardActivity.class);
        i.putExtra(DashboardActivity.EXTRA_URL, url);
        startActivity(i);
    }

    private boolean handleIntent(Intent intent) {
        String raw = extractUrl(intent);
        if (raw == null) return false;
        String url = normalize(raw, "");
        if (!Target.isPairing(url)) {
            if (!TextUtils.isEmpty(raw)) {
                toast(t("不是 AILancher 配对链接，请从 Windows 远程页复制"));
            }
            return false;
        }
        connect(url);
        return true;
    }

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
        try { u = Uri.parse(s); } catch (Exception e) { return null; }
        String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
        if (!scheme.equals("http") && !scheme.equals("https")) return null;
        String host = u.getHost();
        if (host == null || host.length() == 0) return null;
        String t = token == null ? "" : token.trim();
        if (t.startsWith("#")) t = t.substring(1);
        if (t.length() > 0 && !s.contains("#")) s = s + "#" + Uri.encode(t);
        return s;
    }

    static String resolve(String address, String code) {
        if (address == null || address.trim().isEmpty()) return null;
        String a = address.trim();
        String c = code == null ? "" : code.trim();
        Target t = Target.parse(a);
        if (t != null && !t.code.isEmpty()) return t.url;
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
                    if ("ailauncher".equalsIgnoreCase(data.getScheme())) return data.toString();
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
        } catch (Exception e) { return null; }
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}

