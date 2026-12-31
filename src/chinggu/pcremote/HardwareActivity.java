package chinggu.pcremote;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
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

/** 硬件信息（Android）：与Windows同一份 HwInfo，只读查看 + 复制概要 + 重新采集。 */
public class HardwareActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";

    private Target target;
    private ControlClient client;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView topSub;
    private JSONObject info;
    private String summary = "";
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
        render();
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
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.title(this, t("硬件信息"), 19, Ui.TEXT));
        topSub = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        topSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(topSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        bar.addView(Ui.iconButton(this, R.drawable.ic_refresh, Ui.PRIMARY, 42f, new View.OnClickListener() {
            @Override public void onClick(View v) { load(true); }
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

    private void load(final boolean force) {
        if (client == null || !client.isReady() || loading) return;
        loading = true;
        try {
            JSONObject o = new JSONObject();
            o.put("force", force);
            client.request("hardware", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    loading = false;
                    if (!ok || data == null) { toast(t("采集失败") + "：" + friendly(error)); return; }
                    info = data.optJSONObject("info");
                    summary = data.optString("summary", "");
                    render();
                    if (force) toast(t("已重新采集"));
                }
            }, 90000);
        } catch (Exception e) { loading = false; }
    }

    private void render() {
        if (content == null) return;
        content.removeAllViews();
        if (info == null) {
            LinearLayout wait = Ui.card(this);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 42), Ui.dp(this, 18), Ui.dp(this, 42));
            wait.addView(Ui.text(this, t("正在采集硬件信息…"), 14, Ui.MUTED, false));
            content.addView(wait, lpTop(16));
            return;
        }

        LinearLayout acts = Ui.row(this);
        acts.addView(Ui.button(this, R.drawable.ic_copy, t("复制概要"), Ui.BTN_TONAL, new View.OnClickListener() {
            @Override public void onClick(View v) { Ui.copy(HardwareActivity.this, "hardware", summary); }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f));
        acts.addView(Ui.hspace(this, 8));
        acts.addView(Ui.button(this, R.drawable.ic_refresh, t("重新采集"), Ui.BTN_OUTLINED, new View.OnClickListener() {
            @Override public void onClick(View v) { load(true); }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f));
        content.addView(acts, lpTop(8));

        String name = info.optString("computerName", "");
        if (!name.isEmpty()) {
            TextView cn = Ui.text(this, name, 12.5f, Ui.FAINT, false);
            cn.setPadding(0, Ui.dp(this, 12), 0, 0);
            content.addView(cn);
        }

        // 系统
        JSONObject sys = info.optJSONObject("system");
        if (sys != null) {
            LinearLayout c = section(t("系统"));
            kv(c, t("操作系统"), join(" ", sys.optString("name", ""), sys.optString("edition", "")));
            kv(c, t("版本"), join(" ", sys.optString("displayVersion", ""), sys.optString("build", "")).trim());
            kv(c, t("架构"), sys.optString("architecture", ""));
            kv(c, t("设备"), join(" ", sys.optString("manufacturer", ""), sys.optString("model", "")).trim());
            String total = bytes(sys.optLong("totalMemoryBytes", 0));
            kv(c, t("安装内存"), total);
            finishSection(c);
        }

        // 处理器
        JSONObject cpu = info.optJSONObject("cpu");
        if (cpu != null) {
            LinearLayout c = section(t("处理器"));
            kv(c, t("型号"), cpu.optString("name", cpu.optString("rawName", "")));
            kv(c, t("厂商"), cpu.optString("manufacturer", ""));
            int cores = cpu.optInt("cores", 0), threads = cpu.optInt("threads", 0);
            if (cores > 0 || threads > 0) kv(c, t("核心"), cores + " " + t("核") + " / " + threads + " " + t("线程"));
            int mhz = cpu.optInt("maxClockMhz", 0);
            if (mhz > 0) kv(c, t("最高频率"), String.format(Locale.US, "%.2f GHz", mhz / 1000.0));
            int l3 = cpu.optInt("l3CacheKb", 0);
            if (l3 > 0) kv(c, t("L3 缓存"), (l3 >= 1024 ? String.format(Locale.US, "%.1f MB", l3 / 1024.0) : l3 + " KB"));
            kv(c, t("插槽"), cpu.optString("socket", ""));
            kv(c, t("核心代号"), cpu.optString("codename", ""));
            kv(c, t("制程"), cpu.optString("process", ""));
            finishSection(c);
        }

        // 显卡
        JSONObject gpu = info.optJSONObject("gpu");
        if (gpu != null) {
            LinearLayout c = section(t("显卡"));
            kv(c, t("型号"), gpu.optString("name", ""));
            kv(c, t("厂商"), gpu.optString("vendor", ""));
            kv(c, t("核心"), gpu.optString("chip", ""));
            long mem = gpu.optLong("memoryTotalBytes", 0);
            if (mem > 0) kv(c, t("显存"), bytes(mem));
            kv(c, t("显存类型"), gpu.optString("memoryType", ""));
            int bw = gpu.optInt("busWidth", 0);
            if (bw > 0) kv(c, t("位宽"), bw + " bit");
            int cc = gpu.optInt("cores", 0);
            if (cc > 0) kv(c, t("流处理器"), String.valueOf(cc));
            double pl = gpu.optDouble("powerLimitW", 0);
            if (pl > 0) kv(c, t("功耗上限"), String.format(Locale.US, "%.0f W", pl));
            kv(c, t("驱动版本"), gpu.optString("driverVersion", ""));
            kv(c, t("计算能力"), gpu.optString("computeCap", ""));
            finishSection(c);
        }

        // 主板
        JSONObject board = info.optJSONObject("board");
        if (board != null) {
            LinearLayout c = section(t("主板"));
            kv(c, t("型号"), join(" ", board.optString("manufacturer", ""), board.optString("product", "")).trim());
            kv(c, t("版本"), board.optString("version", ""));
            kv(c, t("芯片组"), board.optString("chipset", ""));
            kv(c, t("BIOS 厂商"), board.optString("biosVendor", ""));
            kv(c, t("BIOS 版本"), join(" ", board.optString("biosVersion", ""), board.optString("biosDate", "")).trim());
            finishSection(c);
        }

        // 内存
        JSONObject memInfo = info.optJSONObject("memory");
        if (memInfo != null) {
            LinearLayout c = section(t("内存"));
            kv(c, t("总容量"), bytes(memInfo.optLong("totalBytes", 0)));
            int cnt = memInfo.optInt("moduleCount", 0);
            if (cnt > 0) kv(c, t("插槽"), cnt + " / " + cnt);
            int speed = memInfo.optInt("speedMtS", 0);
            if (speed > 0) kv(c, t("频率"), speed + " MT/s");
            kv(c, t("代际"), memInfo.optString("generation", ""));
            kv(c, t("通道"), memInfo.optString("channel", ""));
            JSONArray mods = memInfo.optJSONArray("modules");
            if (mods != null) {
                for (int i = 0; i < mods.length(); i++) {
                    JSONObject m = mods.optJSONObject(i);
                    if (m == null) continue;
                    String line = bytes(m.optLong("capacityBytes", 0));
                    if (m.optInt("speedMtS", 0) > 0) line += " · " + m.optInt("speedMtS", 0) + " MT/s";
                    if (!m.optString("manufacturer", "").isEmpty()) line += " · " + m.optString("manufacturer", "");
                    if (!m.optString("partNumber", "").isEmpty()) line += " · " + m.optString("partNumber", "");
                    kv(c, m.optString("slot", "#" + (i + 1)), line);
                }
            }
            finishSection(c);
        }

        // 显示器
        JSONArray mons = info.optJSONArray("monitors");
        if (mons != null && mons.length() > 0) {
            LinearLayout c = section(t("显示器"));
            for (int i = 0; i < mons.length(); i++) {
                JSONObject m = mons.optJSONObject(i);
                if (m == null) continue;
                StringBuilder sb = new StringBuilder(m.optString("name", "Monitor"));
                double inch = m.optDouble("sizeInch", 0);
                if (inch > 0) sb.append(String.format(Locale.US, " · %.1f\"", inch));
                if (!m.optString("resolution", "").isEmpty()) sb.append(" · ").append(m.optString("resolution", ""));
                if (m.optInt("refreshRate", 0) > 0) sb.append(" · ").append(m.optInt("refreshRate", 0)).append(" Hz");
                kv(c, t("显示器") + " " + (i + 1), sb.toString());
            }
            finishSection(c);
        }

        // 磁盘
        JSONArray disks = info.optJSONArray("disks");
        if (disks != null && disks.length() > 0) {
            LinearLayout c = section(t("存储设备"));
            for (int i = 0; i < disks.length(); i++) {
                JSONObject d = disks.optJSONObject(i);
                if (d == null) continue;
                StringBuilder sb = new StringBuilder(d.optString("model", "Disk"));
                if (d.optLong("sizeBytes", 0) > 0) sb.append(" · ").append(bytes(d.optLong("sizeBytes", 0)));
                if (!d.optString("media", "").isEmpty()) sb.append(" · ").append(d.optString("media", ""));
                String dl = d.optString("driveLetter", "");
                if (!dl.isEmpty()) sb.append(" · ").append(dl);
                kv(c, t("磁盘") + " " + (i + 1), sb.toString());
            }
            finishSection(c);
        }
    }

    private LinearLayout section(String title) {
        TextView s = Ui.sectionLabel(this, title);
        s.setPadding(0, Ui.dp(this, 20), 0, 0);
        content.addView(s);
        return Ui.card(this);
    }

    private void finishSection(LinearLayout card) {
        if (card.getChildCount() == 0) {
            card.addView(Ui.text(this, "—", 13, Ui.MUTED, false));
        }
        content.addView(card, lpTop(8));
    }

    private void kv(LinearLayout parent, String label, String value) {
        if (value == null) return;
        String v = value.trim();
        if (v.isEmpty() || "—".equals(v) || "0 B".equals(v)) return;
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 6), 0, Ui.dp(this, 6));
        TextView lv = Ui.text(this, label, 12, Ui.FAINT, false);
        r.addView(lv, new LinearLayout.LayoutParams(Ui.dp(this, 88), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView vv = Ui.text(this, v, 12.5f, Ui.TEXT, true);
        vv.setGravity(Gravity.END);
        r.addView(vv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        parent.addView(r);
    }

    private String join(String a, String b, String c) {
        StringBuilder sb = new StringBuilder();
        for (String s : new String[]{a, b, c}) {
            if (s != null && !s.trim().isEmpty()) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(s.trim());
            }
        }
        return sb.toString();
    }

    private String bytes(long b) {
        if (b <= 0) return "";
        double v = b;
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(Locale.US, i == 0 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    private String friendly(String e) {
        if (e == null || e.isEmpty()) return t("未知错误");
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
                load(false);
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
