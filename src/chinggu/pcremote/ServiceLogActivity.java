package chinggu.pcremote;

import android.app.Activity;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 服务日志（独立画面）：整屏实时输出。
 *
 * 详情页只留入口，日志不再挤在详情页里——那里既看不全，又会跟参数/更新抢版面。
 */
public class ServiceLogActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_ID = "service_id";
    public static final String EXTRA_NAME = "service_name";

    private Target target;
    private String serviceId;
    private String serviceName;
    private ControlClient client;

    private TextView logView;
    private TextView statusView;
    private ScrollView scroll;
    private final StringBuilder buf = new StringBuilder();
    private int next = 0;
    private int lineCount = 0;
    private LinearLayout footRow;
    private boolean follow = true;
    private boolean connecting = true;
    private final Handler ui = new Handler(Looper.getMainLooper());

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (client != null && client.isReady()) {
                client.logs(serviceId, next, new ControlClient.Callback() {
                    @Override public void onResult(boolean ok, JSONObject data, String error) {
                        if (!ok || data == null) return;
                        next = data.optInt("next", next);
                        JSONArray lines = data.optJSONArray("lines");
                        if (lines != null && lines.length() > 0) {
                            for (int i = 0; i < lines.length(); i++) {
                                buf.append(lines.optString(i, "")).append('\n');
                                lineCount++;
                            }
                            if (buf.length() > 60000) buf.delete(0, buf.length() - 52000);
                            renderLog();
                        }
                        updateStatus();
                    }
                });
            }
            ui.postDelayed(this, 1000);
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
        ui.postDelayed(poller, 400);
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

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_SHORT).show();
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.BG);
        setContentView(root);

        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 6));
        bar.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 44f, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView title = Ui.title(this, TextUtils.isEmpty(serviceName) ? t("服务日志") : serviceName, 19, Ui.TEXT);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(title);
        statusView = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        statusView.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(statusView);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        bar.addView(Ui.textButton(this, t("复制"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (buf.length() == 0) return;
                Ui.copy(ServiceLogActivity.this, t("日志"), buf.toString());
            }
        }));
        bar.addView(Ui.textButton(this, t("清空"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                buf.setLength(0);
                lineCount = 0;
                renderLog();
                updateStatus();
            }
        }));
        root.addView(bar);

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setPadding(Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 10));
        root.addView(wrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        LinearLayout card = Ui.card(this);
        card.setPadding(0, 0, 0, 0);
        wrap.addView(card, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        scroll = new ScrollView(this);
        scroll.setBackground(Ui.round(this, Ui.SURFACE_2, Ui.R16, Ui.DIVIDER, 1f));
        scroll.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        logView = new TextView(this);
        logView.setTextColor(Ui.MONO_COLOR);
        logView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setLineSpacing(Ui.dp(this, 3), 1f);
        logView.setTextIsSelectable(true);
        logView.setText(t("暂无日志"));
        scroll.addView(logView, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override public void onScrollChange(View v, int sx, int sy, int oldSx, int oldSy) {
                boolean atBottom = isAtBottom();
                if (atBottom != follow) {
                    follow = atBottom;
                    updateStatus();
                }
            }
        });

        LinearLayout foot = Ui.row(this);
        foot.setPadding(0, Ui.dp(this, 8), 0, 0);
        TextView tip = Ui.text(this, t("回到底部即可继续自动跟随最新输出"), 11, Ui.FAINT, false);
        foot.addView(tip, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView back = Ui.textButton(this, t("回到底部"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                follow = true;
                scrollToBottom();
                updateStatus();
            }
        });
        foot.addView(back);
        // 已经在底部时这行没有意义，只在自动跟随被用户滚上去打断后才出现。
        foot.setVisibility(follow ? View.GONE : View.VISIBLE);
        footRow = foot;
        wrap.addView(foot);
        Insets.applyPage(this, root, bar, null, wrap);
    }

    private boolean isAtBottom() {
        if (scroll == null) return true;
        View child = scroll.getChildAt(0);
        if (child == null) return true;
        int pad = scroll.getPaddingTop() + scroll.getPaddingBottom();
        int max = Math.max(0, child.getHeight() - (scroll.getHeight() - pad));
        return scroll.getScrollY() >= max - Ui.dp(this, 24);
    }

    private void scrollToBottom() {
        if (scroll == null) return;
        scroll.post(new Runnable() {
            @Override public void run() {
                View child = scroll.getChildAt(0);
                if (child == null) return;
                int pad = scroll.getPaddingTop() + scroll.getPaddingBottom();
                int max = Math.max(0, child.getHeight() - (scroll.getHeight() - pad));
                scroll.scrollTo(0, max);
            }
        });
    }

    private void renderLog() {
        if (logView == null) return;
        logView.setText(buf.length() == 0 ? t("暂无日志") : buf.toString());
        if (follow) scrollToBottom();
    }

    private void updateStatus() {
        if (statusView == null) return;
        String s;
        if (connecting) s = t("连接中…");
        else if (!clientReady()) s = t("已断开 · 正在重连");
        else s = t("实时输出") + " · " + lineCount + " " + t("行") + (follow ? "" : " · " + t("已暂停跟随"));
        statusView.setText(s);
        if (footRow != null) footRow.setVisibility(follow ? View.GONE : View.VISIBLE);
    }

    private boolean clientReady() {
        return client != null && client.isReady();
    }

    // ---------------- ControlClient.Listener

    @Override public void onState(String state, String detail) {
        connecting = !"ready".equals(state) && !"connected".equals(state);
        updateStatus();
    }

    @Override public void onReady(String host) {
        connecting = false;
        updateStatus();
        if (next == 0) {
            ui.removeCallbacks(poller);
            ui.postDelayed(poller, 300);
        }
    }

    @Override public void onSnapshot(JSONObject snapshot) {
        // 日志画面不关心快照
    }

    @Override public void onAddrs() { }

    @Override public void onFatal(String message) {
        connecting = false;
        if (statusView != null) statusView.setText(TextUtils.isEmpty(message) ? t("连接失败") : message);
    }

    @Override public void onToast(String message) {
        if (!TextUtils.isEmpty(message)) toast(message);
    }
}
