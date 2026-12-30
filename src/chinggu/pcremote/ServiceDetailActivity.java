package chinggu.pcremote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** 服务详情（Material 3）：启停/重启、更新、参数、配置文件、日志。 */
public class ServiceDetailActivity extends Activity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_ID = "service_id";
    public static final String EXTRA_NAME = "service_name";

    private Target target;
    private String serviceId;
    private String serviceName;
    private ControlClient client;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView topSub;
    private JSONObject detail;
    private String state = "";
    private String host = "";
    private final Map<String, EditText> fieldViews = new LinkedHashMap<String, EditText>();
    private EditText extraArgsEdit, extraEnvEdit;
    private TextView logsView;
    private ScrollView logsScroll;
    private StringBuilder logText = new StringBuilder();
    private int logNext = 0;
    private boolean loadingDetail;
    private int installPct = -1;
    private String installMsg = "";
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable logPoller = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (client != null && client.isReady()) {
                client.logs(serviceId, logNext, new ControlClient.Callback() {
                    @Override public void onResult(boolean ok, JSONObject data, String error) {
                        if (!ok || data == null) return;
                        logNext = data.optInt("next", logNext);
                        JSONArray lines = data.optJSONArray("lines");
                        if (lines != null && lines.length() > 0) {
                            for (int i = 0; i < lines.length(); i++) logText.append(lines.optString(i, "")).append('\n');
                            if (logText.length() > 24000) logText.delete(0, logText.length() - 20000);
                            if (logsView != null) {
                                logsView.setText(logText.toString());
                                if (logsScroll != null) logsScroll.post(new Runnable() {
                                    @Override public void run() {
                                        if (logsScroll == null) return;
                                        View child = logsScroll.getChildAt(0);
                                        if (child == null) return;
                                        int pad = logsScroll.getPaddingTop() + logsScroll.getPaddingBottom();
                                        int max = Math.max(0, child.getHeight() - (logsScroll.getHeight() - pad));
                                        int cur = logsScroll.getScrollY();
                                        // 只有本来就在底部附近（或尚未滚动过）才继续跟随最新日志，不抢用户手动回看的位置
                                        if (cur >= max - Ui.dp(ServiceDetailActivity.this, 40) || (cur == 0)) {
                                            logsScroll.scrollTo(0, max);
                                        }
                                    }
                                });
                            }
                        }
                    }
                });
                JSONObject upd = detail == null ? null : detail.optJSONObject("update");
                if (upd != null && upd.optBoolean("installing", false)) {
                    try {
                        JSONObject extra = new JSONObject();
                        extra.put("id2", serviceId);
                        client.request("progress", extra, new ControlClient.Callback() {
                            @Override public void onResult(boolean ok, JSONObject data, String error) {
                                if (!ok || data == null) return;
                                int p = data.optInt("percent", 0);
                                String msg = data.optString("message", data.optString("phase", ""));
                                boolean still = data.optBoolean("installing", false);
                                if (p != installPct || !msg.equals(installMsg)) {
                                    installPct = p;
                                    installMsg = msg;
                                    render();
                                }
                                // 安装收尾：重新拉取详情（fresh update 状态与版本）
                                if (!still) ui.postDelayed(new Runnable() {
                                    @Override public void run() { loadDetail(); }
                                }, 600);
                            }
                        });
                    } catch (Exception ignored) { }
                }
                client.snapshot();
            }
            ui.postDelayed(this, 2500);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.apply(this);
        target = Target.parse(getIntent().getStringExtra(EXTRA_URL));
        serviceId = getIntent().getStringExtra(EXTRA_ID);
        serviceName = getIntent().getStringExtra(EXTRA_NAME);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        build();
        render();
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
        ui.removeCallbacks(logPoller);
        ui.postDelayed(logPoller, 1200);
        if (client != null && client.isReady()) loadDetail();
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(logPoller);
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
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 16), Ui.dp(this, 6));
        bar.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 44f, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.title(this, TextUtils.isEmpty(serviceName) ? serviceId : serviceName, 19, Ui.TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        topSub = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        topSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(topSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        root.addView(bar);

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 32));
        scroll = Ui.scroll(this, content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void loadDetail() {
        if (client == null || !client.isReady() || loadingDetail) return;
        loadingDetail = true;
        try {
            JSONObject extra = new JSONObject();
            extra.put("id2", serviceId);
            client.request("service-detail", extra, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    loadingDetail = false;
                    if (ok && data != null) {
                        detail = data;
                        render();
                    } else if (detail == null) {
                        toast(t("读取详情失败") + (error == null || error.isEmpty() ? "" : "：" + friendly(error)));
                    }
                }
            });
        } catch (Exception e) { loadingDetail = false; }
    }

    private LinearLayout.LayoutParams lpTop(int dp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, dp);
        return lp;
    }

    private void render() {
        if (content == null) return;
        int y = scroll.getScrollY();
        content.removeAllViews();
        fieldViews.clear();
        extraArgsEdit = null;
        extraEnvEdit = null;
        logsView = null;
        logsScroll = null;

        if (detail == null) {
            LinearLayout wait = Ui.card(this);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 42), Ui.dp(this, 18), Ui.dp(this, 42));
            wait.addView(Ui.text(this, t("正在读取…"), 14, Ui.MUTED, false));
            content.addView(wait, lpTop(16));
            return;
        }

        final String name = detail.optString("name", serviceId);
        String subtitle = detail.optString("subtitle", "");
        String tv = detail.optString("templateVersion", "");
        boolean running = isRunning(state);

        // 顶部状态卡
        LinearLayout head = Ui.card(this);
        LinearLayout top = Ui.row(this);
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        hc.addView(Ui.title(this, name, 20, Ui.TEXT));
        if (!subtitle.isEmpty()) {
            TextView s = Ui.text(this, subtitle, 12.5f, Ui.MUTED, false);
            s.setPadding(0, Ui.dp(this, 4), 0, 0);
            hc.addView(s);
        }
        top.addView(hc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView badge = Ui.centered(this, t("模板") + " " + (tv.isEmpty() ? "—" : tv), 11, Ui.ON_PRIMARY_CONTAINER, true);
        badge.setBackground(Ui.pill(this, Ui.PRIMARY_CONTAINER, 0));
        badge.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        top.addView(badge);
        head.addView(top);

        LinearLayout stateRow = Ui.row(this);
        stateRow.setPadding(0, Ui.dp(this, 12), 0, 0);
        View dot = new View(this);
        dot.setBackground(Ui.circle(this, stateColor(state), 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8));
        dlp.rightMargin = Ui.dp(this, 7);
        stateRow.addView(dot, dlp);
        stateRow.addView(Ui.text(this, stateLabel(state), 13, stateColor(state), true));
        String meta = buildMeta();
        if (!meta.isEmpty()) {
            TextView m = Ui.text(this, meta, 11.5f, Ui.FAINT, false);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.leftMargin = Ui.dp(this, 14);
            stateRow.addView(m, mlp);
        }
        head.addView(stateRow);
        String msg = detail.optString("message", "");
        if (!TextUtils.isEmpty(msg)) {
            TextView mv = Ui.text(this, msg, 12, Ui.DANGER, false);
            mv.setPadding(0, Ui.dp(this, 8), 0, 0);
            head.addView(mv);
        }

        LinearLayout acts = Ui.row(this);
        acts.setPadding(0, Ui.dp(this, 14), 0, 0);
        if (running) {
            acts.addView(Ui.button(this, R.drawable.ic_stop, t("停止"), Ui.BTN_DANGER, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.confirm(ServiceDetailActivity.this, t("停止服务"), name, t("停止"), new Runnable() {
                        @Override public void run() { doAction("stop"); }
                    });
                }
            }), weightLp());
            acts.addView(Ui.hspace(this, 7));
            acts.addView(Ui.button(this, R.drawable.ic_restart, t("重启"), Ui.BTN_TONAL, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    Ui.confirm(ServiceDetailActivity.this, t("重启服务"), name, t("重启"), new Runnable() {
                        @Override public void run() { doAction("restart"); }
                    });
                }
            }), weightLp());
        } else {
            acts.addView(Ui.button(this, R.drawable.ic_play, t("启动"), Ui.BTN_FILLED, new View.OnClickListener() {
                @Override public void onClick(View v) { doAction("start"); }
            }), weightLp());
        }
        if (hasWeb()) {
            acts.addView(Ui.hspace(this, 7));
            acts.addView(Ui.button(this, 0, t("打开网页"), Ui.BTN_OUTLINED, new View.OnClickListener() {
                @Override public void onClick(View v) { openWeb(); }
            }), weightLp());
        }
        head.addView(acts);
        content.addView(head, lpTop(12));

        // 更新
        JSONObject u = detail.optJSONObject("update");
        LinearLayout upd = Ui.card(this);
        LinearLayout uh = Ui.row(this);
        uh.addView(Ui.title(this, t("更新"), 15.5f, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String current = u == null ? "" : u.optString("current", "");
        String latest = u == null ? "" : u.optString("latest", "");
        boolean available = u != null && u.optBoolean("available", false);
        boolean checking = u != null && u.optBoolean("checking", false);
        boolean installing = u != null && u.optBoolean("installing", false);
        if (available) {
            TextView pill = Ui.centered(this, t("有更新"), 10.5f, Ui.WARN, true);
            pill.setBackground(Ui.pill(this, 0x33F2C46D, 0));
            pill.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
            uh.addView(pill);
        }
        upd.addView(uh);
        String line;
        if (checking) line = t("正在检查更新…");
        else if (installing) line = t("正在安装更新…");
        else if (available) line = current + " → " + latest;
        else if (!current.isEmpty()) line = t("当前版本") + " " + current + (latest.isEmpty() ? "" : " · " + t("已是最新"));
        else line = t("暂无版本信息");
        TextView us = Ui.text(this, line, 14, available ? Ui.WARN : Ui.TEXT, true);
        us.setPadding(0, Ui.dp(this, 10), 0, 0);
        upd.addView(us);
        String note = u == null ? "" : u.optString("note", "");
        String err = u == null ? "" : u.optString("error", "");
        if (!TextUtils.isEmpty(note) && available) {
            TextView nv = Ui.text(this, note, 11.5f, Ui.FAINT, false);
            nv.setPadding(0, Ui.dp(this, 5), 0, 0);
            upd.addView(nv);
        }
        if (!TextUtils.isEmpty(err)) {
            TextView ev = Ui.text(this, err, 11.5f, Ui.DANGER, false);
            ev.setPadding(0, Ui.dp(this, 5), 0, 0);
            upd.addView(ev);
        }
        if (installing) {
            String pm = TextUtils.isEmpty(installMsg) ? t("正在安装更新…") : installMsg;
            String ptxt = pm + (installPct > 0 ? "  " + installPct + "%" : "");
            TextView pt = Ui.text(this, ptxt, 12.5f, Ui.PRIMARY, true);
            pt.setPadding(0, Ui.dp(this, 8), 0, 0);
            upd.addView(pt);
            Ui.Meter m = new Ui.Meter(this);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
            mlp.topMargin = Ui.dp(this, 8);
            upd.addView(m, mlp);
            m.set(Math.max(0, installPct), Ui.PRIMARY);
        }
        LinearLayout ubtns = Ui.row(this);
        ubtns.setPadding(0, Ui.dp(this, 12), 0, 0);
        ubtns.addView(Ui.button(this, R.drawable.ic_refresh, checking ? t("检查中…") : t("检查更新"),
                Ui.BTN_TONAL, new View.OnClickListener() {
                    @Override public void onClick(View v) { checkUpdates(); }
                }), weightLp());
        ubtns.addView(Ui.hspace(this, 7));
        ubtns.addView(Ui.button(this, R.drawable.ic_history, t("版本列表"),
                Ui.BTN_OUTLINED, new View.OnClickListener() {
                    @Override public void onClick(View v) { openVersions(); }
                }), weightLp());
        upd.addView(ubtns);
        if (available && !installing) {
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42));
            ilp.topMargin = Ui.dp(this, 8);
            upd.addView(Ui.button(this, R.drawable.ic_download, t("立即更新"),
                    Ui.BTN_FILLED, new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            Ui.confirm(ServiceDetailActivity.this, t("安装更新"),
                                    t("将把") + " " + name + " " + t("更新到") + " " + latest, t("安装"),
                                    new Runnable() {
                                        @Override public void run() { installUpdate(); }
                                    });
                        }
                    }), ilp);
        }
        content.addView(upd, lpTop(10));

        // 运行信息（电脑本机路径 / 生效命令行：只读，可复制）
        LinearLayout run = Ui.card(this);
        LinearLayout rh = Ui.row(this);
        rh.addView(Ui.title(this, t("运行信息"), 15.5f, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        JSONArray cmds = detail.optJSONArray("commands");
        final String cmdText = joinLines(cmds);
        if (!TextUtils.isEmpty(cmdText)) {
            rh.addView(Ui.textButton(this, t("复制"), new View.OnClickListener() {
                @Override public void onClick(View v) { Ui.copy(ServiceDetailActivity.this, "command", cmdText); }
            }));
        }
        run.addView(rh);
        TextView cl = Ui.sectionLabel(this, t("生效命令行"));
        cl.setPadding(0, Ui.dp(this, 10), 0, 0);
        run.addView(cl);
        if (!TextUtils.isEmpty(cmdText)) {
            TextView cmdv = Ui.text(this, cmdText, 11.5f, Ui.MONO_COLOR, false);
            cmdv.setTypeface(Typeface.MONOSPACE);
            cmdv.setTextIsSelectable(true);
            cmdv.setBackground(Ui.round(this, Ui.SURFACE_2, 14, 0, 0));
            cmdv.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            clp.topMargin = Ui.dp(this, 7);
            run.addView(cmdv, clp);
        } else {
            TextView none = Ui.text(this, "—", 12, Ui.MUTED, false);
            none.setPadding(0, Ui.dp(this, 6), 0, 0);
            run.addView(none);
        }
        String exe = detail.optString("exe", "");
        String cwd = detail.optString("cwd", "");
        String webUrl = detail.optString("web", "");
        if (!TextUtils.isEmpty(exe)) addReadOnly(run, t("程序"), exe);
        if (!TextUtils.isEmpty(cwd)) addReadOnly(run, t("工作目录"), cwd);
        if (!TextUtils.isEmpty(webUrl)) addReadOnly(run, t("网页地址"), webUrl);
        content.addView(run, lpTop(10));

        // 参数
        LinearLayout params = Ui.card(this);
        LinearLayout ph = Ui.row(this);
        ph.addView(Ui.title(this, t("参数"), 15.5f, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        String activeCfg = detail.optString("activeConfig", "");
        if (!TextUtils.isEmpty(activeCfg)) {
            TextView ap = Ui.centered(this, t("当前配置") + " " + activeCfg, 10.5f, Ui.ON_PRIMARY_CONTAINER, true);
            ap.setBackground(Ui.pill(this, Ui.PRIMARY_CONTAINER, 0));
            ap.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
            ph.addView(ap);
        }
        params.addView(ph);
        String cfgField = detail.optString("configField", "");
        JSONArray fields = detail.optJSONArray("fields");
        String lastGroup = "";
        if (fields != null) {
            for (int i = 0; i < fields.length(); i++) {
                JSONObject f = fields.optJSONObject(i);
                if (f == null) continue;
                String group = f.optString("group", "");
                if (!group.isEmpty() && !group.equals(lastGroup)) {
                    lastGroup = group;
                    String gl = "basic".equalsIgnoreCase(group) ? t("常用")
                            : ("advanced".equalsIgnoreCase(group) ? t("高级") : group);
                    TextView g = Ui.sectionLabel(this, gl);
                    g.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 2));
                    params.addView(g);
                }
                String key = f.optString("key", "");
                String label = f.optString("label", key);
                String kind = f.optString("kind", "text");
                String desc = f.optString("desc", "");
                JSONArray opts = f.optJSONArray("options");
                TextView l = Ui.text(this, label, 12.5f, Ui.TEXT, true);
                l.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 5));
                params.addView(l);
                // 电脑本机路径（path / folder）在手机端只读，不能编辑
                if ("path".equalsIgnoreCase(kind) || "folder".equalsIgnoreCase(kind)) {
                    TextView ro = Ui.readOnly(this, f.optString("value", f.optString("default", "—")));
                    params.addView(ro, new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                    TextView tip = Ui.text(this, t("电脑本机路径 · 手机端只读"), 10.5f, Ui.FAINT, false);
                    tip.setPadding(0, Ui.dp(this, 5), 0, 0);
                    params.addView(tip);
                    continue;
                }
                EditText e = Ui.textField(this, key.equalsIgnoreCase(cfgField) ? t("配置 key") : "", false);
                e.setText(f.optString("value", f.optString("default", "")));
                e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13.5f);
                if ("bool".equals(kind) || "boolean".equals(kind) || "switch".equals(kind)) {
                    e.setHint("true / false");
                    e.setInputType(InputType.TYPE_CLASS_TEXT);
                } else if ("number".equals(kind) || "int".equals(kind) || "port".equals(kind)) {
                    e.setInputType(InputType.TYPE_CLASS_NUMBER);
                } else if ("password".equals(kind) || "secret".equals(kind)
                        || key.toLowerCase(Locale.ROOT).contains("token")
                        || key.toLowerCase(Locale.ROOT).contains("key")) {
                    e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
                } else {
                    e.setInputType(InputType.TYPE_CLASS_TEXT);
                }
                params.addView(e, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                fieldViews.put(key, e);
                String hint = desc;
                if (opts != null && opts.length() > 0) {
                    StringBuilder sb = new StringBuilder();
                    for (int j = 0; j < opts.length(); j++) {
                        if (j > 0) sb.append(" / ");
                        sb.append(opts.optString(j, ""));
                    }
                    hint = (hint.isEmpty() ? "" : hint + " · ") + sb;
                }
                if (!hint.isEmpty()) {
                    TextView d = Ui.text(this, hint, 11, Ui.FAINT, false);
                    d.setPadding(0, Ui.dp(this, 5), 0, 0);
                    params.addView(d);
                }
            }
        }
        if (fields == null || fields.length() == 0) {
            TextView none = Ui.text(this, t("没有可编辑的参数"), 12.5f, Ui.MUTED, false);
            none.setPadding(0, Ui.dp(this, 10), 0, 0);
            params.addView(none);
        }

        TextView adv = Ui.sectionLabel(this, t("附加参数与环境变量"));
        adv.setPadding(0, Ui.dp(this, 18), 0, Ui.dp(this, 3));
        params.addView(adv);
        extraArgsEdit = Ui.textField(this, t("附加参数，空格分隔"), true);
        extraArgsEdit.setText(joinArray(detail.optJSONArray("extraArgs")));
        params.addView(extraArgsEdit);
        extraEnvEdit = Ui.textField(this, t("环境变量，每行 KEY=VALUE"), true);
        extraEnvEdit.setText(joinEnv(detail.optJSONObject("extraEnv")));
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.dp(this, 8);
        params.addView(extraEnvEdit, elp);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 44));
        slp.topMargin = Ui.dp(this, 14);
        params.addView(Ui.button(this, R.drawable.ic_check, t("保存参数"), Ui.BTN_FILLED,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { saveParams(); }
                }), slp);
        content.addView(params, lpTop(10));

        // 配置文件
        JSONArray cfgs = detail.optJSONArray("configFiles");
        if (cfgs != null && cfgs.length() > 0) {
            LinearLayout cfg = Ui.card(this);
            cfg.addView(Ui.title(this, t("配置文件"), 15.5f, Ui.TEXT));
            for (int i = 0; i < cfgs.length(); i++) {
                final JSONObject c = cfgs.optJSONObject(i);
                if (c == null) continue;
                final String ckey = c.optString("key", "");
                final String clabel = c.optString("label", ckey);
                LinearLayout crow = Ui.row(this);
                crow.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 2));
                TextView n = Ui.text(this, clabel, 13.5f, Ui.TEXT, true);
                crow.addView(n, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                if (!TextUtils.isEmpty(activeCfg) && activeCfg.equalsIgnoreCase(clabel)) {
                    TextView ap = Ui.centered(this, t("当前配置"), 10, Ui.ON_PRIMARY_CONTAINER, true);
                    ap.setBackground(Ui.pill(this, Ui.PRIMARY_CONTAINER, 0));
                    ap.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
                    crow.addView(ap);
                }
                crow.addView(Ui.textButton(this, t("编辑"), new View.OnClickListener() {
                    @Override public void onClick(View v) { openConfigEdit(ckey, clabel); }
                }));
                cfg.addView(crow);
                TextView p = Ui.text(this, c.optString("path", ""), 11.5f, Ui.MONO_COLOR, false);
                p.setTypeface(Typeface.MONOSPACE);
                p.setTextIsSelectable(true);
                p.setPadding(0, Ui.dp(this, 2), 0, 0);
                cfg.addView(p);
                String d = c.optString("desc", "");
                if (!d.isEmpty()) {
                    TextView dv = Ui.text(this, d, 11, Ui.FAINT, false);
                    dv.setPadding(0, Ui.dp(this, 3), 0, 0);
                    cfg.addView(dv);
                }
            }
            content.addView(cfg, lpTop(10));
        }

        // 日志
        LinearLayout logs = Ui.card(this);
        LinearLayout lh = Ui.row(this);
        lh.addView(Ui.title(this, t("日志"), 15.5f, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        lh.addView(Ui.textButton(this, t("清空"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                logText.setLength(0);
                if (logsView != null) logsView.setText("");
            }
        }));
        logs.addView(lh);
        logsScroll = new ScrollView(this);
        logsScroll.setBackground(Ui.round(this, 0xFF0C0D12, 16, 0, 0));
        logsScroll.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        logsView = new TextView(this);
        logsView.setTextColor(0xFFC9C7D1);
        logsView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        logsView.setTypeface(Typeface.MONOSPACE);
        logsView.setLineSpacing(Ui.dp(this, 3), 1f);
        logsView.setText(logText.length() == 0 ? t("暂无日志") : logText.toString());
        logsView.setTextIsSelectable(true);
        logsScroll.addView(logsView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 230));
        llp.topMargin = Ui.dp(this, 8);
        logs.addView(logsScroll, llp);
        content.addView(logs, lpTop(10));

        // 危险操作：删除服务（二次确认）
        LinearLayout danger = Ui.card(this);
        danger.addView(Ui.title(this, t("危险操作"), 15.5f, Ui.DANGER));
        TextView dsub = Ui.text(this, t("停止并删除这个服务实例"), 12, Ui.MUTED, false);
        dsub.setPadding(0, Ui.dp(this, 5), 0, 0);
        danger.addView(dsub);
        LinearLayout.LayoutParams dlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42));
        dlp2.topMargin = Ui.dp(this, 12);
        danger.addView(Ui.button(this, R.drawable.ic_delete, t("删除服务"), Ui.BTN_DANGER, new View.OnClickListener() {
            @Override public void onClick(View v) { confirmDelete(name); }
        }), dlp2);
        content.addView(danger, lpTop(10));

        scroll.post(new Runnable() {
            @Override public void run() {
                // 首次布局时系统可能把焦点给内容里的可选文本/输入框，ScrollView 会跟着滚到该位置。
                // 这里把焦点收回滚动容器自身（不抢用户正在编辑的输入框），并恢复渲染前的滚动位置。
                View f = scroll.findFocus();
                if (f != null && f != scroll && !(f instanceof EditText)) {
                    scroll.requestFocus();
                    if (scroll.findFocus() != scroll) f.clearFocus();
                }
                scroll.scrollTo(0, Math.min(y, content.getHeight()));
            }
        });
    }

    private String buildMeta() {
        StringBuilder sb = new StringBuilder();
        int port = detail.optInt("port", 0);
        if (port > 0) sb.append(":").append(port);
        JSONArray pids = detail.optJSONArray("pids");
        if (pids != null && pids.length() > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("PID ").append(pids.opt(0));
        }
        long uptime = detail.optLong("uptime", 0);
        if (uptime > 0) {
            if (sb.length() > 0) sb.append(" · ");
            long d = uptime / 86400, h = (uptime % 86400) / 3600, m = (uptime % 3600) / 60;
            sb.append(d > 0 ? d + " 天 " + h + " 小时" : (h > 0 ? h + " 小时 " + m + " 分" : Math.max(1, m) + " 分钟"));
        }
        return sb.toString();
    }

    private LinearLayout.LayoutParams weightLp() {
        return new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f);
    }

    private String joinLines(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            String s = arr.optString(i, "");
            if (s.trim().isEmpty()) continue;
            if (sb.length() > 0) sb.append('\n');
            sb.append(s);
        }
        return sb.toString();
    }

    private void addReadOnly(LinearLayout card, String label, String value) {
        TextView l = Ui.sectionLabel(this, label);
        l.setPadding(0, Ui.dp(this, 12), 0, 0);
        card.addView(l);
        TextView v = Ui.readOnly(this, value);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 6);
        card.addView(v, lp);
    }

    private void openVersions() {
        if (target == null) return;
        Intent i = new Intent(this, VersionsActivity.class);
        i.putExtra(VersionsActivity.EXTRA_URL, target.url);
        i.putExtra(VersionsActivity.EXTRA_ID, serviceId);
        i.putExtra(VersionsActivity.EXTRA_NAME, detail == null ? serviceName : detail.optString("name", serviceName));
        startActivity(i);
    }

    private void openConfigEdit(String key, String label) {
        if (target == null) return;
        Intent i = new Intent(this, ConfigEditActivity.class);
        i.putExtra(ConfigEditActivity.EXTRA_URL, target.url);
        i.putExtra(ConfigEditActivity.EXTRA_ID, serviceId);
        i.putExtra(ConfigEditActivity.EXTRA_KEY, key);
        i.putExtra(ConfigEditActivity.EXTRA_LABEL, label);
        startActivity(i);
    }

    private void confirmDelete(String name) {
        Ui.dialog(this, t("删除服务"), t("确定删除") + " " + name + "？" + t("此操作不可恢复，会停止并移除服务实例。"),
                t("删除"), t("取消"), new Runnable() {
            @Override public void run() {
                if (client == null || !client.isReady()) { toast(t("尚未连接电脑")); return; }
                try {
                    JSONObject extra = new JSONObject();
                    extra.put("id2", serviceId);
                    client.request("service-delete", extra, new ControlClient.Callback() {
                        @Override public void onResult(boolean ok, JSONObject data, String error) {
                            if (ok) {
                                toast(t("已删除"));
                                finish();
                            } else {
                                toast(t("删除失败") + "：" + friendly(error));
                            }
                        }
                    }, 30000);
                } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
            }
        }).show();
    }

    private boolean isRunning(String st) {
        return "running".equalsIgnoreCase(st) || "starting".equalsIgnoreCase(st);
    }

    private String stateLabel(String st) {
        if ("running".equalsIgnoreCase(st)) return t("运行中");
        if ("starting".equalsIgnoreCase(st)) return t("启动中");
        if ("stopping".equalsIgnoreCase(st)) return t("停止中");
        if ("error".equalsIgnoreCase(st)) return t("异常");
        return t("已停止");
    }

    private int stateColor(String st) {
        if ("running".equalsIgnoreCase(st)) return Ui.OK;
        if ("error".equalsIgnoreCase(st)) return Ui.DANGER;
        if ("starting".equalsIgnoreCase(st) || "stopping".equalsIgnoreCase(st)) return Ui.BLUE;
        return Ui.MUTED;
    }

    private boolean hasWeb() {
        return detail != null && !detail.optString("web", "").isEmpty();
    }

    private void openWeb() {
        String endpoint = client == null ? "" : client.currentEndpoint();
        String ip = endpoint;
        if (ip != null && ip.startsWith("[")) {
            int e = ip.indexOf(']');
            ip = e > 0 ? ip.substring(0, e + 1) : ip;
        } else if (ip != null) {
            int c = ip.indexOf(':');
            if (c > 0) ip = ip.substring(0, c);
        }
        if (ip == null || ip.isEmpty()) { toast(t("尚未连接电脑")); return; }
        Uri w = Uri.parse(detail.optString("web", ""));
        int port = w.getPort() > 0 ? w.getPort() : detail.optInt("port", 0);
        if (port <= 0) { toast(t("端口未就绪")); return; }
        String path = w.getPath() == null || w.getPath().isEmpty() ? "/" : w.getPath();
        String query = w.getQuery() == null ? "" : "?" + w.getQuery();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + ip + ":" + port + path + query)));
        } catch (Exception e) { toast(t("无法打开浏览器")); }
    }

    private void doAction(final String action) {
        if (client == null || !client.isReady()) { toast(t("尚未连接电脑")); return; }
        client.service(serviceId, action, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                toast(ok ? actionLabel(action) : t("操作失败") + "：" + friendly(error));
                ui.postDelayed(new Runnable() { @Override public void run() { loadDetail(); } }, 900);
            }
        });
    }

    private void checkUpdates() {
        if (client == null || !client.isReady()) { toast(t("尚未连接电脑")); return; }
        client.request("check-updates", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                toast(ok ? t("正在检查更新") : t("操作失败") + "：" + friendly(error));
                ui.postDelayed(new Runnable() { @Override public void run() { loadDetail(); } }, 2200);
            }
        });
    }

    private void installUpdate() {
        if (client == null || !client.isReady()) { toast(t("尚未连接电脑")); return; }
        try {
            installPct = -1;
            installMsg = "";
            JSONObject extra = new JSONObject();
            extra.put("id2", serviceId);
            client.request("install-update", extra, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    toast(ok ? t("正在安装更新") : t("操作失败") + "：" + friendly(error));
                    if (ok) installMsg = t("正在安装更新…");
                    ui.postDelayed(new Runnable() { @Override public void run() { loadDetail(); } }, 1200);
                }
            });
        } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
    }

    private void saveParams() {
        if (client == null || !client.isReady()) { toast(t("尚未连接电脑")); return; }
        try {
            JSONObject payload = new JSONObject();
            payload.put("id2", serviceId);
            JSONObject fields = new JSONObject();
            for (Map.Entry<String, EditText> en : fieldViews.entrySet()) {
                fields.put(en.getKey(), en.getValue().getText().toString());
            }
            payload.put("fields", fields);
            JSONArray args = new JSONArray();
            if (extraArgsEdit != null) {
                String raw = extraArgsEdit.getText().toString().trim();
                if (!raw.isEmpty()) {
                    for (String a : raw.split("\\s+")) if (!a.isEmpty()) args.put(a);
                }
            }
            payload.put("extraArgs", args);
            JSONObject env = new JSONObject();
            if (extraEnvEdit != null) {
                String raw = extraEnvEdit.getText().toString();
                for (String line : raw.split("\\r?\\n")) {
                    int eq = line.indexOf('=');
                    if (eq > 0) env.put(line.substring(0, eq).trim(), line.substring(eq + 1));
                }
            }
            payload.put("extraEnv", env);
            client.request("service-save", payload, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    toast(ok ? t("已保存") : t("保存失败") + "：" + friendly(error));
                    if (ok) loadDetail();
                }
            });
        } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
    }

    private String actionLabel(String a) {
        if ("start".equals(a)) return t("已启动");
        if ("stop".equals(a)) return t("已停止");
        if ("restart".equals(a)) return t("已重启");
        return a;
    }

    private String friendly(String e) {
        if (e == null || e.isEmpty()) return t("未知错误");
        if (e.startsWith("service-not-found")) return t("服务不存在");
        if (e.startsWith("host-unavailable")) return t("电脑端未启用手机控制台");
        return e;
    }

    private String joinArray(JSONArray arr) {
        if (arr == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            if (i > 0) sb.append(' ');
            sb.append(arr.optString(i, ""));
        }
        return sb.toString();
    }

    private String joinEnv(JSONObject env) {
        if (env == null) return "";
        StringBuilder sb = new StringBuilder();
        Iterator<String> it = env.keys();
        while (it.hasNext()) {
            String k = it.next();
            if (sb.length() > 0) sb.append('\n');
            sb.append(k).append('=').append(env.optString(k, ""));
        }
        return sb.toString();
    }

    /* ------------------------------------------------------------ 控制层回调 */

    @Override
    public void onState(final String st, String detail) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (topSub != null) {
                    if ("ready".equals(st)) topSub.setText(t("已连接"));
                    else if ("connecting".equals(st)) topSub.setText(t("连接中…"));
                    else topSub.setText(t("连接断开，重连中…"));
                }
            }
        });
    }

    @Override
    public void onReady(final String name) {
        host = name;
        ui.post(new Runnable() {
            @Override public void run() {
                if (topSub != null) topSub.setText(t("已连接"));
                loadDetail();
                ui.removeCallbacks(logPoller);
                ui.postDelayed(logPoller, 600);
            }
        });
    }

    @Override
    public void onSnapshot(final JSONObject s) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (s == null) return;
                JSONArray services = s.optJSONArray("services");
                if (services == null) return;
                for (int i = 0; i < services.length(); i++) {
                    JSONObject o = services.optJSONObject(i);
                    if (o != null && serviceId.equalsIgnoreCase(o.optString("id", ""))) {
                        String ns = o.optString("state", state);
                        boolean changed = !ns.equalsIgnoreCase(state);
                        state = ns;
                        if (detail == null || changed) {
                            if (detail != null) {
                                // 立即用快照更新状态与元信息，避免整页闪动
                                try {
                                    detail.put("state", ns);
                                    detail.put("port", o.optInt("port", detail.optInt("port", 0)));
                                    detail.put("message", o.optString("message", ""));
                                } catch (Exception ignored) { }
                            }
                            if (!loadingDetail) loadDetail();
                        } else {
                            try {
                                detail.put("port", o.optInt("port", detail.optInt("port", 0)));
                                detail.put("message", o.optString("message", ""));
                                detail.put("cpu", o.optDouble("cpu", 0));
                                detail.put("mem", o.optLong("mem", 0));
                            } catch (Exception ignored) { }
                        }
                        break;
                    }
                }
            }
        });
    }

    @Override public void onAddrs() { }

    @Override
    public void onFatal(final String message) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (topSub != null) topSub.setText(t("连接已断开"));
                toast(friendly(message));
            }
        });
    }

    @Override
    public void onToast(final String message) {
        ui.post(new Runnable() {
            @Override public void run() { toast(friendly(message)); }
        });
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}
