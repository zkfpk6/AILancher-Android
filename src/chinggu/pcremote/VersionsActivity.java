package chinggu.pcremote;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Locale;

/**
 * 版本与更新（Android）：完整版本列表 + 发布说明 + 选任意版本安装 + 检查更新 + 安装进度。
 */
public class VersionsActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_ID = "service_id";
    public static final String EXTRA_NAME = "service_name";

    private Target target;
    private String serviceId, serviceName;
    private ControlClient client;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView topSub;
    private JSONObject state;
    private JSONObject progress;
    private String expandedTag = "";
    private boolean loading, checkingPoll, installingPoll;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (client != null && client.isReady()) {
                load();
                if (state != null && state.optBoolean("installing", false)) pollProgress();
            }
            boolean still = (state != null && (state.optBoolean("checking", false) || state.optBoolean("installing", false)))
                    || installingPoll || checkingPoll;
            if (still) ui.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.apply(this);
        Theme.sync(this);
        target = Target.parse(getIntent().getStringExtra(EXTRA_URL));
        serviceId = getIntent().getStringExtra(EXTRA_ID);
        serviceName = getIntent().getStringExtra(EXTRA_NAME);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        build();
        if (target == null || TextUtils.isEmpty(serviceId)) {
            toast(t("服务信息无效"));
            return;
        }
        client = new ControlClient(this, target, this);
        client.start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        I18n.apply(this);
        Theme.sync(this);
        ui.removeCallbacks(poller);
        ui.postDelayed(poller, 900);
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(poller);
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (client != null) client.stop();
        super.onDestroy();
    }

    private String t(String zh) { return I18n.t(this, zh); }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);

        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 6));
        bar.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 44f, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        String title = TextUtils.isEmpty(serviceName) ? t("版本与更新") : serviceName;
        TextView tv = Ui.title(this, title, 19, Ui.TEXT);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(tv);
        topSub = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        topSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(topSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        bar.addView(Ui.iconButton(this, R.drawable.ic_refresh, Ui.PRIMARY, 42f, new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdates(); }
        }));
        root.addView(bar);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 32));
        scroll = Ui.scroll(this, content);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private LinearLayout.LayoutParams lpTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, dp);
        return lp;
    }

    private void load() {
        if (client == null || !client.isReady() || loading) return;
        loading = true;
        try {
            JSONObject o = new JSONObject();
            o.put("id2", serviceId);
            client.request("versions", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    loading = false;
                    if (!ok || data == null) return;
                    JSONObject st = data.optJSONObject("state");
                    if (st != null) {
                        state = st;
                        JSONObject pr = data.optJSONObject("progress");
                        if (pr != null) progress = pr;
                        render();
                    }
                }
            });
        } catch (Exception e) { loading = false; }
    }

    private void pollProgress() {
        try {
            JSONObject o = new JSONObject();
            o.put("id2", serviceId);
            client.request("progress", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    if (ok && data != null) {
                        progress = data;
                        if (!data.optBoolean("installing", true) && state != null) {
                            // 安装已收尾：刷新一次版本状态与进度
                        }
                        render();
                    }
                }
            });
        } catch (Exception ignored) { }
    }

    private void checkUpdates() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.request("check-updates", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                toast(ok ? t("正在检查更新") : t("操作失败") + "：" + friendly(error));
                checkingPoll = true;
                ui.removeCallbacks(poller);
                ui.postDelayed(poller, 1200);
                ui.postDelayed(new Runnable() { @Override public void run() { checkingPoll = false; } }, 25000);
            }
        });
    }

    private void installTag(final String tag) {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        try {
            JSONObject o = new JSONObject();
            o.put("id2", serviceId);
            if (!TextUtils.isEmpty(tag)) o.put("tag", tag);
            client.request("install-update", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    toast(ok ? t("正在安装更新") : t("操作失败") + "：" + friendly(error));
                    if (ok) {
                        installingPoll = true;
                        ui.removeCallbacks(poller);
                        ui.postDelayed(poller, 700);
                    }
                }
            });
        } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
    }

    private void render() {
        if (content == null || state == null) return;
        int y = scroll.getScrollY();
        content.removeAllViews();

        String current = state.optString("current", "");
        String latest = state.optString("latest", "");
        boolean checking = state.optBoolean("checking", false);
        boolean installing = state.optBoolean("installing", false);
        boolean available = state.optBoolean("available", false);

        // 概览卡
        LinearLayout sum = Ui.card(this);
        LinearLayout row = Ui.row(this);
        LinearLayout lcol = new LinearLayout(this);
        lcol.setOrientation(LinearLayout.VERTICAL);
        lcol.addView(Ui.sectionLabel(this, t("当前版本")));
        TextView cv = Ui.title(this, TextUtils.isEmpty(current) ? "—" : current, 24, Ui.TEXT);
        cv.setPadding(0, Ui.dp(this, 6), 0, 0);
        lcol.addView(cv);
        row.addView(lcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        LinearLayout rcol = new LinearLayout(this);
        rcol.setOrientation(LinearLayout.VERTICAL);
        rcol.setGravity(Gravity.END);
        rcol.addView(Ui.sectionLabel(this, t("最新版本")));
        TextView lv = Ui.title(this, TextUtils.isEmpty(latest) ? "—" : latest, 24, available ? Ui.WARN : Ui.OK);
        lv.setPadding(0, Ui.dp(this, 6), 0, 0);
        lv.setGravity(Gravity.END);
        rcol.addView(lv);
        row.addView(rcol);
        sum.addView(row);
        String statusLine;
        if (checking) statusLine = t("正在检查更新…");
        else if (installing) statusLine = t("正在安装更新…");
        else if (!state.optBoolean("checked", false)) statusLine = t("尚未检查更新");
        else if (available) statusLine = t("发现新版本") + " " + latest;
        else statusLine = t("已是最新版本");
        TextView sv = Ui.text(this, statusLine, 12.5f, available ? Ui.WARN : Ui.MUTED, true);
        sv.setPadding(0, Ui.dp(this, 12), 0, 0);
        sum.addView(sv);
        String note = state.optString("note", "");
        String err = state.optString("error", "");
        if (!TextUtils.isEmpty(err)) {
            TextView ev = Ui.text(this, err, 11.5f, Ui.DANGER, false);
            ev.setPadding(0, Ui.dp(this, 6), 0, 0);
            sum.addView(ev);
        } else if (!TextUtils.isEmpty(note)) {
            TextView nv = Ui.text(this, note, 11.5f, Ui.FAINT, false);
            nv.setPadding(0, Ui.dp(this, 6), 0, 0);
            sum.addView(nv);
        }

        // 安装进度
        if (installing || (progress != null && progress.optBoolean("installing", false))) {
            int pct = progress == null ? 0 : Math.max(0, Math.min(100, progress.optInt("percent", 0)));
            String msg = progress == null ? "" : progress.optString("message", "");
            String phase = progress == null ? "" : progress.optString("phase", "");
            TextView pt = Ui.text(this, (TextUtils.isEmpty(msg) ? phase : msg) + (pct > 0 ? "  " + pct + "%" : ""),
                    12.5f, Ui.PRIMARY, true);
            pt.setPadding(0, Ui.dp(this, 12), 0, 0);
            sum.addView(pt);
            Ui.Meter m = new Ui.Meter(this);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
            mlp.topMargin = Ui.dp(this, 9);
            sum.addView(m, mlp);
            m.set(pct, Ui.PRIMARY);
        }

        LinearLayout acts = Ui.row(this);
        acts.setPadding(0, Ui.dp(this, 14), 0, 0);
        acts.addView(Ui.button(this, R.drawable.ic_refresh, checking ? t("检查中…") : t("检查更新"),
                Ui.BTN_TONAL, new View.OnClickListener() {
                    @Override public void onClick(View v) { checkUpdates(); }
                }), new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f));
        if (available && !installing) {
            acts.addView(Ui.hspace(this, 8));
            acts.addView(Ui.button(this, R.drawable.ic_download, t("更新到最新"), Ui.BTN_FILLED,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Ui.confirm(VersionsActivity.this, t("安装更新"), t("更新到最新版本"), t("安装"),
                                    new Runnable() {
                                        @Override public void run() { installTag(""); }
                                    });
                        }
                    }), new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f));
        }
        sum.addView(acts);
        content.addView(sum, lpTop(10));

        // 版本列表
        JSONArray releases = state.optJSONArray("releases");
        TextView sec = Ui.sectionLabel(this, t("版本列表"));
        sec.setPadding(0, Ui.dp(this, 20), 0, 0);
        content.addView(sec);
        if (releases == null || releases.length() == 0) {
            LinearLayout empty = Ui.card(this);
            empty.setPadding(Ui.dp(this, 18), Ui.dp(this, 26), Ui.dp(this, 18), Ui.dp(this, 26));
            empty.addView(Ui.text(this, t("暂无版本列表，点右上角刷新"), 13.5f, Ui.MUTED, false));
            content.addView(empty, lpTop(10));
        } else {
            for (int i = 0; i < releases.length(); i++) {
                JSONObject r = releases.optJSONObject(i);
                if (r == null) continue;
                content.addView(releaseCard(r, current, latest, installing), lpTop(10));
            }
        }
        final int keepY = y;
        scroll.post(new Runnable() {
            @Override public void run() { scroll.scrollTo(0, Math.min(keepY, Math.max(0, content.getHeight() - scroll.getHeight()))); }
        });
    }

    private LinearLayout releaseCard(final JSONObject r, String current, String latest, boolean installing) {
        final String tag = r.optString("tag", "");
        String version = r.optString("version", "");
        String date = r.optString("date", "");
        boolean pre = r.optBoolean("prerelease", false);
        boolean installable = r.optBoolean("installable", false);
        String notes = r.optString("notes", "");

        LinearLayout c = Ui.card(this);
        LinearLayout head = Ui.row(this);
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        hc.addView(Ui.title(this, tag, 15.5f, Ui.TEXT));
        StringBuilder sub = new StringBuilder();
        if (!version.isEmpty() && !version.equals(tag)) sub.append(version);
        if (!date.isEmpty()) {
            if (sub.length() > 0) sub.append(" · ");
            sub.append(date.length() >= 10 ? date.substring(0, 10) : date);
        }
        if (sub.length() > 0) {
            TextView stv = Ui.text(this, sub.toString(), 11.5f, Ui.FAINT, false);
            stv.setPadding(0, Ui.dp(this, 4), 0, 0);
            hc.addView(stv);
        }
        head.addView(hc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!current.isEmpty() && (tag.equalsIgnoreCase(current) || version.equalsIgnoreCase(current))) {
            head.addView(tagPill(t("当前"), Ui.PRIMARY_CONTAINER, Ui.ON_PRIMARY_CONTAINER));
        } else if (!latest.isEmpty() && (tag.equalsIgnoreCase(latest) || version.equalsIgnoreCase(latest))) {
            head.addView(tagPill(t("最新"), 0x33F2C46D, Ui.WARN));
        } else if (pre) {
            head.addView(tagPill(t("预发布"), Ui.SURFACE_3, Ui.MUTED));
        }
        c.addView(head);

        if (!notes.trim().isEmpty()) {
            boolean open = expandedTag.equals(tag);
            String shown = notes.trim();
            if (!open && shown.length() > 220) shown = shown.substring(0, 220) + "…";
            TextView nv = Ui.text(this, shown, 12, Ui.MUTED, false);
            nv.setPadding(0, Ui.dp(this, 10), 0, 0);
            c.addView(nv);
            if (notes.trim().length() > 220) {
                TextView more = Ui.textButton(this, open ? t("收起") : t("展开全部"),
                        new View.OnClickListener() {
                            @Override public void onClick(View v) {
                                expandedTag = expandedTag.equals(tag) ? "" : tag;
                                render();
                            }
                        });
                c.addView(more);
            }
        }

        if (installable) {
            LinearLayout acts = Ui.row(this);
            acts.setPadding(0, Ui.dp(this, 10), 0, 0);
            boolean busy = installing && state != null && state.optBoolean("installing", false);
            acts.addView(Ui.button(this, R.drawable.ic_download, busy ? t("安装中…") : t("安装此版本"),
                    Ui.BTN_OUTLINED, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Ui.confirm(VersionsActivity.this, t("安装此版本"),
                                    t("将把该服务切换到") + " " + tag, t("安装"), new Runnable() {
                                        @Override public void run() { installTag(tag); }
                                    });
                        }
                    }), new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f));
            c.addView(acts);
        }
        return c;
    }

    private TextView tagPill(String text, int bg, int fg) {
        TextView p = Ui.centered(this, text, 10.5f, fg, true);
        p.setBackground(Ui.pill(this, bg, 0));
        p.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
        return p;
    }

    private String friendly(String e) {
        if (e == null || e.isEmpty()) return t("未知错误");
        if (e.startsWith("service-not-found")) return t("服务不存在");
        if (e.startsWith("release-not-found")) return t("找不到该版本");
        if (e.startsWith("host-unavailable")) return t("Windows 未开启远程控制");
        return e;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    /* ------------------------------------------------------------ 控制层回调 */

    @Override
    public void onState(final String st, String detail) {
        ui.post(new Runnable() {
            @Override public void run() {
                if ("ready".equals(st)) topSub.setText(t("已连接"));
                else if ("connecting".equals(st)) topSub.setText(t("连接中…"));
                else topSub.setText(t("连接断开，重连中…"));
            }
        });
    }

    @Override
    public void onReady(String name) {
        ui.post(new Runnable() {
            @Override public void run() {
                topSub.setText(t("已连接"));
                load();
            }
        });
    }

    @Override public void onSnapshot(JSONObject snapshot) { }
    @Override public void onAddrs() { }
    @Override public void onToast(final String message) {
        ui.post(new Runnable() { @Override public void run() { toast(friendly(message)); } });
    }
    @Override public void onFatal(final String message) {
        ui.post(new Runnable() {
            @Override public void run() {
                topSub.setText(t("连接已断开"));
                toast(friendly(message));
            }
        });
    }
}
