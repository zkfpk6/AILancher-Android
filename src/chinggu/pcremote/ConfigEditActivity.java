package chinggu.pcremote;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONObject;

/**
 * 配置文件内容编辑（Android）：
 * 路径指向电脑本机 → 只读展示；文件内容可编辑，保存时由Windows校验并自动备份 `.bak.json`。
 */
public class ConfigEditActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_ID = "service_id";
    public static final String EXTRA_KEY = "config_key";
    public static final String EXTRA_LABEL = "config_label";

    private Target target;
    private String serviceId, key, label;
    private ControlClient client;
    private EditText editor;
    private TextView pathView, statusView, topSub;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private boolean loading;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.apply(this);
        Theme.sync(this);
        target = Target.parse(getIntent().getStringExtra(EXTRA_URL));
        serviceId = getIntent().getStringExtra(EXTRA_ID);
        key = getIntent().getStringExtra(EXTRA_KEY);
        label = getIntent().getStringExtra(EXTRA_LABEL);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        build();
        if (target == null || TextUtils.isEmpty(serviceId) || TextUtils.isEmpty(key)) {
            toast(t("参数无效"));
            return;
        }
        client = new ControlClient(this, target, this);
        client.start();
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
        TextView title = Ui.title(this, TextUtils.isEmpty(label) ? key : label, 19, Ui.TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        topSub = Ui.text(this, t("配置文件"), 11.5f, Ui.MUTED, false);
        topSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(topSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        root.addView(bar);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 28));

        LinearLayout card = Ui.card(this);
        TextView pl = Ui.sectionLabel(this, t("路径（只读）"));
        card.addView(pl);
        pathView = Ui.readOnly(this, "—");
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        plp.topMargin = Ui.dp(this, 8);
        card.addView(pathView, plp);

        TextView cl = Ui.sectionLabel(this, t("内容"));
        cl.setPadding(0, Ui.dp(this, 18), 0, 0);
        card.addView(cl);
        editor = new EditText(this);
        editor.setTextColor(Ui.TEXT);
        editor.setHintTextColor(Ui.FAINT);
        editor.setHint("{\n  \"key\": \"value\"\n}");
        editor.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        editor.setTypeface(Typeface.MONOSPACE);
        editor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setBackground(Ui.round(this, Ui.SURFACE_2, 16, 0, 0));
        editor.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        editor.setMinLines(12);
        editor.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        LinearLayout.LayoutParams elp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        elp.topMargin = Ui.dp(this, 8);
        card.addView(editor, elp);

        statusView = Ui.text(this, "", 12, Ui.MUTED, false);
        statusView.setPadding(0, Ui.dp(this, 10), 0, 0);
        card.addView(statusView);

        LinearLayout acts = Ui.row(this);
        acts.setPadding(0, Ui.dp(this, 14), 0, 0);
        acts.addView(Ui.button(this, R.drawable.ic_check, t("保存"), Ui.BTN_FILLED, new View.OnClickListener() {
            @Override public void onClick(View v) { save(); }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        card.addView(acts);

        content.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        ScrollView scroll = Ui.scroll(this, content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }

    private void load() {
        if (client == null || !client.isReady() || loading) return;
        loading = true;
        try {
            JSONObject o = new JSONObject();
            o.put("id2", serviceId);
            o.put("key", key);
            client.request("config-read", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    loading = false;
                    if (!ok || data == null) {
                        statusView.setText(t("读取失败") + "：" + friendly(error));
                        statusView.setTextColor(Ui.DANGER);
                        return;
                    }
                    pathView.setText(data.optString("path", "—"));
                    editor.setText(data.optString("text", ""));
                    topSub.setText(t("已连接"));
                }
            }, 15000);
        } catch (Exception e) { loading = false; }
    }

    private void save() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        try {
            JSONObject o = new JSONObject();
            o.put("id2", serviceId);
            o.put("key", key);
            o.put("text", editor.getText().toString());
            statusView.setText(t("正在校验并保存…"));
            statusView.setTextColor(Ui.MUTED);
            client.request("config-save", o, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    if (ok) {
                        String msg = data == null ? "" : data.optString("message", "");
                        statusView.setText(TextUtils.isEmpty(msg) ? t("已保存") : msg);
                        statusView.setTextColor(Ui.OK);
                        toast(t("已保存"));
                    } else {
                        statusView.setText(t("保存失败") + "：" + friendly(error));
                        statusView.setTextColor(Ui.DANGER);
                        toast(t("保存失败") + "：" + friendly(error));
                    }
                }
            }, 60000);
        } catch (Exception e) { toast(String.valueOf(e.getMessage())); }
    }

    private String friendly(String e) {
        if (e == null || e.isEmpty()) return t("未知错误");
        if (e.startsWith("config-not-found")) return t("找不到这个配置文件");
        if (e.startsWith("service-not-found")) return t("服务不存在");
        if (e.contains("JSON")) return e;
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
