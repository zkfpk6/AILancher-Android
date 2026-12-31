package chinggu.pcremote;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** 采样历史：按天浏览 → 采样列表 → 单条详情（服务/进程明细）；清空当天 / 全部。 */
public class HistoryActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";

    private Target target;
    private ControlClient client;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView topSub, topTitle;
    private JSONArray days;
    private JSONArray records;
    private String currentDay = "";
    private boolean loading;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.apply(this);
        Theme.sync(this);
        target = Target.parse(getIntent().getStringExtra(EXTRA_URL));
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        build();
        if (target == null) { toast(t("参数无效")); return; }
        client = new ControlClient(this, target, this);
        client.start();
    }

    @Override
    protected void onDestroy() {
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
            @Override public void onClick(View v) {
                if (!currentDay.isEmpty()) { currentDay = ""; records = null; render(); }
                else finish();
            }
        }));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        topTitle = Ui.title(this, t("采样历史"), 19, Ui.TEXT);
        col.addView(topTitle);
        topSub = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        topSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(topSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        bar.addView(Ui.iconButton(this, R.drawable.ic_refresh, Ui.MUTED, 42f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (currentDay.isEmpty()) loadDays(); else loadDay(currentDay);
            }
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

    private void loadDays() {
        if (client == null || !client.isReady() || loading) return;
        loading = true;
        client.request("history", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                loading = false;
                if (!ok || data == null) { toast(t("读取失败") + "：" + friendly(error)); return; }
                days = data.optJSONArray("days");
                render();
            }
        }, 20000);
    }

    private void loadDay(final String day) {
        if (client == null || !client.isReady() || loading) return;
        loading = true;
        try {
            JSONObject o = new JSONObject();
            o.put("day", day);
            client.request("history-day", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    loading = false;
                    if (!ok || data == null) { toast(t("读取失败") + "：" + friendly(error)); return; }
                    records = data.optJSONArray("records");
                    render();
                }
            }, 30000);
        } catch (Exception e) { loading = false; }
    }

    private void clearDay(final String day) {
        try {
            JSONObject o = new JSONObject();
            if (day != null && !day.isEmpty()) o.put("day", day);
            client.request("history-clear", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    if (!ok) { toast(t("操作失败") + "：" + friendly(error)); return; }
                    toast(t("已清空"));
                    if (day == null || day.isEmpty()) { days = null; records = null; currentDay = ""; loadDays(); }
                    else loadDay(day);
                }
            });
        } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
    }

    private void render() {
        if (content == null) return;
        content.removeAllViews();
        scroll.scrollTo(0, 0);
        if (currentDay.isEmpty()) {
            topTitle.setText(t("采样历史"));
            if (days == null) {
                LinearLayout wait = Ui.card(this);
                wait.setGravity(Gravity.CENTER);
                wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 40), Ui.dp(this, 18), Ui.dp(this, 40));
                wait.addView(Ui.text(this, t("正在读取…"), 14, Ui.MUTED, false));
                content.addView(wait, lpTop(16));
                return;
            }
            LinearLayout head = Ui.row(this);
            head.addView(Ui.sectionLabel(this, t("按天")), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            head.addView(Ui.textButton(this, t("清空全部"), new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.confirm(HistoryActivity.this, t("清空全部采样历史"), t("不可恢复"), t("清空"), new Runnable() {
                        @Override public void run() { clearDay(""); }
                    });
                }
            }));
            content.addView(head);
            if (days.length() == 0) {
                LinearLayout empty = Ui.card(this);
                empty.setGravity(Gravity.CENTER);
                empty.setPadding(Ui.dp(this, 18), Ui.dp(this, 34), Ui.dp(this, 18), Ui.dp(this, 34));
                empty.addView(Ui.text(this, t("暂无采样历史"), 14, Ui.MUTED, false));
                content.addView(empty, lpTop(12));
                return;
            }
            for (int i = 0; i < days.length(); i++) {
                final JSONObject d = days.optJSONObject(i);
                if (d == null) continue;
                final String date = d.optString("date", "");
                LinearLayout c = Ui.cardClickable(this, new View.OnClickListener() {
                    @Override public void onClick(View v) { currentDay = date; records = null; render(); loadDay(date); }
                });
                LinearLayout row = Ui.row(this);
                row.addView(Ui.icon(this, R.drawable.ic_layers, 18, Ui.PRIMARY));
                LinearLayout col = new LinearLayout(this);
                col.setOrientation(LinearLayout.VERTICAL);
                TextView tv = Ui.title(this, date, 15.5f, Ui.TEXT);
                col.addView(tv);
                TextView sv = Ui.text(this, bytes(d.optLong("sizeBytes", 0)), 11.5f, Ui.FAINT, false);
                sv.setPadding(0, Ui.dp(this, 4), 0, 0);
                col.addView(sv);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                clp.leftMargin = Ui.dp(this, 12);
                row.addView(col, clp);
                row.addView(Ui.icon(this, R.drawable.ic_chevron, 18, Ui.FAINT));
                c.addView(row);
                content.addView(c, lpTop(10));
            }
            return;
        }

        topTitle.setText(currentDay);
        LinearLayout head = Ui.row(this);
        head.addView(Ui.textButton(this, "← " + t("全部日期"), new View.OnClickListener() {
            @Override public void onClick(View v) { currentDay = ""; records = null; render(); loadDays(); }
        }));
        head.addView(Ui.hspace(this, 6));
        head.addView(Ui.textButton(this, t("清空当天"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                Ui.confirm(HistoryActivity.this, t("清空当天采样历史"), currentDay, t("清空"), new Runnable() {
                    @Override public void run() { clearDay(currentDay); }
                });
            }
        }));
        content.addView(head);

        if (records == null) {
            LinearLayout wait = Ui.card(this);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 34), Ui.dp(this, 18), Ui.dp(this, 34));
            wait.addView(Ui.text(this, t("正在读取…"), 14, Ui.MUTED, false));
            content.addView(wait, lpTop(12));
            return;
        }
        if (records.length() == 0) {
            LinearLayout empty = Ui.card(this);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Ui.dp(this, 18), Ui.dp(this, 34), Ui.dp(this, 18), Ui.dp(this, 34));
            empty.addView(Ui.text(this, t("这天没有采样记录"), 14, Ui.MUTED, false));
            content.addView(empty, lpTop(12));
            return;
        }
        final SimpleDateFormat hms = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        for (int i = records.length() - 1; i >= 0; i--) {
            final JSONObject r = records.optJSONObject(i);
            if (r == null) continue;
            LinearLayout c = Ui.cardClickable(this, new View.OnClickListener() {
                @Override public void onClick(View v) { showRecord(r); }
            });
            LinearLayout row = Ui.row(this);
            TextView time = Ui.text(this, hms.format(new Date(r.optLong("ts", 0))), 14, Ui.PRIMARY, true);
            row.addView(time, new LinearLayout.LayoutParams(Ui.dp(this, 74), ViewGroup.LayoutParams.WRAP_CONTENT));
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            String line = t("CPU") + " " + pct(r.optDouble("cpu", 0)) + " · " + t("内存") + " " + pct(r.optDouble("memPct", 0));
            JSONObject gpu = r.optJSONObject("gpu");
            if (gpu != null) line += " · GPU " + pct(gpu.optDouble("threeD", 0));
            col.addView(Ui.text(this, line, 12.5f, Ui.TEXT, false));
            JSONArray svcs = r.optJSONArray("services");
            String sub = bytes(r.optLong("memUsed", 0)) + " / " + bytes(r.optLong("memTotal", 0));
            if (svcs != null) sub += " · " + t("服务") + " " + svcs.length();
            TextView stv = Ui.text(this, sub, 11, Ui.FAINT, false);
            stv.setPadding(0, Ui.dp(this, 4), 0, 0);
            col.addView(stv);
            row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            row.addView(Ui.icon(this, R.drawable.ic_chevron, 16, Ui.FAINT));
            c.addView(row);
            content.addView(c, lpTop(8));
        }
    }

    private void showRecord(JSONObject r) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(Ui.round(this, Ui.SURFACE_3, 28, 0, 0));
        shell.setPadding(Ui.dp(this, 22), Ui.dp(this, 20), Ui.dp(this, 22), Ui.dp(this, 16));

        final SimpleDateFormat full = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault());
        shell.addView(Ui.title(this, full.format(new Date(r.optLong("ts", 0))), 19, Ui.TEXT));

        ScrollView sc = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 6));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 420));
        slp.topMargin = Ui.dp(this, 6);

        row2(body, t("CPU"), pct(r.optDouble("cpu", 0)) + temp(r.optDouble("cpuTemp", 0)));
        row2(body, t("内存"), bytes(r.optLong("memUsed", 0)) + " / " + bytes(r.optLong("memTotal", 0)) + " (" + pct(r.optDouble("memPct", 0)) + ")");
        JSONObject gpu = r.optJSONObject("gpu");
        if (gpu != null) {
            String g = pct(gpu.optDouble("threeD", 0)) + " · " + bytes(gpu.optLong("memUsed", 0)) + " / " + bytes(gpu.optLong("memTotal", 0));
            row2(body, t("显卡"), g);
        }
        JSONArray svcs = r.optJSONArray("services");
        if (svcs != null && svcs.length() > 0) {
            TextView sh = Ui.sectionLabel(this, t("服务明细"));
            sh.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
            body.addView(sh);
            for (int i = 0; i < svcs.length(); i++) {
                JSONObject s = svcs.optJSONObject(i);
                if (s == null) continue;
                row2(body, s.optString("name", s.optString("id", "")),
                        t("CPU") + " " + pct(s.optDouble("cpu", 0)) + " · " + bytes(s.optLong("mem", 0)));
            }
        }
        JSONArray procs = r.optJSONArray("topProcs");
        if (procs != null && procs.length() > 0) {
            TextView ph = Ui.sectionLabel(this, t("占用最高的进程"));
            ph.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 4));
            body.addView(ph);
            for (int i = 0; i < procs.length(); i++) {
                JSONObject p = procs.optJSONObject(i);
                if (p == null) continue;
                row2(body, p.optString("name", "?"), t("CPU") + " " + pct(p.optDouble("cpu", 0)) + " · " + bytes(p.optLong("mem", 0)));
            }
        }
        sc.addView(body, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        shell.addView(sc, slp);

        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.END);
        actions.addView(Ui.textButton(this, t("关闭"), new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        }));
        shell.addView(actions);

        d.setContentView(shell);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(this, 360), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
        }
        d.show();
    }

    private void row2(LinearLayout parent, String label, String value) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        TextView lv = Ui.text(this, label, 12, Ui.FAINT, false);
        lv.setSingleLine(true);
        lv.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(lv, new LinearLayout.LayoutParams(Ui.dp(this, 92), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView vv = Ui.text(this, value, 12, Ui.TEXT, true);
        vv.setGravity(Gravity.END);
        vv.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
        r.addView(vv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
    }

    private String temp(double v) { return v > 0 ? String.format(Locale.US, " · %.0f°C", v) : ""; }

    private String pct(double v) { return String.format(Locale.US, "%.0f%%", Math.max(0, v)); }

    private String bytes(long b) {
        if (b <= 0) return "0 B";
        double v = b;
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(Locale.US, i == 0 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    private String friendly(String e) {
        if (e == null || e.isEmpty()) return t("未知错误");
        if (e.startsWith("host-unavailable")) return t("Windows 未开启远程控制");
        if (e.startsWith("bad-day")) return t("日期格式无效");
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
                loadDays();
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
