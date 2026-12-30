package chinggu.pcremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * AILancher 手机控制台（F-26）。
 *
 * 结构参考 Alma 安卓端的分区与交互，但产品本体是 AILancher：
 * 概览 / 服务 / 资源 / 远程 / 设置。所有数据来自 PC 端 AILancher 的 ctl 协议，
 * 远程画面只是其中一个页，不再把整个手机端做成单一远控器。
 */
public class DashboardActivity extends Activity implements ControlClient.Listener {

    public static final String EXTRA_URL = "url";

    private static final String TAB_HOME = "home";
    private static final String TAB_SERVICES = "services";
    private static final String TAB_RES = "resources";
    private static final String TAB_REMOTE = "remote";
    private static final String TAB_SETTINGS = "settings";

    private Target target;
    private ControlClient client;
    private JSONObject snap;
    private AlertDialog serviceDialog;
    private String tab = TAB_HOME;
    private String query = "";
    private String filter = "all";
    private String sort = "cpu";
    private String stateText = "连接中…";
    private boolean stateReady;
    private boolean destroyed;
    private volatile List<EndpointSelector.Pick> endpointPicks = Collections.emptyList();
    private volatile boolean endpointProbeRunning;
    private volatile long endpointProbeAt;

    private LinearLayout root;
    private TextView hostTitle;
    private TextView hostSub;
    private TextView statusDot;
    private TextView statusLabel;
    private LinearLayout tabRow;
    private ScrollView scroll;
    private LinearLayout content;
    private final Handler poller = new Handler(Looper.getMainLooper());

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            if (destroyed) return;
            if (client != null && client.isReady()) client.snapshot();
            poller.postDelayed(this, 4000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        target = Target.parse(getIntent().getStringExtra(EXTRA_URL));
        if (target == null) {
            Toast.makeText(this, "配对链接无效", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        buildShell();
        if (savedInstanceState != null) {
            String t = savedInstanceState.getString("tab", TAB_HOME);
            if (t != null) tab = t;
            query = savedInstanceState.getString("query", "");
            filter = savedInstanceState.getString("filter", "all");
            sort = savedInstanceState.getString("sort", "cpu");
        }
        client = new ControlClient(this, target, this);
        client.start();
        selectTab(tab, false);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        destroyed = false;
        if (client == null) {
            client = new ControlClient(this, target, this);
            client.start();
        }
        poller.removeCallbacks(poll);
        poller.postDelayed(poll, 1200);
    }

    @Override
    protected void onPause() {
        super.onPause();
        poller.removeCallbacks(poll);
        // 打开远程页/切到后台时释放控制连接，避免 PC 端为一条纯控制链路持续抓屏。
        if (!isChangingConfigurations() && client != null) {
            client.stop();
            client = null;
        }
    }

    @Override
    protected void onDestroy() {
        destroyed = true;
        poller.removeCallbacks(poll);
        if (client != null) client.stop();
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        outState.putString("tab", tab);
        outState.putString("query", query);
        outState.putString("filter", filter);
        outState.putString("sort", sort);
    }

    /* ------------------------------------------------------------ 外壳 */

    private void buildShell() {
        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 10));
        root.addView(top);

        TextView back = Ui.centered(this, "‹", 30, Ui.TEXT, false);
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 42)));

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        hostTitle = Ui.text(this, "AILancher", 17, Ui.TEXT, true);
        hostSub = Ui.text(this, target.display, 11, Ui.MUTED, false);
        hostSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        titles.addView(hostTitle);
        titles.addView(hostSub);
        top.addView(titles, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        statusDot = new TextView(this);
        statusDot.setBackground(Ui.circle(this, 0xFF3A4150, 0));
        top.addView(statusDot, new LinearLayout.LayoutParams(Ui.dp(this, 7), Ui.dp(this, 7)));

        statusLabel = Ui.text(this, "连接中…", 10.5f, Ui.MUTED, false);
        statusLabel.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 8), 0);
        top.addView(statusLabel);

        TextView refresh = Ui.centered(this, "↻", 19, Ui.TEXT, false);
        refresh.setBackground(Ui.circle(this, Ui.SURFACE_2, Ui.STROKE));
        refresh.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                client.snapshot();
                toast("正在刷新…");
            }
        });
        top.addView(refresh, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        TextView more = Ui.centered(this, "⋯", 20, Ui.MUTED, false);
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMore(); }
        });
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 34));
        mlp.leftMargin = Ui.dp(this, 4);
        top.addView(more, mlp);

        tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        tabRow.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), Ui.dp(this, 8));
        root.addView(tabRow);

        scroll = new ScrollView(this);
        scroll.setBackgroundColor(Ui.BG);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 18), Ui.dp(this, 6), Ui.dp(this, 18), Ui.dp(this, 28));
        scroll.addView(content, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        buildTabs();
    }

    private void buildTabs() {
        tabRow.removeAllViews();
        final String[] ids = {TAB_HOME, TAB_SERVICES, TAB_RES, TAB_REMOTE, TAB_SETTINGS};
        String[] labels = {"概览", "服务", "资源", "远程", "设置"};
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            TextView t = Ui.centered(this, labels[i], 12.5f, id.equals(tab) ? Ui.ON_ACCENT : Ui.MUTED, id.equals(tab));
            t.setBackground(Ui.pill(this, id.equals(tab) ? Ui.ACCENT : 0x0014161B,
                    id.equals(tab) ? 0 : Ui.STROKE));
            t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { selectTab(id, true); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, Ui.dp(this, 34), 1f);
            lp.rightMargin = i == ids.length - 1 ? 0 : Ui.dp(this, 5);
            tabRow.addView(t, lp);
        }
    }

    private void selectTab(String id, boolean rerender) {
        tab = id;
        buildTabs();
        if (rerender) render();
    }

    /* ------------------------------------------------------------ 状态回调 */

    @Override
    public void onState(String state, String detail) {
        stateReady = "ready".equals(state);
        stateText = detail == null ? "" : detail;
        if (statusLabel != null) {
            statusLabel.setText(stateReady ? "已连接" : "连接中…");
            statusLabel.setTextColor(stateReady ? Ui.ACCENT : Ui.MUTED);
        }
        if (statusDot != null) {
            statusDot.setBackground(Ui.circle(this, stateReady ? Ui.ACCENT : 0xFF3A4150, 0));
        }
    }

    @Override
    public void onReady(String host) {
        stateReady = true;
        if (hostTitle != null) hostTitle.setText("AILancher");
        if (hostSub != null && !TextUtils.isEmpty(host)) hostSub.setText(host);
        if (!TextUtils.isEmpty(host)) Prefs.rename(this, target.url, host);
        if (statusLabel != null) {
            statusLabel.setText("已连接");
            statusLabel.setTextColor(Ui.ACCENT);
        }
        if (statusDot != null) statusDot.setBackground(Ui.circle(this, Ui.ACCENT, 0));
        client.snapshot();
    }

    @Override
    public void onSnapshot(JSONObject s) {
        if (s == null) return;
        snap = s;
        stateReady = true;
        String h = s.optString("host", "");
        if (!TextUtils.isEmpty(h)) {
            hostSub.setText(h);
            hostTitle.setText("AILancher");
            Prefs.rename(this, target.url, h);
        }
        render();
    }

    @Override
    public void onAddrs() {
        if (destroyed) return;
        endpointPicks = Collections.emptyList();
        endpointProbeAt = 0;
        if (TAB_SETTINGS.equals(tab)) render();
    }

    @Override
    public void onFatal(String message) {
        new AlertDialog.Builder(this)
                .setTitle("连接已失效")
                .setMessage(message)
                .setPositiveButton("更换电脑", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { finish(); }
                })
                .setNegativeButton("关闭", null)
                .show();
    }

    @Override
    public void onToast(String message) {
        if (!destroyed) toast(message);
    }

    /* ------------------------------------------------------------ 渲染入口 */

    private void render() {
        if (content == null) return;
        int y = scroll.getScrollY();
        content.removeAllViews();
        if (snap == null) {
            content.addView(waitingCard(), top(16));
        } else if (TAB_SERVICES.equals(tab)) {
            renderServices();
        } else if (TAB_RES.equals(tab)) {
            renderResources();
        } else if (TAB_REMOTE.equals(tab)) {
            renderRemote();
        } else if (TAB_SETTINGS.equals(tab)) {
            renderSettings();
        } else {
            renderHome();
        }
        final int yy = y;
        scroll.post(new Runnable() {
            @Override public void run() { scroll.scrollTo(0, yy); }
        });
    }

    private View waitingCard() {
        LinearLayout c = card();
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(this, 18), Ui.dp(this, 34), Ui.dp(this, 18), Ui.dp(this, 34));
        TextView a = Ui.centered(this, "正在读取电脑…", 15, Ui.TEXT, true);
        TextView b = Ui.centered(this, stateText, 11.5f, Ui.MUTED, false);
        b.setPadding(0, Ui.dp(this, 8), 0, 0);
        c.addView(a);
        c.addView(b);
        return c;
    }

    /* ------------------------------------------------------------ 概览 */

    private void renderHome() {
        content.addView(sectionHead("概览", "这台电脑的实时状态"), top(2));
        JSONObject stats = snap.optJSONObject("stats");
        JSONObject counts = snap.optJSONObject("counts");
        String host = snap.optString("host", target.display);
        String version = snap.optString("version", "2.0.0");
        long uptime = (long) snap.optDouble("uptime", 0);

        LinearLayout hero = card();
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF17251F, Ui.SURFACE});
        g.setCornerRadius(Ui.dp(this, 20));
        g.setStroke(Ui.dp(this, 1), 0xFF2C3B33);
        hero.setBackground(g);
        hero.setPadding(Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16));

        LinearLayout topLine = new LinearLayout(this);
        topLine.setOrientation(LinearLayout.HORIZONTAL);
        topLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView kicker = Ui.text(this, "WINDOWS PC · AILANCHER", 9.5f, Ui.ACCENT, true);
        kicker.setLetterSpacing(0.12f);
        topLine.addView(kicker, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView online = Ui.centered(this, "● 在线", 10, Ui.ACCENT, true);
        online.setBackground(Ui.pill(this, 0x1A46C98B, 0x3346C98B));
        online.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
        topLine.addView(online);
        hero.addView(topLine);

        TextView name = Ui.text(this, host, 27, Ui.TEXT, true);
        name.setPadding(0, Ui.dp(this, 12), 0, 0);
        hero.addView(name);

        String os = snap.optString("os", "Windows");
        TextView sub = Ui.text(this, os + "  ·  已开机 " + uptime(uptime) + "  ·  v" + version,
                11.5f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 6), 0, 0);
        hero.addView(sub);

        LinearLayout heroActions = new LinearLayout(this);
        heroActions.setOrientation(LinearLayout.HORIZONTAL);
        heroActions.setPadding(0, Ui.dp(this, 14), 0, 0);
        TextView remote = Ui.centered(this, "打开远程桌面  ›", 12.5f, Ui.ON_ACCENT, true);
        remote.setBackground(Ui.round(this, Ui.ACCENT, 10, 0, 0));
        remote.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        remote.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openRemote(); }
        });
        heroActions.addView(remote, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38)));
        TextView rel = Ui.centered(this, "释放内存", 12.5f, Ui.TEXT, false);
        rel.setBackground(Ui.round(this, Ui.SURFACE_2, 10, Ui.STROKE, 1));
        rel.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        rel.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmRelease(); }
        });
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 38));
        rlp.leftMargin = Ui.dp(this, 8);
        heroActions.addView(rel, rlp);
        hero.addView(heroActions);
        content.addView(hero, top(12));

        double cpu = stats == null ? 0 : stats.optDouble("cpu", 0);
        double memPct = stats == null ? 0 : stats.optDouble("memPct", 0);
        long memUsed = stats == null ? 0 : stats.optLong("memUsed", 0);
        long memTotal = stats == null ? 0 : stats.optLong("memTotal", 0);
        double netDown = stats == null ? 0 : stats.optDouble("netDown", 0);
        double netUp = stats == null ? 0 : stats.optDouble("netUp", 0);
        JSONObject gpu = stats == null ? null : stats.optJSONObject("gpu");
        double gpu3d = gpu == null ? 0 : gpu.optDouble("threeD", 0);
        long gpuMem = gpu == null ? 0 : gpu.optLong("memUsed", 0);
        JSONArray disks = stats == null ? null : stats.optJSONArray("disks");
        JSONObject disk = disks == null || disks.length() == 0 ? null : disks.optJSONObject(0);
        double diskPct = disk == null ? 0 : disk.optDouble("pct", 0);
        long diskFree = disk == null ? 0 : disk.optLong("free", 0);
        long diskTotal = disk == null ? 0 : disk.optLong("total", 0);

        LinearLayout r1 = row();
        r1.addView(statCard("CPU", pct(cpu), (stats == null ? 0 : stats.optInt("cores", 0)) + " 线程 · " +
                (stats == null ? "" : shortName(stats.optString("cpuName", ""))), cpu, Ui.ACCENT), weight(1, 0));
        r1.addView(statCard("内存", pct(memPct), bytes(memUsed) + " / " + bytes(memTotal), memPct, Ui.BLUE),
                weight(1, 8));
        content.addView(r1, top(10));

        LinearLayout r2 = row();
        r2.addView(statCard("GPU", gpu == null ? "—" : pct(gpu3d),
                gpu == null ? "未检测到独显" : shortName(gpu.optString("name", "")) + " · " + bytes(gpuMem), gpu3d, 0xFFB07CF6),
                weight(1, 0));
        r2.addView(statCard("网络", "↓ " + rate(netDown), "↑ " + rate(netUp), -1, 0xFF48C7D8),
                weight(1, 8));
        content.addView(r2, top(8));

        int total = counts == null ? 0 : counts.optInt("total", 0);
        int running = counts == null ? 0 : counts.optInt("running", 0);
        LinearLayout r3 = row();
        r3.addView(statCard("磁盘", bytes(diskFree) + " 可用", bytes(diskTotal) + " · 已用 " + pct(diskPct), diskPct, 0xFFF2A93B),
                weight(1, 0));
        r3.addView(statCard("服务", running + " / " + total, running == total && total > 0 ? "全部运行中" : "有服务未运行",
                total <= 0 ? -1 : running * 100.0 / total, Ui.ACCENT), weight(1, 8));
        content.addView(r3, top(8));

        content.addView(sectionTitle("正在运行", "" + running), top(24));
        JSONArray services = snap.optJSONArray("services");
        int shown = 0;
        if (services != null) {
            for (int i = 0; i < services.length() && shown < 4; i++) {
                JSONObject s = services.optJSONObject(i);
                if (s == null || !"running".equals(s.optString("state"))) continue;
                content.addView(serviceRow(s, true), top(8));
                shown++;
            }
        }
        if (shown == 0) {
            LinearLayout empty = card();
            empty.setPadding(Ui.dp(this, 16), Ui.dp(this, 18), Ui.dp(this, 16), Ui.dp(this, 18));
            empty.addView(Ui.text(this, "没有正在运行的服务", 13, Ui.MUTED, false));
            content.addView(empty, top(8));
        }
    }

    /* ------------------------------------------------------------ 服务 */

    private void renderServices() {
        content.addView(sectionHead("服务", "启停、重启与日志"), top(2));

        LinearLayout searchRow = new LinearLayout(this);
        searchRow.setOrientation(LinearLayout.HORIZONTAL);
        searchRow.setGravity(Gravity.CENTER_VERTICAL);
        final EditText search = new EditText(this);
        search.setSingleLine(true);
        search.setHint("搜索服务名称或 ID");
        search.setText(query);
        search.setTextColor(Ui.TEXT);
        search.setHintTextColor(Ui.FAINT);
        search.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        search.setBackground(Ui.round(this, Ui.SURFACE, 12, Ui.STROKE, 1));
        search.setPadding(Ui.dp(this, 13), 0, Ui.dp(this, 10), 0);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setInputType(InputType.TYPE_CLASS_TEXT);
        search.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_SEARCH || actionId == EditorInfo.IME_ACTION_DONE) {
                    query = search.getText().toString().trim();
                    render();
                    return true;
                }
                return false;
            }
        });
        search.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (s.length() == 0 && !query.isEmpty()) {
                    query = "";
                    render();
                }
            }
        });
        searchRow.addView(search, new LinearLayout.LayoutParams(0, Ui.dp(this, 42), 1f));
        TextView searchBtn = Ui.centered(this, "搜索", 12, Ui.ACCENT, true);
        searchBtn.setBackground(Ui.round(this, Ui.SURFACE_2, 12, Ui.STROKE, 1));
        searchBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                query = search.getText().toString().trim();
                render();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(Ui.dp(this, 54), Ui.dp(this, 42));
        slp.leftMargin = Ui.dp(this, 7);
        searchRow.addView(searchBtn, slp);
        content.addView(searchRow, top(12));

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        String[] fids = {"all", "running", "stopped"};
        String[] flabels = {"全部", "运行中", "已停止"};
        for (int i = 0; i < fids.length; i++) {
            final String id = fids[i];
            TextView t = Ui.centered(this, flabels[i], 11.5f, id.equals(filter) ? Ui.ACCENT : Ui.MUTED,
                    id.equals(filter));
            t.setBackground(Ui.pill(this, id.equals(filter) ? 0x1A46C98B : 0x0014161B,
                    id.equals(filter) ? 0x3346C98B : Ui.STROKE));
            t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { filter = id; render(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 30));
            lp.rightMargin = Ui.dp(this, 6);
            filters.addView(t, lp);
        }
        content.addView(filters, top(10));

        JSONArray services = snap.optJSONArray("services");
        int n = 0;
        if (services != null) {
            for (int i = 0; i < services.length(); i++) {
                JSONObject s = services.optJSONObject(i);
                if (s == null || !matches(s)) continue;
                content.addView(serviceRow(s, false), top(8));
                n++;
            }
        }
        if (n == 0) {
            LinearLayout empty = card();
            empty.setPadding(Ui.dp(this, 16), Ui.dp(this, 20), Ui.dp(this, 16), Ui.dp(this, 20));
            empty.addView(Ui.text(this, query.isEmpty() ? "没有符合条件的服务" : "没有找到“" + query + "”",
                    13, Ui.MUTED, false));
            content.addView(empty, top(10));
        }
        TextView foot = Ui.text(this, "共 " + (services == null ? 0 : services.length()) + " 个服务 · 数据每 4 秒刷新",
                10.5f, Ui.FAINT, false);
        content.addView(foot, top(16));
    }

    private boolean matches(JSONObject s) {
        String st = s.optString("state", "");
        if ("running".equals(filter) && !"running".equals(st)) return false;
        if ("stopped".equals(filter) && !("stopped".equals(st) || "error".equals(st))) return false;
        if (query.isEmpty()) return true;
        String q = query.toLowerCase(Locale.ROOT);
        return s.optString("name", "").toLowerCase(Locale.ROOT).contains(q)
                || s.optString("id", "").toLowerCase(Locale.ROOT).contains(q)
                || s.optString("subtitle", "").toLowerCase(Locale.ROOT).contains(q);
    }

    private View serviceRow(final JSONObject s, boolean compact) {
        final String id = s.optString("id", "");
        String st = s.optString("state", "stopped");
        LinearLayout c = card();
        c.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        TextView icon = Ui.centered(this, first(s.optString("name", "?")), 15, Ui.ACCENT, true);
        icon.setBackground(Ui.round(this, 0xFF1D2B25, 11, 0x3346C98B, 1));
        head.addView(icon, new LinearLayout.LayoutParams(Ui.dp(this, 38), Ui.dp(this, 38)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 11), 0, Ui.dp(this, 6), 0);
        TextView name = Ui.text(this, s.optString("name", id), 14, Ui.TEXT, true);
        String sub = s.optString("subtitle", "");
        if (sub.isEmpty()) sub = id;
        TextView subv = Ui.text(this, sub, 10.5f, Ui.MUTED, false);
        subv.setPadding(0, Ui.dp(this, 3), 0, 0);
        mid.addView(name);
        mid.addView(subv);
        head.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView pill = Ui.centered(this, stateLabel(st), 9.5f, stateColor(st), true);
        pill.setBackground(Ui.pill(this, stateBg(st), stateStroke(st)));
        pill.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        head.addView(pill);
        c.addView(head);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        int port = s.optInt("port", 0);
        StringBuilder sb = new StringBuilder();
        if (port > 0) sb.append("端口 ").append(port);
        if (s.optJSONArray("pids") != null && s.optJSONArray("pids").length() > 0) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append("PID ").append(s.optJSONArray("pids").opt(0));
        }
        if (s.optDouble("cpu", 0) > 0.05) {
            if (sb.length() > 0) sb.append("  ·  ");
            sb.append("CPU ").append(pct(s.optDouble("cpu", 0)));
        }
        if (sb.length() > 0) {
            TextView m = Ui.text(this, sb.toString(), 10.5f, Ui.FAINT, false);
            meta.addView(m, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        } else {
            meta.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
        }
        if (!compact) {
            if ("running".equals(st)) {
                meta.addView(smallAction("停止", Ui.DANGER, new View.OnClickListener() {
                    @Override public void onClick(View v) { confirmService(id, "stop"); }
                }));
                meta.addView(smallAction("重启", Ui.BLUE, new View.OnClickListener() {
                    @Override public void onClick(View v) { doService(id, "restart"); }
                }));
            } else {
                meta.addView(smallAction("启动", Ui.ACCENT, new View.OnClickListener() {
                    @Override public void onClick(View v) { doService(id, "start"); }
                }));
            }
        }
        c.addView(meta, top(9));

        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showService(id); }
        });
        return c;
    }

    private void doService(final String id, final String action) {
        client.service(id, action, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                toast(ok ? actionLabel(action) + "命令已发送" : "操作失败：" + friendly(error));
                if (ok) {
                    // 详情弹窗里没有实时绑定；操作成功后先收起，回到列表看最新状态，避免按钮与状态停留旧值。
                    if (serviceDialog != null) {
                        serviceDialog.dismiss();
                        serviceDialog = null;
                    }
                    poller.postDelayed(new Runnable() {
                        @Override public void run() { client.snapshot(); }
                    }, 900);
                }
            }
        });
    }

    /** 服务配置里是 localhost/127.0.0.1，手机要换成 PC 的地址。 */
    private String serviceWebUrl(JSONObject s) {
        String web = s.optString("web", "");
        if (web.isEmpty()) return null;
        Uri w = Uri.parse(web);
        String scheme = w.getScheme() == null ? "http" : w.getScheme().toLowerCase(Locale.ROOT);
        String host = target.primaryHost();
        if (host == null || host.isEmpty()) return null;
        int port = w.getPort() > 0 ? w.getPort() : s.optInt("port", 0);
        if (port <= 0) return null;
        String path = w.getPath();
        if (path == null || path.isEmpty()) path = "/";
        StringBuilder out = new StringBuilder(scheme).append("://").append(host).append(':').append(port).append(path);
        String query = w.getQuery();
        if (query != null && !query.isEmpty()) out.append('?').append(query);
        return out.toString();
    }

    private void confirmService(final String id, final String action) {
        if ("stop".equals(action)) {
            new AlertDialog.Builder(this)
                    .setTitle("停止服务")
                    .setMessage("停止后该服务的端口和 Web 入口会立即不可用。")
                    .setPositiveButton("停止", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface d, int w) { doService(id, action); }
                    })
                    .setNegativeButton("取消", null)
                    .show();
        } else {
            doService(id, action);
        }
    }

    private void showService(final String id) {
        JSONObject s = findService(id);
        if (s == null) return;
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 18), Ui.dp(this, 8), Ui.dp(this, 18), 0);

        TextView name = Ui.text(this, s.optString("name", id), 20, Ui.TEXT, true);
        body.addView(name);
        TextView sub = Ui.text(this, s.optString("subtitle", id), 11.5f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 4), 0, 0);
        body.addView(sub);

        String st = s.optString("state", "stopped");
        LinearLayout stRow = new LinearLayout(this);
        stRow.setOrientation(LinearLayout.HORIZONTAL);
        stRow.setGravity(Gravity.CENTER_VERTICAL);
        stRow.setPadding(0, Ui.dp(this, 10), 0, 0);
        TextView pill = Ui.centered(this, stateLabel(st), 10, stateColor(st), true);
        pill.setBackground(Ui.pill(this, stateBg(st), stateStroke(st)));
        pill.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
        stRow.addView(pill);
        String meta = "端口 " + s.optInt("port", 0) + "  ·  " + s.optInt("pids_count", s.optJSONArray("pids") == null ? 0 : s.optJSONArray("pids").length()) + " 个进程";
        if (s.optLong("uptime", 0) > 0) meta += "  ·  运行 " + uptime(s.optLong("uptime", 0));
        TextView mv = Ui.text(this, meta, 10.5f, Ui.FAINT, false);
        mv.setPadding(Ui.dp(this, 9), 0, 0, 0);
        stRow.addView(mv);
        body.addView(stRow);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(0, Ui.dp(this, 12), 0, 0);
        if ("running".equals(st)) {
            actions.addView(dialogAction("停止", Ui.DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) { doService(id, "stop"); }
            }), weight(1, 0));
            actions.addView(dialogAction("重启", Ui.BLUE, new View.OnClickListener() {
                @Override public void onClick(View v) { doService(id, "restart"); }
            }), weight(1, 8));
        } else {
            actions.addView(dialogAction("启动", Ui.ACCENT, new View.OnClickListener() {
                @Override public void onClick(View v) { doService(id, "start"); }
            }), weight(1, 0));
        }
        body.addView(actions);

        if (!s.optString("web", "").isEmpty()) {
            final String webUrl = serviceWebUrl(s);
            if (webUrl != null) {
                TextView openWeb = Ui.centered(this, "在手机上打开 Web 页面", 11, Ui.BLUE, true);
                openWeb.setBackground(Ui.round(this, Ui.SURFACE_2, 9, Ui.STROKE, 1));
                openWeb.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
                openWeb.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(webUrl)));
                        } catch (Exception e) {
                            toast("没有可用的浏览器");
                        }
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(this, 8);
                body.addView(openWeb, lp);
            }
        }

        body.addView(sectionTitle("日志", "最近 200 行"), top(14));
        final TextView logs = Ui.text(this, "正在读取日志…", 10.5f, 0xFFB8C0CF, false);
        logs.setTypeface(android.graphics.Typeface.MONOSPACE);
        logs.setLineSpacing(Ui.dp(this, 3), 1f);
        ScrollView logScroll = new ScrollView(this);
        logScroll.setBackground(Ui.round(this, 0xFF090A0D, 10, Ui.STROKE, 1));
        logScroll.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        logScroll.addView(logs);
        body.addView(logScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 150)));

        TextView refreshLogs = Ui.text(this, "刷新日志", 11, Ui.ACCENT, false);
        refreshLogs.setPadding(0, Ui.dp(this, 8), 0, 0);
        body.addView(refreshLogs);

        final JSONArray fields = s.optJSONArray("fields");
        if (fields != null && fields.length() > 0) {
            body.addView(sectionTitle("配置项", fields.length() + " 项 · 只读"), top(14));
            LinearLayout fl = new LinearLayout(this);
            fl.setOrientation(LinearLayout.VERTICAL);
            int count = Math.min(fields.length(), 18);
            for (int i = 0; i < count; i++) {
                JSONObject f = fields.optJSONObject(i);
                if (f == null) continue;
                LinearLayout r = new LinearLayout(this);
                r.setOrientation(LinearLayout.HORIZONTAL);
                r.setPadding(0, Ui.dp(this, 5), 0, Ui.dp(this, 5));
                TextView k = Ui.text(this, f.optString("label", f.optString("key", "")), 10.5f, Ui.MUTED, false);
                r.addView(k, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                String v = f.optString("default", "");
                if (v.isEmpty()) v = "—";
                TextView val = Ui.text(this, v, 10.5f, Ui.TEXT, false);
                val.setMaxLines(1);
                val.setEllipsize(TextUtils.TruncateAt.END);
                r.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.2f));
                fl.addView(r);
            }
            body.addView(fl);
        }

        ScrollView outer = new ScrollView(this);
        outer.addView(body);
        final AlertDialog dialog = new AlertDialog.Builder(this)
                .setView(outer)
                .setNegativeButton("关闭", null)
                .create();
        serviceDialog = dialog;
        dialog.setOnDismissListener(new DialogInterface.OnDismissListener() {
            @Override public void onDismiss(DialogInterface d) {
                if (serviceDialog == dialog) serviceDialog = null;
            }
        });
        refreshLogs.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                client.logs(id, 0, new ControlClient.Callback() {
                    @Override public void onResult(boolean ok, JSONObject data, String error) {
                        if (!ok) { logs.setText("读取失败：" + friendly(error)); return; }
                        JSONArray lines = data == null ? null : data.optJSONArray("lines");
                        if (lines == null || lines.length() == 0) { logs.setText("暂无日志"); return; }
                        StringBuilder sb = new StringBuilder();
                        int start = Math.max(0, lines.length() - 200);
                        for (int i = start; i < lines.length(); i++) sb.append(lines.optString(i, "")).append('\n');
                        logs.setText(sb.toString());
                    }
                });
            }
        });
        dialog.show();
        refreshLogs.performClick();
    }

    /* ------------------------------------------------------------ 资源 */

    private void renderResources() {
        content.addView(sectionHead("资源", "进程与硬件实时占用"), top(2));
        JSONObject stats = snap.optJSONObject("stats");
        if (stats != null) {
            LinearLayout strip = card();
            strip.setOrientation(LinearLayout.HORIZONTAL);
            strip.setGravity(Gravity.CENTER_VERTICAL);
            strip.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
            strip.addView(miniStat("CPU", pct(stats.optDouble("cpu", 0)), Ui.ACCENT), weight(1, 0));
            strip.addView(miniStat("内存", pct(stats.optDouble("memPct", 0)), Ui.BLUE), weight(1, 0));
            strip.addView(miniStat("网络", rate(stats.optDouble("netDown", 0)), 0xFF48C7D8), weight(1, 0));
            content.addView(strip, top(12));
        }

        LinearLayout sorts = new LinearLayout(this);
        sorts.setOrientation(LinearLayout.HORIZONTAL);
        String[] ids = {"cpu", "mem", "net", "disk"};
        String[] labels = {"CPU", "内存", "网络", "磁盘"};
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            TextView t = Ui.centered(this, labels[i], 11.5f, id.equals(sort) ? Ui.ACCENT : Ui.MUTED,
                    id.equals(sort));
            t.setBackground(Ui.pill(this, id.equals(sort) ? 0x1A46C98B : 0x0014161B,
                    id.equals(sort) ? 0x3346C98B : Ui.STROKE));
            t.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
            t.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { sort = id; render(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 30));
            lp.rightMargin = Ui.dp(this, 6);
            sorts.addView(t, lp);
        }
        content.addView(sorts, top(12));

        JSONArray arr = snap.optJSONArray("procs");
        List<JSONObject> procs = new ArrayList<JSONObject>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p != null) procs.add(p);
            }
        }
        Collections.sort(procs, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject a, JSONObject b) {
                return Double.compare(val(b), val(a));
            }
            private double val(JSONObject o) {
                if ("mem".equals(sort)) return o.optDouble("mem", 0);
                if ("net".equals(sort)) return o.optDouble("netDown", 0) + o.optDouble("netUp", 0);
                if ("disk".equals(sort)) return o.optDouble("disk", 0);
                return o.optDouble("cpu", 0);
            }
        });

        for (int i = 0; i < procs.size(); i++) {
            final JSONObject p = procs.get(i);
            content.addView(procRow(p, i + 1), top(6));
        }
        content.addView(Ui.text(this, "最多显示 CPU 前 80 个进程 · 长按结束进程", 10, Ui.FAINT, false), top(14));
    }

    private View procRow(final JSONObject p, int rank) {
        LinearLayout c = card();
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));

        TextView rankV = Ui.centered(this, String.valueOf(rank), 9.5f, Ui.FAINT, false);
        c.addView(rankV, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 30)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        String name = p.optString("name", "?");
        String svc = p.optString("svc", "");
        TextView n = Ui.text(this, name, 12.5f, Ui.TEXT, false);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        String sub = "PID " + p.optInt("pid", 0);
        if (!svc.isEmpty()) sub += "  ·  " + svc;
        TextView s = Ui.text(this, sub, 9.5f, Ui.FAINT, false);
        s.setPadding(0, Ui.dp(this, 2), 0, 0);
        mid.addView(n);
        mid.addView(s);
        c.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        String sortText;
        if ("mem".equals(sort)) sortText = bytes(p.optLong("mem", 0));
        else if ("net".equals(sort)) sortText = rate(p.optDouble("netDown", 0));
        else if ("disk".equals(sort)) sortText = rate(p.optDouble("disk", 0));
        else sortText = pct(p.optDouble("cpu", 0));
        TextView v = Ui.text(this, sortText, 11, "mem".equals(sort) ? Ui.BLUE : Ui.ACCENT, true);
        c.addView(v);
        c.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View view) { confirmKill(p); return true; }
        });
        c.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmKill(p); }
        });
        return c;
    }

    private void confirmKill(final JSONObject p) {
        final String name = p.optString("name", "?");
        final int pid = p.optInt("pid", 0);
        new AlertDialog.Builder(this)
                .setTitle("结束进程")
                .setMessage(name + "（PID " + pid + "）会被强制结束，未保存的数据可能丢失。")
                .setPositiveButton("结束", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        client.kill(pid, new ControlClient.Callback() {
                            @Override public void onResult(boolean ok, JSONObject data, String error) {
                                toast(ok ? "已结束 " + name : "失败：" + friendly(error));
                                if (ok) poller.postDelayed(new Runnable() {
                                    @Override public void run() { client.snapshot(); }
                                }, 600);
                            }
                        });
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /* ------------------------------------------------------------ 远程 */

    private void renderRemote() {
        content.addView(sectionHead("远程桌面", "全屏画面 · 鼠标 · 键盘"), top(2));
        LinearLayout hero = card();
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF1A1D26, Ui.SURFACE});
        g.setCornerRadius(Ui.dp(this, 20));
        g.setStroke(Ui.dp(this, 1), Ui.STROKE);
        hero.setBackground(g);
        hero.setGravity(Gravity.CENTER);
        hero.setPadding(Ui.dp(this, 18), Ui.dp(this, 32), Ui.dp(this, 18), Ui.dp(this, 28));

        TextView icon = Ui.centered(this, "▣", 44, Ui.ACCENT, false);
        hero.addView(icon);
        TextView title = Ui.centered(this, "打开 " + (snap == null ? "电脑" : snap.optString("host", "电脑")) + " 的桌面",
                18, Ui.TEXT, true);
        title.setPadding(0, Ui.dp(this, 12), 0, 0);
        hero.addView(title);
        TextView sub = Ui.centered(this, "完整桌面、鼠标、滚轮与中文键盘输入\n画质与按键在远程页内调整",
                11.5f, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(Ui.dp(this, 3), 1f);
        sub.setPadding(0, Ui.dp(this, 8), 0, 0);
        hero.addView(sub);
        TextView open = Ui.centered(this, "进入远程桌面", 14, Ui.ON_ACCENT, true);
        open.setBackground(Ui.round(this, Ui.ACCENT, 12, 0, 0));
        open.setPadding(Ui.dp(this, 22), 0, Ui.dp(this, 22), 0);
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openRemote(); }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 46));
        olp.topMargin = Ui.dp(this, 18);
        hero.addView(open, olp);
        content.addView(hero, top(12));

        content.addView(sectionTitle("连接信息", ""), top(20));
        LinearLayout info = card();
        info.setOrientation(LinearLayout.VERTICAL);
        info.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 10));
        info.addView(infoRow("协议", "ailauncher-direct-e2e/v1"));
        info.addView(infoRow("链路", "直连 · " + target.endpoints.size() + " 个地址自动选择"));
        info.addView(infoRow("加密", "P-256 ECDH · HKDF-SHA256 · AES-256-GCM"));
        info.addView(infoRow("延迟", client.rtt() > 0 ? client.rtt() + " ms" : "—"));
        content.addView(info, top(8));

        content.addView(sectionTitle("关于远程", ""), top(20));
        TextView note = Ui.text(this, "远程画面由 PC 端 AILancher 内置宿主提供，仅直连、不经过中继，不经过任何官方服务器。" +
                "跨网络请自行使用 EasyTier / Tailscale 组网。", 11.5f, Ui.MUTED, false);
        note.setLineSpacing(Ui.dp(this, 4), 1f);
        content.addView(note, top(8));
    }

    private void openRemote() {
        Intent i = new Intent(this, RemoteActivity.class);
        i.putExtra(RemoteActivity.EXTRA_URL, target.url);
        startActivity(i);
    }

    /* ------------------------------------------------------------ 设置 */

    private void renderSettings() {
        content.addView(sectionHead("设置", "连接、安全与关于"), top(2));

        content.addView(settingsSection("这台电脑"), top(14));
        LinearLayout conn = card();
        conn.setOrientation(LinearLayout.VERTICAL);
        conn.setPadding(Ui.dp(this, 15), Ui.dp(this, 12), Ui.dp(this, 15), Ui.dp(this, 12));
        String host = snap == null ? target.display : snap.optString("host", target.display);
        conn.addView(infoRow("名称", host));
        conn.addView(infoRow("地址", target.addressSummary()));
        conn.addView(infoRow("方式", "直连 · 自动选择端点"));
        conn.addView(infoRow("状态", stateReady ? "已连接 · 端到端加密" : "连接中…"));
        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, Ui.dp(this, 10), 0, 0);
        btns.addView(dialogAction("复制链接", Ui.BLUE, new View.OnClickListener() {
            @Override public void onClick(View v) { copy(target.url); }
        }), weight(1, 0));
        btns.addView(dialogAction("更换电脑", Ui.TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }), weight(1, 8));
        conn.addView(btns);
        content.addView(conn, top(8));

        // 全部端点 + 延迟；手动切换只影响本次进程，不写入默认选择。
        content.addView(sectionTitle("连接端点", "点一个地址立即切换 · 不持久化"), top(20));
        LinearLayout epsCard = card();
        epsCard.setOrientation(LinearLayout.VERTICAL);
        epsCard.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 10));
        TextView epsHint = Ui.text(this,
                "自动选择仍按「同网段 + 最低延迟」；手动切换只用于当前会话，重启 App 后恢复自动。",
                11, Ui.MUTED, false);
        epsHint.setLineSpacing(Ui.dp(this, 3), 1f);
        epsCard.addView(epsHint);
        if (endpointPicks.isEmpty()) {
            String wait = endpointProbeRunning ? "正在探测全部地址…"
                    : (endpointProbeAt > 0 ? "暂未探测到可达地址，切回设置页可重试" : "正在探测全部地址…");
            TextView probing = Ui.text(this, wait, 11.5f, Ui.FAINT, false);
            probing.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 4));
            epsCard.addView(probing);
            maybeProbeEndpoints();
        } else {
            for (final EndpointSelector.Pick p : endpointPicks) {
                epsCard.addView(endpointRow(p), top(6));
            }
        }
        content.addView(epsCard, top(8));

        content.addView(settingsSection("安全"), top(20));
        LinearLayout sec = card();
        sec.setOrientation(LinearLayout.VERTICAL);
        sec.setPadding(Ui.dp(this, 15), Ui.dp(this, 12), Ui.dp(this, 15), Ui.dp(this, 12));
        TextView secText = Ui.text(this, "配对链接里的访问密钥只保存在这台电脑；手机只保存链接与连接地址。所有服务指令和远程画面都用会话密钥加密。" +
                "在电脑端重新生成链接后，旧链接会立即失效。", 11.5f, Ui.MUTED, false);
        secText.setLineSpacing(Ui.dp(this, 4), 1f);
        sec.addView(secText);
        TextView unpair = Ui.text(this, "解除这台电脑的配对", 11.5f, Ui.DANGER, false);
        unpair.setPadding(0, Ui.dp(this, 12), 0, 0);
        unpair.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                new AlertDialog.Builder(DashboardActivity.this)
                        .setTitle("解除配对")
                        .setMessage("只会删除手机里保存的这台电脑，不会关闭电脑端服务。")
                        .setPositiveButton("解除", new DialogInterface.OnClickListener() {
                            @Override public void onClick(DialogInterface d, int w) {
                                Prefs.remove(DashboardActivity.this, target.url);
                                finish();
                            }
                        })
                        .setNegativeButton("取消", null)
                        .show();
            }
        });
        sec.addView(unpair);
        content.addView(sec, top(8));

        content.addView(settingsSection("关于"), top(20));
        LinearLayout about = card();
        about.setOrientation(LinearLayout.VERTICAL);
        about.setPadding(Ui.dp(this, 15), Ui.dp(this, 12), Ui.dp(this, 15), Ui.dp(this, 12));
        about.addView(infoRow("应用", "AILancher"));
        about.addView(infoRow("版本", "2.0.0 (Android)"));
        about.addView(infoRow("电脑端", "AILancher " + (snap == null ? "2.0.0" : snap.optString("version", "2.0.0"))));
        about.addView(infoRow("协议", "ailauncher-direct-e2e/v1"));
        about.addView(infoRow("服务器", "无官方服务器 · 仅直连"));
        content.addView(about, top(8));

        TextView footer = Ui.text(this, "AILancher · F-26\n桌面端同一套服务运行器与监控数据",
                10, Ui.FAINT, false);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, Ui.dp(this, 22), 0, 0);
        content.addView(footer);
    }

    private View endpointRow(final EndpointSelector.Pick p) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.round(this, Ui.SURFACE_2, 11, Ui.STROKE, 1f));
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));

        boolean current = p.endpoint.label().equals(EndpointSelector.currentEndpoint());
        TextView ip = Ui.text(this, p.endpoint.label(), 12.5f,
                current ? Ui.ACCENT : Ui.TEXT, current);
        row.addView(ip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView latency = Ui.text(this,
                p.latencyMs >= 0 ? p.latencyMs + " ms" : "超时",
                11, p.latencyMs >= 0 ? Ui.ACCENT : Ui.FAINT, true);
        latency.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 6), 0);
        row.addView(latency);

        String badgeText = current ? "当前" : (p.sameSubnet ? "同网段" : "");
        if (!badgeText.isEmpty()) {
            TextView badge = Ui.centered(this, badgeText, 9.5f,
                    current ? Ui.ON_ACCENT : Ui.BLUE, true);
            badge.setBackground(Ui.pill(this,
                    current ? Ui.ACCENT : 0x1A4F8EF7,
                    current ? Ui.ACCENT : 0x334F8EF7));
            badge.setPadding(Ui.dp(this, 7), Ui.dp(this, 3), Ui.dp(this, 7), Ui.dp(this, 3));
            row.addView(badge);
        }

        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (client == null) return;
                client.switchEndpoint(p.endpoint.label());
                toast("正在切换到 " + p.endpoint.label() + "（仅本次会话）");
                poller.postDelayed(new Runnable() {
                    @Override public void run() { if (!destroyed) render(); }
                }, 700);
            }
        });
        return row;
    }

    private void maybeProbeEndpoints() {
        if (target == null || endpointProbeRunning) return;
        long now = System.currentTimeMillis();
        if (endpointProbeAt > 0 && now - endpointProbeAt < 2500) return;
        endpointProbeRunning = true;
        endpointProbeAt = now;
        final Target t = target;
        new Thread(new Runnable() {
            @Override public void run() {
                final List<EndpointSelector.Pick> got =
                        EndpointSelector.probeAll(getApplicationContext(), t);
                runOnUiThread(new Runnable() {
                    @Override public void run() {
                        endpointProbeRunning = false;
                        endpointPicks = got;
                        endpointProbeAt = System.currentTimeMillis();
                        if (!destroyed && TAB_SETTINGS.equals(tab)) render();
                    }
                });
            }
        }, "endpoint-probe").start();
    }

    /* ------------------------------------------------------------ 弹窗/动作 */

    private void confirmRelease() {
        new AlertDialog.Builder(this)
                .setTitle("释放内存")
                .setMessage("轻量整理会修剪工作集；强力释放还会结束非关键进程。")
                .setPositiveButton("轻量整理", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { release("trim"); }
                })
                .setNeutralButton("强力释放", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { release("full"); }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void release(String mode) {
        toast("正在释放内存…");
        client.releaseMemory(mode, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (!ok) { toast("失败：" + friendly(error)); return; }
                String msg = data == null ? "" : data.optString("message", "");
                long freed = data == null ? 0 : data.optLong("freed", 0);
                if (msg.isEmpty()) msg = "释放完成，回收 " + bytes(Math.max(0, freed));
                toast(msg);
                client.snapshot();
            }
        });
    }

    private void showMore() {
        String[] items = {"刷新状态", "复制配对链接", "更换电脑", "关于 AILancher"};
        new AlertDialog.Builder(this)
                .setItems(items, new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int which) {
                        if (which == 0) { client.snapshot(); toast("正在刷新…"); }
                        else if (which == 1) copy(target.url);
                        else if (which == 2) finish();
                        else showAbout();
                    }
                })
                .show();
    }

    private void showAbout() {
        new AlertDialog.Builder(this)
                .setTitle("AILancher")
                .setMessage("版本 2.0.0\n\n手机上管理 AILancher 的服务、资源与远程桌面。\n" +
                        "远程宿主与配对全部由你自己的电脑提供；本 App 不连接任何官方服务器，仅直连。")
                .setPositiveButton("知道了", null)
                .show();
    }

    private void copy(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("AILancher", s));
        toast("已复制配对链接");
    }

    /* ------------------------------------------------------------ 小部件 */

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.round(this, Ui.SURFACE, 16, Ui.STROKE, 1));
        return c;
    }

    private LinearLayout row() {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    private LinearLayout.LayoutParams weight(int w, int leftMarginDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, w);
        lp.leftMargin = Ui.dp(this, leftMarginDp);
        return lp;
    }

    private LinearLayout.LayoutParams top(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, dp);
        return lp;
    }

    private View sectionTitle(String title, String right) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.text(this, title, 15, Ui.TEXT, true);
        r.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (!TextUtils.isEmpty(right)) {
            TextView v = Ui.text(this, right, 10, Ui.FAINT, false);
            r.addView(v);
        }
        return r;
    }

    private View sectionHead(String title, String sub) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(this, title, 27, Ui.TEXT, true);
        c.addView(t);
        if (!TextUtils.isEmpty(sub)) {
            TextView s = Ui.text(this, sub, 11.5f, Ui.MUTED, false);
            s.setPadding(0, Ui.dp(this, 5), 0, 0);
            c.addView(s);
        }
        return c;
    }

    private View settingsSection(String title) {
        TextView t = Ui.text(this, title, 12, Ui.MUTED, true);
        t.setLetterSpacing(0.04f);
        return t;
    }

    private View statCard(String label, String value, String sub, double pct, int accent) {
        LinearLayout c = card();
        c.setPadding(Ui.dp(this, 13), Ui.dp(this, 11), Ui.dp(this, 13), Ui.dp(this, 11));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setBaselineAligned(false);
        TextView l = Ui.text(this, label, 9.5f, Ui.MUTED, true);
        l.setLetterSpacing(0.06f);
        l.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(l, new LinearLayout.LayoutParams(0, Ui.dp(this, 18), 1f));
        TextView dot = new TextView(this);
        dot.setBackground(Ui.circle(this, accent == 0 ? Ui.ACCENT : accent, 0));
        head.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 6)));
        c.addView(head);
        TextView v = Ui.text(this, value, 20, Ui.TEXT, true);
        v.setPadding(0, Ui.dp(this, 7), 0, 0);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        c.addView(v);
        TextView s = Ui.text(this, sub == null ? "" : sub, 9.5f, Ui.FAINT, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setPadding(0, Ui.dp(this, 3), 0, 0);
        c.addView(s);
        if (pct >= 0) c.addView(progress((int) Math.round(Math.max(0, Math.min(100, pct))), accent), progressLp());
        else c.addView(new View(this), new LinearLayout.LayoutParams(1, Ui.dp(this, 10)));
        return c;
    }

    private View progress(int pct, int color) {
        ProgressBar pb = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        pb.setMax(100);
        pb.setProgress(pct);
        pb.setProgressTintList(ColorStateList.valueOf(color == 0 ? Ui.ACCENT : color));
        pb.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF262B34));
        return pb;
    }

    private LinearLayout.LayoutParams progressLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 4));
        lp.topMargin = Ui.dp(this, 8);
        return lp;
    }

    private View smallAction(String text, int color, View.OnClickListener click) {
        TextView t = Ui.centered(this, text, 10, color, true);
        t.setBackground(Ui.pill(this, 0x0014161B, 0x332A2E38));
        t.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        t.setOnClickListener(click);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 25));
        lp.leftMargin = Ui.dp(this, 6);
        t.setLayoutParams(lp);
        return t;
    }

    private View dialogAction(String text, int color, View.OnClickListener click) {
        boolean solidAccent = color == Ui.ACCENT;
        TextView t = Ui.centered(this, text, 12, solidAccent ? Ui.ON_ACCENT : color, true);
        t.setBackground(Ui.round(this, solidAccent ? Ui.ACCENT : Ui.SURFACE_2, 10,
                solidAccent ? 0 : Ui.STROKE, 1));
        t.setOnClickListener(click);
        t.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 38)));
        return t;
    }

    private View infoRow(String k, String v) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        TextView key = Ui.text(this, k, 10.5f, Ui.MUTED, false);
        r.addView(key, new LinearLayout.LayoutParams(Ui.dp(this, 52), ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView val = Ui.text(this, v == null ? "" : v, 10.5f, Ui.TEXT, false);
        val.setSingleLine(true);
        val.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(val, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return r;
    }

    private View miniStat(String label, String value, int color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        TextView l = Ui.centered(this, label, 9, Ui.FAINT, false);
        TextView v = Ui.centered(this, value, 15, color, true);
        v.setPadding(0, Ui.dp(this, 3), 0, 0);
        c.addView(l);
        c.addView(v);
        return c;
    }

    private JSONObject findService(String id) {
        JSONArray arr = snap == null ? null : snap.optJSONArray("services");
        if (arr == null) return null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.optJSONObject(i);
            if (s != null && id.equals(s.optString("id"))) return s;
        }
        return null;
    }

    /* ------------------------------------------------------------ 格式化 */

    private String pct(double v) {
        return String.format(Locale.US, "%.0f%%", Math.max(0, v));
    }

    private String bytes(long b) {
        if (b <= 0) return "0 B";
        double v = b;
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(Locale.US, i == 0 ? "%.0f %s" : "%.1f %s", v, u[i]);
    }

    private String rate(double bps) {
        if (bps <= 0) return "0 B/s";
        return bytes((long) bps) + "/s";
    }

    private String uptime(long s) {
        if (s <= 0) return "刚刚";
        long d = s / 86400;
        long h = (s % 86400) / 3600;
        long m = (s % 3600) / 60;
        if (d > 0) return d + " 天 " + h + " 小时";
        if (h > 0) return h + " 小时 " + m + " 分";
        return Math.max(1, m) + " 分钟";
    }

    private String shortName(String s) {
        if (s == null) return "";
        String x = s.replace("(R)", "").replace("(TM)", "").replace("CPU", "").trim();
        return x.length() > 22 ? x.substring(0, 22) + "…" : x;
    }

    private String first(String s) {
        return s == null || s.isEmpty() ? "?" : s.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private String stateLabel(String st) {
        if ("running".equals(st)) return "运行中";
        if ("starting".equals(st)) return "启动中";
        if ("stopping".equals(st)) return "停止中";
        if ("error".equals(st)) return "异常";
        return "已停止";
    }

    private int stateColor(String st) {
        if ("running".equals(st)) return Ui.ACCENT;
        if ("error".equals(st)) return Ui.DANGER;
        if ("starting".equals(st) || "stopping".equals(st)) return Ui.BLUE;
        return Ui.MUTED;
    }

    private int stateBg(String st) {
        if ("running".equals(st)) return 0x1A46C98B;
        if ("error".equals(st)) return 0x1AF2555A;
        if ("starting".equals(st) || "stopping".equals(st)) return 0x1A4C8DF6;
        return 0x1A2A2E38;
    }

    private int stateStroke(String st) {
        if ("running".equals(st)) return 0x3346C98B;
        if ("error".equals(st)) return 0x33F2555A;
        if ("starting".equals(st) || "stopping".equals(st)) return 0x334C8DF6;
        return 0x332A2E38;
    }

    private String actionLabel(String a) {
        if ("start".equals(a)) return "启动";
        if ("stop".equals(a)) return "停止";
        if ("restart".equals(a)) return "重启";
        return a;
    }

    private String friendly(String e) {
        if (e == null || e.isEmpty()) return "未知错误";
        if (e.startsWith("service-not-found")) return "服务不存在";
        if (e.startsWith("unknown-action")) return "不支持的操作";
        if (e.startsWith("protected-process")) return "这是系统关键进程，已拒绝结束";
        if ("protected-pid".equals(e)) return "不能结束这个进程";
        if ("process-not-found".equals(e)) return "进程已退出或无法读取";
        if ("host-unavailable".equals(e)) return "电脑端没有启用手机控制台";
        return e;
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }
}
