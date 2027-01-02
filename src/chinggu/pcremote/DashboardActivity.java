package chinggu.pcremote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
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
 * 手机控制台主界面（Material 3 / bottom navigation）：
 * 概览、服务（全部启停/更新/模板/详情/日志）、资源（CPU/内存/GPU/磁盘/网络/进程/释放内存）、远程。
 */
public class DashboardActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";
    private static final String TAB_HOME = "home";
    private static final String TAB_SERVICES = "services";
    private static final String TAB_RES = "resources";
    private static final String TAB_REMOTE = "remote";

    private Target target;
    private ControlClient client;
    private Handler ui;
    private String tab = TAB_HOME;
    /** 远程页已构建并且仍挂在 content 下。不能用 previewView.getParent()==content 判断：
     *  previewView 放在卡片里的 FrameLayout 中，直接父节点永远不是 content，会导致每次
     *  快照都重建远程页、把延迟重置成「—」并重新挂预览。 */
    private boolean remotePageBuilt;
    private RemoteClient previewClient;
    private ScreenSurfaceView previewView;
    private TextView previewStatus;
    private TextView previewBadge;
    private TextView previewRes, previewFps, previewRtt;
    private TextView previewConn;
    private View previewConnDot;
    private boolean previewStarting;
    private JSONObject pcUpdate;
    private boolean pcPolling;
    private TextView verLine;
    private JSONObject snap;
    private String state = "connecting";
    private String stateDetail = "";
    private String host = "";
    private boolean fatalShown;
    private boolean refreshing;

    private FrameLayout pageRoot;
    private LinearLayout barWrap;
    private LinearLayout searchHost;
    private EditText searchField;
    private boolean syncingSearch;
    private boolean searchOpen;
    private TextView topTitle, topSub;
    private View topDot;
    private ScrollView scroll;
    private LinearLayout content;
    private LinearLayout bottomWrap;

    private String query = "";
    private String procQuery = "";
    private int procLimit = 80;
    private String filter = "all";
    private String sort = "cpu";

    private final Runnable poller = new Runnable() {
        @Override public void run() {
            if (isFinishing()) return;
            if (client != null && client.isReady() && !refreshing) {
                refreshing = true;
                client.snapshot(snapshotProcs());
            }
            if (TAB_REMOTE.equals(tab)) updatePreviewMeta();
            ui.postDelayed(this, 3000);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        I18n.apply(this);
        Theme.sync(this);
        String rawUrl = getIntent().getStringExtra(EXTRA_URL);
        target = Target.parse(rawUrl);
        if (target == null && (rawUrl == null || rawUrl.trim().isEmpty())) {
            target = Target.parse(Prefs.lastUrl(this));
        }
        if (b != null) tab = b.getString("tab", TAB_HOME);
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
        ui = new Handler(Looper.getMainLooper());
        buildShell();
        if (target == null) {
            toast(t("配对链接无效"));
            return;
        }
        client = new ControlClient(this, target, this);
        client.start();
        renderTab();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("tab", tab);
    }

    @Override
    protected void onResume() {
        super.onResume();
        I18n.apply(this);
        Theme.sync(this);
        ui.removeCallbacks(poller);
        ui.postDelayed(poller, 1200);
        if (client != null && client.isReady()) client.snapshot(snapshotProcs());
        // 远程页还没构建时不要提前起预览：否则会先连上、后创建视图，连接状态更新丢失。
        if (TAB_REMOTE.equals(tab) && remotePageBuilt) startPreview();
    }

    /** 不同页只取需要的进程条数：概览 5 条、服务/远程 0 条、资源 80 条，降低空闲流量。 */
    private int snapshotProcs() {
        if (TAB_HOME.equals(tab)) return 5;
        if (TAB_RES.equals(tab)) return 80;
        return 0;
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(poller);
        stopPreview();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacks(poller);
        stopPreview();
        if (client != null) client.stop();
        super.onDestroy();
    }

    private String t(String zh) { return I18n.t(this, zh); }

    /* ------------------------------------------------------------ 外壳 */

    private void buildShell() {
        // 底栏是覆盖在内容之上的半透明浮层：内容一直画到屏幕底部（手势条区域也有内容），
        // 滚动内容通过 bottom padding 保证最后一项能完整滚到浮层上方，不被底栏遮住。
        pageRoot = new FrameLayout(this);
        pageRoot.setBackgroundColor(Ui.BG);
        setContentView(pageRoot);

        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(Ui.BG);
        pageRoot.addView(shell, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        barWrap = new LinearLayout(this);
        barWrap.setOrientation(LinearLayout.VERTICAL);
        shell.addView(barWrap, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        buildTopBar();
        buildSearchBar();

        content = Ui.pageContent(this);
        scroll = Ui.scroll(this, content);
        scroll.setClipToPadding(false);
        shell.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        bottomWrap = new LinearLayout(this);
        bottomWrap.setOrientation(LinearLayout.VERTICAL);
        // 整个底栏（导航条 + 手势/三键安全区）必须不透明封死，内容只滚到它的上沿；
        // 透明底会让滚动内容从安全区那条带子里透出来（用户反馈：tab 页透、详情页不透，正好弄反）。
        bottomWrap.setBackgroundColor(Ui.SURFACE);
        bottomWrap.setElevation(Ui.dp(this, 8));
        pageRoot.addView(bottomWrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM));
        bottomWrap.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b,
                                                 int ol, int ot, int or, int ob) {
                // 底栏是覆盖式浮层：内容末尾留出与底栏等高的真实占位，最后一项才能滚到栏上方。
                Insets.setContentBottomSpacer(content, b - t);
            }
        });
        rebuildBottom();
        Insets.applyPage(this, pageRoot, barWrap, bottomWrap, content);
    }

    private void buildTopBar() {
        barWrap.removeAllViews();
        LinearLayout bar = Ui.row(this);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 6));
        bar.addView(Ui.iconButton(this, R.drawable.ic_back, Ui.TEXT, 44f, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        LinearLayout nameRow = Ui.row(this);
        topDot = new View(this);
        topDot.setBackground(Ui.circle(this, Ui.FAINT, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8));
        dlp.rightMargin = Ui.dp(this, 7);
        nameRow.addView(topDot, dlp);
        String initialName = target == null ? "Windows" : Target.sanitizeHost(target.display);
        topTitle = Ui.title(this, initialName.isEmpty() ? "Windows" : initialName, 17.5f, Ui.TEXT);
        topTitle.setSingleLine(true);
        topTitle.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(topTitle);
        col.addView(nameRow);
        topSub = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        topSub.setSingleLine(true);
        topSub.setEllipsize(TextUtils.TruncateAt.END);
        topSub.setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, TypedValue.COMPLEX_UNIT_SP);
        topSub.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(topSub);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        bar.addView(Ui.iconButton(this, R.drawable.ic_refresh, Ui.MUTED, 42f, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (client != null && client.isReady()) {
                    v.animate().rotationBy(360f).setDuration(420).start();
                    client.snapshot();
                } else toast(t("尚未连接 Windows"));
            }
        }));
        bar.addView(Ui.iconButton(this, R.drawable.ic_settings, Ui.MUTED, 42f, new View.OnClickListener() {
            @Override public void onClick(View v) { openSettings(); }
        }));
        barWrap.addView(bar);
    }

    /** 常驻搜索栏（位于标题栏下方，独立于 content，快照刷新不会销毁它，输入时不丢焦点/键盘）。 */
    private void buildSearchBar() {
        searchHost = new LinearLayout(this);
        searchHost.setOrientation(LinearLayout.VERTICAL);
        searchHost.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), Ui.dp(this, 8));
        searchHost.setVisibility(View.GONE);
        LinearLayout sb = Ui.row(this);
        sb.setBackground(Ui.round(this, Ui.SURFACE_2, 999, 0, 0));
        sb.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 4), 0);
        sb.addView(Ui.icon(this, R.drawable.ic_search, 18, Ui.FAINT));
        searchField = new EditText(this);
        searchField.setHintTextColor(Ui.FAINT);
        searchField.setTextColor(Ui.TEXT);
        searchField.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        searchField.setSingleLine(true);
        searchField.setBackground(null);
        searchField.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 4), 0);
        searchField.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        searchField.setInputType(InputType.TYPE_CLASS_TEXT);
        searchField.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (syncingSearch) return;
                onSearchText(s == null ? "" : s.toString());
            }
        });
        sb.addView(searchField, new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f));
        sb.addView(Ui.iconButton(this, R.drawable.ic_close, Ui.FAINT, 36f, new View.OnClickListener() {
            @Override public void onClick(View v) { setSearchText(""); }
        }));
        searchHost.addView(sb);
        barWrap.addView(searchHost);
    }

    /** 同步搜索栏可见性 / 提示 / 文本（仅切页或清空时调用，不打断输入）。 */
    private void updateSearchBar() {
        if (searchHost == null || searchField == null) return;
        boolean show = searchOpen && (TAB_SERVICES.equals(tab) || TAB_RES.equals(tab));
        searchHost.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) return;
        boolean svc = TAB_SERVICES.equals(tab);
        String want = svc ? (query == null ? "" : query) : (procQuery == null ? "" : procQuery);
        syncingSearch = true;
        searchField.setHint(svc ? t("搜索服务") : t("搜索进程名 / PID / 服务…"));
        if (!want.equals(searchField.getText().toString())) {
            searchField.setText(want);
            searchField.setSelection(searchField.getText().length());
        }
        syncingSearch = false;
    }

    private void toggleSearch() {
        searchOpen = !searchOpen;
        updateSearchBar();
        if (searchOpen && searchField != null) {
            searchField.requestFocus();
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager)
                    getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(searchField, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);
        } else if (searchField != null) {
            searchField.clearFocus();
        }
    }

    private void setSearchText(String s) {
        if (searchField == null) return;
        syncingSearch = true;
        searchField.setText(s == null ? "" : s);
        if (s != null && !s.isEmpty()) searchField.setSelection(searchField.getText().length());
        syncingSearch = false;
        onSearchText(s == null ? "" : s);
    }

    private void onSearchText(String s) {
        String q = s.trim();
        if (TAB_SERVICES.equals(tab)) {
            if (q.equals(query)) return;
            query = q;
            renderTab();
        } else if (TAB_RES.equals(tab)) {
            if (q.equals(procQuery)) return;
            procQuery = q;
            procLimit = 80;
            renderTab();
        }
    }

    private void updateTopBar() {
        if (topSub == null) return;
        boolean ready = client != null && client.isReady();
        int color = ready ? Ui.OK : ("connecting".equals(state) ? Ui.WARN : Ui.FAINT);
        if (topDot != null) topDot.setBackground(Ui.circle(this, color, 0));
        String endpoint = client == null ? "" : client.currentEndpoint();
        // 远程 tab 的画面来自独立预览连接，顶栏必须显示它真正连上的地址，不能和控制连接各选一个端点。
        if (TAB_REMOTE.equals(tab) && previewClient != null && previewClient.isReady()) {
            String pep = previewClient.currentEndpoint();
            if (pep != null && !pep.isEmpty()) endpoint = pep;
        }
        if (endpoint.isEmpty() && target != null && !target.endpoints.isEmpty()) {
            endpoint = target.endpoints.get(0).label();
        }
        if (endpoint.isEmpty()) endpoint = lastEndpoint();
        if (ready) {
            topSub.setText(endpoint.isEmpty() ? t("已连接") : endpoint);
        } else if ("connecting".equals(state)) {
            topSub.setText(endpoint.isEmpty() ? t("连接中…") : endpoint);
        } else {
            topSub.setText(endpoint.isEmpty() ? t("连接中断，重连中…") : endpoint);
        }
        String name = Target.sanitizeHost(host);
        if (name.isEmpty()) {
            String fromClient = client != null ? Target.sanitizeHost(client.hostName()) : "";
            name = !fromClient.isEmpty() ? fromClient
                    : (target == null ? "Windows" : Target.sanitizeHost(target.display));
        }
        if (name.isEmpty()) name = "Windows";
        topTitle.setText(name);
    }

    private String lastEndpoint() {
        if (target == null) return "";
        for (Prefs.Host h : Prefs.hosts(this)) {
            if (target.url.equals(h.url) || target.code.equals(Target.parse(h.url) == null ? "" : Target.parse(h.url).code))
                return h.lastEndpoint == null ? "" : h.lastEndpoint;
        }
        return "";
    }

    private void rebuildBottom() {
        bottomWrap.removeAllViews();
        View line = new View(this);
        line.setBackgroundColor(Ui.DIVIDER);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 1));
        bottomWrap.addView(line, llp);
        String[] ids = {TAB_HOME, TAB_SERVICES, TAB_RES, TAB_REMOTE};
        String[] labels = {t("概览"), t("服务"), t("资源"), t("远程")};
        int[] icons = {R.drawable.ic_home, R.drawable.ic_services, R.drawable.ic_resources, R.drawable.ic_remote};
        bottomWrap.addView(Ui.bottomNav(this, ids, labels, icons, tab, new Ui.OnNav() {
            @Override public void onNav(String id) {
                switchTab(id);
            }
        }));
    }

    private void switchTab(String id) {
        if (!TAB_REMOTE.equals(id)) stopPreview();
        tab = id;
        searchOpen = false;
        query = "";
        procQuery = "";
        filter = "all";
        if (searchField != null) {
            searchField.clearFocus();
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchField.getWindowToken(), 0);
        }
        scroll.scrollTo(0, 0);
        rebuildBottom();
        renderTab();
    }

    private void openSettings() {
        if (target == null) return;
        Intent i = new Intent(this, SettingsActivity.class);
        i.putExtra(SettingsActivity.EXTRA_URL, target.url);
        startActivity(i);
    }

    private void openHistory() {
        if (target == null) return;
        Intent i = new Intent(this, HistoryActivity.class);
        i.putExtra(HistoryActivity.EXTRA_URL, target.url);
        startActivity(i);
    }

    private void openHardware() {
        if (target == null) return;
        Intent i = new Intent(this, HardwareActivity.class);
        i.putExtra(HardwareActivity.EXTRA_URL, target.url);
        startActivity(i);
    }

    private void openRemote() {
        if (target == null) return;
        stopPreview();
        Intent i = new Intent(this, ScreenActivity.class);
        i.putExtra(ScreenActivity.EXTRA_URL, target.url);
        startActivity(i);
    }

    /* ---------------------------- 远程 */

    private final RemoteClient.Listener previewListener = new RemoteClient.Listener() {
        @Override public void onConnecting(String label) {
            if (previewStatus != null) previewStatus.setText(t("正在连接远程画面…"));
        }
        @Override public void onReady(String label) {
            if (previewStatus != null && previewStatus.getText().length() > 0) previewStatus.setText("");
            setPreviewConn(t("已连接"), Ui.OK);
            updatePreviewMeta();
        }
        @Override public void onRetry(String label) {
            if (previewStatus != null) previewStatus.setText(t("正在重连远程画面…"));
            if (previewRtt != null) previewRtt.setText("—");
            setPreviewConn(t("正在重新连接…"), Ui.WARN);
        }
        @Override public void onFatal(String message) {
            if (previewStatus != null) previewStatus.setText(t("远程画面不可用") + "：" + friendly(message));
            if (previewRtt != null) previewRtt.setText("—");
            setPreviewConn(t("远程画面不可用"), Ui.DANGER);
            stopPreview();
        }
        @Override public void onStatus(String host, int width, int height, int fps, boolean adaptive) {
            if (width > 0 && height > 0 && previewRes != null) previewRes.setText(width + " × " + height);
            // 低清预览固定 360p / 30fps；服务端 status 里的 fps/height 是全屏画面设置，
            // 不能拿来当预览元信息，否则会显示 1080p / 45fps 甚至空值。
            if (previewBadge != null) previewBadge.setText(t("低清预览") + " · 360p · 30 fps");
        }
        @Override public void onFrame(Bitmap bmp, int width, int height) {
            if (previewView != null) previewView.setFrame(bmp, width, height);
            if (width > 0 && height > 0 && previewRes != null) previewRes.setText(width + " × " + height);
            if (previewStatus != null && previewStatus.getText().length() > 0) previewStatus.setText("");
        }
        @Override public void onStats(double fps, int rttMs, long frames) {
            // 预览档位固定 30fps；静态画面会被服务端去重，实测帧率低于 30 不代表档位变了。
            // 预览 ping 未返回时 onStats 会带 -1 把刚显示的延迟冲掉，这里同样回退控制连接。
            int r = rttMs > 0 ? rttMs : (client == null ? -1 : client.rtt());
            if (previewRtt != null) previewRtt.setText(r > 0 ? r + " ms" : "—");
        }
        @Override public void onToast(String message) { }
    };

    private final ScreenSurfaceView.Input previewInput = new ScreenSurfaceView.Input() {
        @Override public void move(float x, float y) { }
        @Override public void button(float x, float y, int button, boolean down) { }
        @Override public void click(float x, float y, int button) { }
        @Override public void wheel(int dy) { }
        @Override public void haptic() { }
    };

    private void startPreview() {
        if (target == null || previewClient != null) return;
        previewStarting = true;
        previewClient = new RemoteClient(this, target, previewListener);
        previewClient.previewMode(360, 30);
        previewClient.start();
        previewStarting = false;
    }

    private void stopPreview() {
        if (previewClient != null) {
            previewClient.stop();
            previewClient = null;
        }
    }

    private void setPreviewConn(String text, int color) {
        if (previewConnDot != null) previewConnDot.setBackground(Ui.circle(this, color, 0));
        if (previewConn != null) {
            String ep = previewClient == null ? lastEndpoint() : previewClient.currentEndpoint();
            if (ep == null || ep.isEmpty()) ep = lastEndpoint();
            previewConn.setText(text + (ep == null || ep.isEmpty() ? "" : " · " + ep));
            previewConn.setTextColor(color == Ui.OK ? Ui.MUTED : color);
        }
    }

    private void updatePreviewMeta() {
        if (target != null && previewRtt != null) {
            int r = previewClient == null ? -1 : previewClient.rtt();
            // 预览连接只收帧时 onStats 不一定触发；预览 ping 还没回来就先借控制连接的 rtt，
            // 避免静态桌面一直显示「—」。
            if (r <= 0 && client != null) r = client.rtt();
            if (r > 0) previewRtt.setText(r + " ms");
            else if (previewRtt.getText().length() == 0) previewRtt.setText("—");
        }
    }

    private void renderRemote() {
        addHeader(t("远程"), "");

        LinearLayout hostCard = Ui.card(this);
        LinearLayout hr = Ui.row(this);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        View dot = new View(this);
        boolean previewReady = previewClient != null && previewClient.isReady();
        dot.setBackground(Ui.circle(this, previewReady ? Ui.OK : Ui.FAINT, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8));
        dlp.rightMargin = Ui.dp(this, 8);
        hr.addView(dot, dlp);
        LinearLayout hcol = new LinearLayout(this);
        hcol.setOrientation(LinearLayout.VERTICAL);
        String name = Target.sanitizeHost(host);
        if (name.isEmpty()) name = target == null ? "Windows" : Target.sanitizeHost(target.display);
        if (name.isEmpty()) name = "Windows";
        hcol.addView(Ui.title(this, name, 16, Ui.TEXT));
        String ep = lastEndpoint();
        if (ep == null || ep.isEmpty()) ep = "—";
        TextView sub = Ui.text(this, t("连接中…") + " · " + ep, 11.5f, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 3), 0, 0);
        hcol.addView(sub);
        previewConnDot = dot;
        previewConn = sub;
        if (previewClient != null && previewClient.isReady()) setPreviewConn(t("已连接"), Ui.OK);
        hr.addView(hcol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        hostCard.addView(hr);
        content.addView(hostCard, lpTop(8));

        LinearLayout pc = Ui.card(this);
        pc.setPadding(0, 0, 0, 0);
        FrameLayout box = new FrameLayout(this);
        box.setBackground(Ui.round(this, RemoteTheme.CANVAS, Ui.R16, 0, 0));
        box.setClipToOutline(true);
        // 换主题/重建页面时，旧 ScreenSurfaceView 里的最后一帧会随旧 View 一起丢掉；
        // 先复制出来垫到新 View，避免静态桌面在重连前一直黑屏 + “正在连接…”。
        Bitmap carry = null;
        int carryW = 0, carryH = 0;
        if (previewView != null) {
            carry = previewView.copyFrame();
            carryW = previewView.frameWidth();
            carryH = previewView.frameHeight();
        }
        previewView = new ScreenSurfaceView(this);
        previewView.setInput(previewInput);
        if (carry != null && carryW > 0 && carryH > 0) previewView.setFrame(carry, carryW, carryH);
        box.addView(previewView, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        previewStatus = Ui.centered(this, t("正在连接远程画面…"), 13, RemoteTheme.MUTED, false);
        if (carry != null) previewStatus.setText("");
        box.addView(previewStatus, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        View tap = new View(this);
        tap.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openRemote(); }
        });
        box.addView(tap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        int w = getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 40);
        int h = Math.max(Ui.dp(this, 150), (int) (w * 0.5f));
        pc.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h));
        LinearLayout cap = Ui.row(this);
        cap.setGravity(Gravity.CENTER_VERTICAL);
        cap.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), Ui.dp(this, 12));
        previewBadge = Ui.text(this, t("低清预览") + " · 360p · 30 fps", 11.5f, Ui.MUTED, false);
        previewBadge.setSingleLine(true);
        previewBadge.setEllipsize(TextUtils.TruncateAt.END);
        previewBadge.setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, TypedValue.COMPLEX_UNIT_SP);
        cap.addView(previewBadge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView tapHint = Ui.text(this, t("轻触进入全屏"), 11.5f, Ui.PRIMARY, true);
        tapHint.setSingleLine(true);
        tapHint.setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, TypedValue.COMPLEX_UNIT_SP);
        tapHint.setPadding(Ui.dp(this, 8), 0, 0, 0);
        cap.addView(tapHint);
        pc.addView(cap);
        content.addView(pc, lpTop(10));

        LinearLayout meta = Ui.card(this);
        LinearLayout mr = Ui.row(this);
        previewRes = metricCol(mr, t("分辨率"), "640 × 360");
        previewFps = metricCol(mr, t("帧率"), "30 fps");
        previewRtt = metricCol(mr, t("延迟"), "—");
        meta.addView(mr);
        TextView note = Ui.text(this, t("预览为低清只读画面，进入全屏后才能操作 Windows"), 11, Ui.FAINT, false);
        note.setPadding(0, Ui.dp(this, 10), 0, 0);
        meta.addView(note);
        content.addView(meta, lpTop(10));

        LinearLayout acts = Ui.row(this);
        acts.addView(Ui.button(this, R.drawable.ic_remote, t("全屏控制"), Ui.BTN_FILLED, new View.OnClickListener() {
            @Override public void onClick(View v) { openRemote(); }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        acts.addView(Ui.hspace(this, 8));
        acts.addView(Ui.button(this, R.drawable.ic_refresh, t("重连预览"), Ui.BTN_OUTLINED, new View.OnClickListener() {
            @Override public void onClick(View v) {
                stopPreview();
                if (previewStatus != null) previewStatus.setText(t("正在连接远程画面…"));
                startPreview();
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 44), 1f));
        content.addView(acts, lpTop(12));

        LinearLayout tips = Ui.card(this);
        tips.addView(Ui.text(this, t("全屏手势"), 13, Ui.TEXT, true));
        String[] lines = {
                t("轻触 = 鼠标左键，双指滑动 = 滚轮"),
                t("长按后拖动 = 按住左键拖动窗口"),
                t("切到后台或锁屏时预览会暂停，省流量"),
        };
        for (String line : lines) {
            TextView tv = Ui.text(this, "· " + line, 11.5f, Ui.MUTED, false);
            tv.setPadding(0, Ui.dp(this, 7), 0, 0);
            tips.addView(tv);
        }
        content.addView(tips, lpTop(10));

        remotePageBuilt = true;
        startPreview();
    }

    private TextView metricCol(LinearLayout row, String label, String value) {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, label, 11, Ui.MUTED, false));
        TextView v = Ui.title(this, value, 16, Ui.TEXT);
        v.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(v);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return v;
    }

    /* ------------------------------------------------------------ 控制层回调 */

    @Override
    public void onState(String st, String detail) {
        state = st;
        stateDetail = detail == null ? "" : detail;
        updateTopBar();
    }

    @Override
    public void onReady(String name) {
        host = Target.sanitizeHost(name);
        if (target != null && !host.isEmpty() && !host.equals(target.display)) {
            Prefs.rename(this, target.url, host);
        }
        state = "ready";
        updateTopBar();
        if (client != null) {
            // 连上电脑即缓存Windows token / 镜像站配置，设置页同步开关开启时直接生效
            client.request("settings", null, new ControlClient.Callback() {
                @Override public void onResult(boolean ok, JSONObject data, String error) {
                    if (ok && data != null) Prefs.cachePcSettings(DashboardActivity.this, data);
                }
            });
            client.snapshot(snapshotProcs());
        }
    }

    @Override
    public void onSnapshot(JSONObject snapshot) {
        refreshing = false;
        snap = snapshot;
        String h = Target.sanitizeHost(snapshot.optString("host", ""));
        if (!h.isEmpty()) host = h;
        updateTopBar();
        renderTab();
        updateTopBar();
    }

    @Override public void onAddrs() { }
    @Override public void onToast(String message) { toast(friendly(message)); }

    @Override
    public void onFatal(String message) {
        if (fatalShown) return;
        fatalShown = true;
        Ui.dialog(this, t("连接失败"), friendly(message), t("更换 Windows"), t("关闭"), new Runnable() {
            @Override public void run() { finish(); }
        }).show();
    }

    /* ------------------------------------------------------------ 内容渲染 */

    private void renderTab() {
        if (content == null) return;
        updateSearchBar();
        if (TAB_REMOTE.equals(tab) && remotePageBuilt) {
            // 快照刷新时不要重建远程页，否则预览会被反复移除/重连。
            if (previewClient == null && !previewStarting) startPreview();
            updatePreviewMeta();
            return;
        }
        int y = scroll.getScrollY();
        content.removeAllViews();
        remotePageBuilt = false;
        if (TAB_HOME.equals(tab)) renderHome();
        else if (TAB_SERVICES.equals(tab)) renderServices();
        else if (TAB_REMOTE.equals(tab)) renderRemote();
        else renderResources();
        scroll.post(new Runnable() {
            @Override public void run() { scroll.scrollTo(0, Math.min(y, scroll.getChildAt(0) == null ? 0 : scroll.getChildAt(0).getHeight() - scroll.getHeight())); }
        });
    }

    private LinearLayout.LayoutParams lpTop(int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, topDp);
        return lp;
    }

    /** 「标签 + 进度条 + 数值」一行（资源页 GPU / 磁盘复用）。 */
    private LinearLayout meterLine(String label, float pctValue, int color, String value) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView l = Ui.text(this, label, 11.5f, Ui.MUTED, false);
        row.addView(l, new LinearLayout.LayoutParams(Ui.dp(this, 62), ViewGroup.LayoutParams.WRAP_CONTENT));
        Ui.Meter m = new Ui.Meter(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(0, Ui.dp(this, 8), 1f);
        mlp.leftMargin = Ui.dp(this, 6);
        mlp.rightMargin = Ui.dp(this, 10);
        row.addView(m, mlp);
        m.set(pctValue, color);
        if (value != null && !value.isEmpty()) row.addView(Ui.text(this, value, 11.5f, Ui.MUTED, false));
        return row;
    }

    /** 资源磁贴：标题、大数值、整条进度条、底部一行说明；条左右不放任何文字。 */
    /** 资源磁贴：固定 112dp 高、单行脚注，左右两列基线严格对齐。 */
    private LinearLayout resourceTile(String label, String value, String sub, float pctValue, int color) {
        LinearLayout tile = Ui.card(this);
        tile.setMinimumHeight(Ui.dp(this, 112));
        tile.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        tile.addView(Ui.text(this, label, 11.5f, Ui.MUTED, false));
        TextView v = Ui.title(this, value, 20, Ui.TEXT);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setAutoSizeTextTypeUniformWithConfiguration(13, 20, 1, TypedValue.COMPLEX_UNIT_SP);
        v.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 10));
        tile.addView(v);
        Ui.Meter m = new Ui.Meter(this);
        tile.addView(m, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6)));
        m.set(pctValue, color);
        TextView s = Ui.text(this, sub, 11, Ui.FAINT, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setPadding(0, Ui.dp(this, 10), 0, 0);
        tile.addView(s);
        return tile;
    }

    /** 进度条块：标签与数值在条的上方，条本身整条铺满。 */
    /** 两列磁贴网格：左右等宽，中间固定 8dp 间距。 */
    private LinearLayout twoTileRow(View left, View right) {
        LinearLayout row = Ui.row(this);
        row.addView(left, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Ui.hspace(this, 8));
        row.addView(right, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        return row;
    }

    /** GPU 型号/温度/功耗说明，单行放在 GPU 磁贴上方，不占资源磁贴槽位。 */
    /** 磁盘磁贴：两列网格用，内容改为上下排，避免半宽卡片文字挤压。 */
    /** 磁盘磁贴：与资源磁贴同高同网格，一行 2 个；显示盘符、占用率、已用/总量与介质。 */
    private LinearLayout diskCard(JSONObject d) {
        long total = d.optLong("total", 0), free = d.optLong("free", 0);
        long usedB = Math.max(0, total - free);
        float usedPct = total > 0 ? (float) (usedB * 100.0 / total) : 0f;
        String media = d.optString("media", "");
        String sub = bytes(usedB) + " / " + bytes(total) + (media.isEmpty() ? "" : " · " + media);
        return resourceTile(d.optString("name", "Disk"), pct(usedPct), sub, usedPct, Ui.PRIMARY);
    }


    private void addHeader(String title, String trailing) {        LinearLayout row = Ui.row(this);
        TextView t = Ui.title(this, title, 25, Ui.TEXT);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (trailing != null && !trailing.isEmpty()) row.addView(Ui.text(this, trailing, 12, Ui.MUTED, false));
        content.addView(row);
    }

    /** 标题右侧搜索入口：点开才出现搜索条，平时不占页面高度。 */
    private void addHeaderWithSearch(String title) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView t = Ui.title(this, title, 25, Ui.TEXT);
        row.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        row.addView(Ui.iconButton(this, R.drawable.ic_search, Ui.MUTED, 40f,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { toggleSearch(); }
                }));
        content.addView(row);
    }

    private void addSection(String label) {
        TextView s = Ui.sectionHeader(this, label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, Ui.S24);
        content.addView(s, lp);
    }

    /* ---------------------------- 概览 */

    /** 概览版本行：点一下检查 Windows 本体更新；发现新版本后再点执行安装。 */
    private void pcUpdateAction() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        String phase = pcUpdate == null ? "" : pcUpdate.optString("phase", "idle");
        if ("available".equals(phase)) {
            final String latest = pcUpdate.optString("latest", "");
            Ui.confirm(this, t("安装 Windows 更新"),
                    t("Windows 会下载并替换程序，然后自动重启；正在运行的服务会停止。安装期间请保持连接。"),
                    t("安装") + (latest.isEmpty() ? "" : " " + latest), new Runnable() {
                        @Override public void run() { installPcUpdate(); }
                    });
            return;
        }
        if ("checking".equals(phase) || "downloading".equals(phase)
                || "installing".equals(phase) || "restarting".equals(phase)) return;
        checkPcUpdate();
    }

    private void checkPcUpdate() {
        if (client == null || !client.isReady()) return;
        if (pcUpdate == null) pcUpdate = new JSONObject();
        try { pcUpdate.put("phase", "checking"); } catch (Exception ignored) { }
        updatePcUpdateRow();
        client.request("app-update-check", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) pcUpdate = data;
                else toast(t("操作失败") + "：" + friendly(error));
                updatePcUpdateRow();
                startPcPolling();
            }
        });
    }

    private void installPcUpdate() {
        if (client == null || !client.isReady()) return;
        client.request("app-update-install", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) pcUpdate = data;
                else toast(t("操作失败") + "：" + friendly(error));
                updatePcUpdateRow();
                startPcPolling();
            }
        });
    }

    private void startPcPolling() {
        if (pcPolling) return;
        pcPolling = true;
        ui.postDelayed(new Runnable() {
            @Override public void run() { pollPcUpdate(0); }
        }, 700);
    }

    private void pollPcUpdate(final int n) {
        if (!pcPolling || isFinishing()) return;
        if (client == null || !client.isReady() || n > 75) { pcPolling = false; return; }
        client.request("app-update-status", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) pcUpdate = data;
                updatePcUpdateRow();
                String phase = pcUpdate == null ? "" : pcUpdate.optString("phase", "");
                boolean busy = "checking".equals(phase) || "downloading".equals(phase)
                        || "installing".equals(phase) || "restarting".equals(phase);
                if (busy) ui.postDelayed(new Runnable() {
                    @Override public void run() { pollPcUpdate(n + 1); }
                }, 1000);
                else pcPolling = false;
            }
        });
    }

    private void updatePcUpdateRow() {
        if (verLine == null || snap == null) return;
        String base = snap.optString("os", "Windows") + " · AILancher " + snap.optString("version", "—");
        String phase = pcUpdate == null ? "idle" : pcUpdate.optString("phase", "idle");
        String tail;
        int color = Ui.MUTED;
        if ("checking".equals(phase)) { tail = " · " + t("检查更新中…"); color = Ui.BLUE; }
        else if ("available".equals(phase)) {
            tail = " · " + t("更新到") + " " + pcUpdate.optString("latest", "") + " ›";
            color = Ui.WARN;
        } else if ("downloading".equals(phase)) { tail = " · " + t("下载中…"); color = Ui.BLUE; }
        else if ("installing".equals(phase)) { tail = " · " + t("安装中…"); color = Ui.BLUE; }
        else if ("restarting".equals(phase)) { tail = " · " + t("重启中…"); color = Ui.BLUE; }
        else if ("up-to-date".equals(phase)) { tail = " · " + t("已是最新") ; color = Ui.OK; }
        else if ("error".equals(phase)) { tail = " · " + t("检查失败，点此重试"); color = Ui.DANGER; }
        else { tail = " · " + t("检查更新") + " ›"; }
        verLine.setText(base + tail);
        verLine.setTextColor(color);
    }

    private void renderHome() {
        if (snap == null) {
            addHeader(t("概览"), null);
            LinearLayout wait = Ui.card(this);
            wait.setGravity(Gravity.CENTER_HORIZONTAL);
            wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 42), Ui.dp(this, 18), Ui.dp(this, 42));
            wait.addView(Ui.icon(this, R.drawable.ic_cloud, 30, Ui.FAINT));
            TextView tv = Ui.centered(this, t("连接中…"), 14, Ui.MUTED, false);
            tv.setPadding(0, Ui.dp(this, 10), 0, 0);
            wait.addView(tv);
            content.addView(wait, lpTop(16));
            return;
        }

        JSONObject stats = snap.optJSONObject("stats");
        JSONObject counts = snap.optJSONObject("counts");
        int total = counts == null ? 0 : counts.optInt("total", 0);
        int running = counts == null ? 0 : counts.optInt("running", 0);

        // 版本行：全应用唯一的 Windows 本体更新入口。
        verLine = Ui.text(this, "", 11.5f, Ui.FAINT, false);
        verLine.setPadding(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 6));
        verLine.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pcUpdateAction(); }
        });
        Ui.press(verLine, Ui.round(this, Color.TRANSPARENT, 10, 0, 0));
        content.addView(verLine);
        updatePcUpdateRow();

        content.addView(entryCard(), lpTop(8));
        content.addView(quickTiles(), lpTop(12));

        // 服务区：标题 + 计数 + 全部；下面是 2 列服务磁贴（可直接启停）。
        LinearLayout sHead = Ui.row(this);
        sHead.setGravity(Gravity.CENTER_VERTICAL);
        sHead.setPadding(Ui.dp(this, 2), 0, Ui.dp(this, 2), 0);
        sHead.addView(Ui.sectionHeader(this, t("服务")));
        TextView cnt = Ui.text(this, "  " + running + " / " + total, 11.5f, Ui.FAINT, false);
        cnt.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), 0, 0);
        sHead.addView(cnt, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        sHead.addView(Ui.textButton(this, t("全部") + " ›", new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(TAB_SERVICES); }
        }));
        content.addView(sHead, lpTop(20));
        content.addView(serviceGrid(), lpTop(8));

        // 资源摘要
        if (stats != null) {
            double cpu = stats.optDouble("cpu", 0);
            long memUsed = stats.optLong("memUsed", 0), memTotal = stats.optLong("memTotal", 0);
            double memPct = stats.optDouble("memPct", memTotal > 0 ? memUsed * 100.0 / memTotal : 0);
            double netDown = stats.optDouble("netDown", 0), netUp = stats.optDouble("netUp", 0);
            JSONObject gpu = stats.optJSONObject("gpu");
            addSection(t("资源"));
            LinearLayout r1 = Ui.row(this);
            r1.addView(miniStat(t("处理器"), pct(cpu),
                            stats.optInt("cores", 0) + " " + t("核") + tempSuffix(stats.optDouble("cpuTemp", 0)),
                            cpu, Ui.PRIMARY),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r1.addView(Ui.hspace(this, 10));
            r1.addView(miniStat(t("内存"), pct(memPct), bytes(memUsed) + " / " + bytes(memTotal), memPct, Ui.BLUE),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            content.addView(r1, lpTop(10));

            LinearLayout r2 = Ui.row(this);
            r2.addView(miniStat(t("整机网络"), "↓ " + rate(netDown), "↑ " + rate(netUp), 0, Ui.OK),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            r2.addView(Ui.hspace(this, 10));
            String gpuVal = gpu == null ? "—" : pct(gpu.optDouble("threeD", 0));
            String gpuSub = gpu == null ? t("未检测到 GPU")
                    : bytes(gpu.optLong("memUsed", 0)) + " / " + bytes(gpu.optLong("memTotal", 0));
            r2.addView(miniStat(t("显卡"), gpuVal, gpuSub, gpu == null ? 0 : gpu.optDouble("threeD", 0), Ui.PRIMARY),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            content.addView(r2, lpTop(10));
        }

        // Top 进程
        JSONArray procs = snap.optJSONArray("procs");
        if (procs != null && procs.length() > 0) {
            addSection(t("占用最高的进程"));
            LinearLayout pc = Ui.card(this);
            pc.setPadding(Ui.dp(this, 14), Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4));
            int n = Math.min(5, procs.length());
            for (int i = 0; i < n; i++) {
                JSONObject p = procs.optJSONObject(i);
                if (p == null) continue;
                if (i > 0) pc.addView(Ui.listDivider(this));
                pc.addView(procRow(p, false));
            }
            Ui.press(pc, Ui.round(this, Ui.SURFACE, Ui.R18, 0, 0));
            pc.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { switchTab(TAB_RES); }
            });
            content.addView(pc, lpTop(10));
        }
    }

    /** 概览首屏的「进入桌面」大卡：深色 16:9 观感，点一下直接进全屏。 */
    private LinearLayout entryCard() {
        final int bg = Ui.HERO;
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.round(this, bg, Ui.R18, 0, 0));
        card.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        card.setMinimumHeight(Ui.dp(this, 168));

        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        TextView pill = Ui.centered(this, t("在线"), 10.5f, Ui.ON_HERO_OK, true);
        pill.setBackground(Ui.pill(this, Ui.HERO_OK_SOFT, 0));
        pill.setPadding(Ui.dp(this, 8), Ui.dp(this, 3), Ui.dp(this, 8), Ui.dp(this, 3));
        top.addView(pill);
        TextView hostName = Ui.text(this, host == null || host.isEmpty() ? "Windows" : host, 13f, Ui.ON_HERO, true);
        hostName.setSingleLine(true);
        hostName.setEllipsize(TextUtils.TruncateAt.END);
        hostName.setPadding(Ui.dp(this, 8), 0, 0, 0);
        top.addView(hostName, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        card.addView(top);

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        mid.setPadding(0, Ui.dp(this, 24), 0, Ui.dp(this, 18));
        mid.addView(Ui.icon(this, R.drawable.ic_remote, 34, Ui.HERO_MUTED));
        TextView go = Ui.centered(this, t("进入桌面") + "  ›", 14f, Ui.ON_HERO, true);
        go.setPadding(0, Ui.dp(this, 9), 0, 0);
        mid.addView(go);
        card.addView(mid);

        LinearLayout bot = Ui.row(this);
        bot.setGravity(Gravity.CENTER_VERTICAL);
        String ep = client == null ? "" : client.currentEndpoint();
        if (ep == null || ep.isEmpty()) ep = "—";
        TextView epv = Ui.text(this, ep, 10.5f, Ui.HERO_FAINT, false);
        epv.setSingleLine(true);
        epv.setEllipsize(TextUtils.TruncateAt.END);
        bot.addView(epv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int rtt = client == null ? -1 : client.rtt();
        bot.addView(Ui.text(this, rtt > 0 ? t("延迟") + " " + rtt + " ms" : t("延迟") + " —", 10.5f, Ui.HERO_FAINT, false));
        card.addView(bot);

        Ui.press(card, Ui.round(this, bg, Ui.R18, 0, 0));
        card.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openRemote(); }
        });
        return card;
    }

    /** 概览快捷磁贴行：4 等宽，图标 20 + 标签 10.5，之间 1px 竖线。 */
    private LinearLayout quickTiles() {
        LinearLayout card = Ui.card(this);
        card.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        String[] labels = {t("全屏控制"), t("服务"), t("资源"), t("设置")};
        int[] icons = {R.drawable.ic_remote, R.drawable.ic_services,
                R.drawable.ic_resources, R.drawable.ic_settings};
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL);
            item.setPadding(0, Ui.dp(this, 10), 0, Ui.dp(this, 10));
            item.addView(Ui.icon(this, icons[i], 20, Ui.MUTED));
            TextView lab = Ui.centered(this, labels[i], 10.5f, Ui.MUTED, false);
            lab.setPadding(0, Ui.dp(this, 6), 0, 0);
            item.addView(lab);
            Ui.press(item, Ui.round(this, Color.TRANSPARENT, 14, 0, 0));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx == 0) openRemote();
                    else if (idx == 1) switchTab(TAB_SERVICES);
                    else if (idx == 2) switchTab(TAB_RES);
                    else openSettings();
                }
            });
            if (i > 0) {
                View d = new View(this);
                d.setBackgroundColor(Ui.DIVIDER);
                row.addView(d, new LinearLayout.LayoutParams(Ui.dp(this, 1), Ui.dp(this, 28)));
            }
            row.addView(item, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        card.addView(row);
        return card;
    }

    /** 概览服务区：运行中的服务用整行列表（名称/状态/端口 + 启停），比半宽磁贴更易读、也不会被底栏切掉。 */
    private LinearLayout serviceGrid() {
        JSONArray arr = snap == null ? null : snap.optJSONArray("services");
        List<JSONObject> runningList = new ArrayList<JSONObject>();
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s == null) continue;
                String st = s.optString("state", "stopped");
                if ("running".equals(st) || "starting".equals(st)) runningList.add(s);
            }
        }
        if (runningList.isEmpty()) {
            LinearLayout empty = Ui.card(this);
            empty.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 8), Ui.dp(this, 6));
            LinearLayout row = Ui.row(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.addView(Ui.text(this, t("没有运行中的服务"), 13f, Ui.MUTED, false),
                    new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            TextView go = Ui.textButton(this, t("去服务页启动"), new View.OnClickListener() {
                @Override public void onClick(View v) { switchTab(TAB_SERVICES); }
            });
            row.addView(go, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 40)));
            empty.addView(row);
            return empty;
        }
        LinearLayout card = Ui.card(this);
        card.setPadding(0, Ui.dp(this, 4), 0, Ui.dp(this, 4));
        int n = Math.min(4, runningList.size());
        for (int i = 0; i < n; i++) {
            if (i > 0) card.addView(Ui.listDivider(this));
            card.addView(serviceRow(runningList.get(i)));
        }
        if (runningList.size() > n) {
            card.addView(Ui.listDivider(this));
            TextView more = Ui.centered(this, t("另有 ") + (runningList.size() - n) + t(" 个运行中，查看全部 ›"),
                    12f, Ui.PRIMARY, false);
            more.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
            more.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { switchTab(TAB_SERVICES); }
            });
            card.addView(more);
        }
        return card;
    }

    /** 概览里的一行运行中服务：点击进详情，右侧圆钮直接启停。 */
    private LinearLayout serviceRow(final JSONObject s) {
        final String id = s.optString("id", "");
        final String name = s.optString("name", id);
        final boolean on = "running".equals(s.optString("state", ""))
                || "starting".equals(s.optString("state", ""));
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 10));
        row.setMinimumHeight(Ui.dp(this, 58));
        String initial = name.isEmpty() ? "?" : name.substring(0, 1).toUpperCase(Locale.US);
        TextView avatar = Ui.centered(this, initial, 13f, Ui.PRIMARY, true);
        avatar.setBackground(Ui.round(this, Ui.tint(Ui.PRIMARY, 0x22), 10, 0, 0));
        row.addView(avatar, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(Ui.dp(this, 10), 0, Ui.dp(this, 8), 0);
        TextView nv = Ui.text(this, name, 13.5f, Ui.TEXT, true);
        nv.setSingleLine(true);
        nv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nv);
        LinearLayout st = Ui.row(this);
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.setPadding(0, Ui.dp(this, 3), 0, 0);
        View dot = new View(this);
        dot.setBackground(Ui.circle(this, on ? Ui.OK : Ui.FAINT, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 6), Ui.dp(this, 6));
        dlp.rightMargin = Ui.dp(this, 5);
        st.addView(dot, dlp);
        int port = s.optInt("port", 0);
        String sub = stateLabel(s.optString("state", "stopped")) + (port > 0 ? " · 端口 " + port : "");
        TextView sv = Ui.text(this, sub, 11f, on ? Ui.OK : Ui.MUTED, false);
        sv.setSingleLine(true);
        sv.setEllipsize(TextUtils.TruncateAt.END);
        st.addView(sv);
        col.addView(st);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        FrameLayout act = new FrameLayout(this);
        act.setBackground(Ui.circle(this, on ? Ui.tint(Ui.DANGER, 0x1F) : Ui.PRIMARY, 0));
        act.addView(Ui.icon(this, on ? R.drawable.ic_stop : R.drawable.ic_play, 13,
                on ? Ui.DANGER : Ui.ON_PRIMARY));
        act.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { confirmService(id, name, on ? "stop" : "start"); }
        });
        row.addView(act, new LinearLayout.LayoutParams(Ui.dp(this, 32), Ui.dp(this, 32)));
        Ui.press(row, Ui.round(this, Color.TRANSPARENT, 12, 0, 0));
        row.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDetail(s); }
        });
        return row;
    }

    /** 概览用的小指标磁贴：92dp 高，数值 19，条 6dp。 */
    private LinearLayout miniStat(String label, String value, String sub, double pctValue, int color) {
        LinearLayout c = Ui.cardClickable(this, new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(TAB_RES); }
        });
        c.setPadding(Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        c.setMinimumHeight(Ui.dp(this, 92));
        c.addView(Ui.text(this, label, 11.5f, Ui.MUTED, false));
        TextView v = Ui.text(this, value, 19, Ui.TEXT, true);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setAutoSizeTextTypeUniformWithConfiguration(13, 19, 1, TypedValue.COMPLEX_UNIT_SP);
        v.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(v);
        TextView s = Ui.text(this, sub, 10.5f, Ui.FAINT, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setAutoSizeTextTypeUniformWithConfiguration(9, 10, 1, TypedValue.COMPLEX_UNIT_SP);
        s.setPadding(0, Ui.dp(this, 4), 0, 0);
        c.addView(s);
        if (color != Ui.OK && pctValue > 0) {
            Ui.Meter m = new Ui.Meter(this);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
            mlp.topMargin = Ui.dp(this, 9);
            c.addView(m, mlp);
            m.set((float) pctValue, color);
        }
        return c;
    }

    private View statCard(String label, String value, String sub, double pct, int color, final String goTab) {        LinearLayout c = Ui.cardClickable(this, new View.OnClickListener() {
            @Override public void onClick(View v) { switchTab(goTab); }
        });
        c.setPadding(Ui.dp(this, 15), Ui.dp(this, 14), Ui.dp(this, 15), Ui.dp(this, 14));
        // 同一行两张卡高度对齐（行本身 WRAP_CONTENT，用最小高度兜住没有进度条的那张）
        c.setMinimumHeight(Ui.dp(this, 112));
        LinearLayout top = Ui.row(this);
        top.addView(Ui.text(this, label, 12, Ui.MUTED, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        top.addView(Ui.icon(this, R.drawable.ic_chevron, 14, Ui.FAINT));
        c.addView(top);
        TextView v = Ui.text(this, value, 21, Ui.TEXT, true);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setAutoSizeTextTypeUniformWithConfiguration(14, 21, 1, TypedValue.COMPLEX_UNIT_SP);
        v.setPadding(0, Ui.dp(this, 8), 0, 0);
        c.addView(v);
        TextView s = Ui.text(this, sub, 11, Ui.FAINT, false);
        s.setSingleLine(true);
        s.setEllipsize(TextUtils.TruncateAt.END);
        s.setAutoSizeTextTypeUniformWithConfiguration(9, 11, 1, TypedValue.COMPLEX_UNIT_SP);
        s.setPadding(0, Ui.dp(this, 4), 0, 0);
        c.addView(s);
        if (color != Ui.OK && pct > 0) {
            Ui.Meter m = new Ui.Meter(this);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 6));
            mlp.topMargin = Ui.dp(this, 10);
            c.addView(m, mlp);
            m.set((float) pct, color);
        }
        return c;
    }

    private String tempSuffix(double temp) {
        if (temp <= 0) return "";
        return " · " + String.format(Locale.US, "%.0f°C", temp);
    }

    private int updateCount() {
        JSONArray arr = snap == null ? null : snap.optJSONArray("services");
        if (arr == null) return 0;
        int n = 0;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject s = arr.optJSONObject(i);
            JSONObject u = s == null ? null : s.optJSONObject("update");
            if (u != null && u.optBoolean("available", false)) n++;
        }
        return n;
    }

    private void checkUpdates() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.request("check-updates", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (!ok) { toast(t("操作失败") + "：" + friendly(error)); return; }
                openCheckDialog();
                ui.postDelayed(new Runnable() {
                    @Override public void run() { if (client != null && client.isReady()) client.snapshot(); }
                }, 1800);
            }
        });
    }

    /** 检查更新进度：逐服务展示 等待/检查中/已是最新/有更新/失败，直到全部结束。 */
    private void openCheckDialog() {
        final android.app.Dialog d = new android.app.Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackground(Ui.round(this, Ui.SURFACE_3, 28, 0, 0));
        shell.setPadding(Ui.dp(this, 22), Ui.dp(this, 20), Ui.dp(this, 22), Ui.dp(this, 14));
        shell.addView(Ui.title(this, t("检查更新"), 19, Ui.TEXT));
        final TextView sub = Ui.text(this, t("正在检查更新…"), 12, Ui.MUTED, false);
        sub.setPadding(0, Ui.dp(this, 6), 0, 0);
        shell.addView(sub);
        final LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this);
        sc.addView(list, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 10);
        shell.addView(sc, slp);
        LinearLayout acts = Ui.row(this);
        acts.setGravity(Gravity.END);
        acts.addView(Ui.textButton(this, t("关闭"), new View.OnClickListener() {
            @Override public void onClick(View v) { d.dismiss(); }
        }));
        shell.addView(acts);
        d.setContentView(shell);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(Ui.dp(this, 360), getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
        }
        d.show();
        final Handler h = new Handler(Looper.getMainLooper());
        final int[] idle = {0};
        final Runnable[] pollRef = new Runnable[1];
        final Runnable poll = new Runnable() {
            @Override public void run() {
                if (!d.isShowing() || isFinishing()) return;
                if (client == null || !client.isReady()) { d.dismiss(); return; }
                client.request("check-status", null, new ControlClient.Callback() {
                    @Override public void onResult(boolean ok, JSONObject data, String error) {
                        if (!ok || data == null) { h.postDelayed(pollRef[0], 900); return; }
                        boolean running = data.optBoolean("running", false);
                        int total = data.optInt("total", 0), done = data.optInt("done", 0);
                        if (running) sub.setText(t("正在检查") + " " + done + " / " + total);
                        else if (total == 0) sub.setText(t("没有配置更新源的服务"));
                        else sub.setText(t("检查完成") + " · " + done + " / " + total);
                        list.removeAllViews();
                        JSONArray items = data.optJSONArray("items");
                        JSONArray svcs = snap == null ? null : snap.optJSONArray("services");
                        if (items != null && items.length() > 0) {
                            for (int i = 0; i < items.length(); i++) {
                                JSONObject it = items.optJSONObject(i);
                                if (it == null) continue;
                                String id = it.optString("id", "");
                                String status = it.optString("status", "pending");
                                String name = id;
                                if (svcs != null) {
                                    for (int k = 0; k < svcs.length(); k++) {
                                        JSONObject s = svcs.optJSONObject(k);
                                        if (s != null && id.equalsIgnoreCase(s.optString("id", ""))) {
                                            name = s.optString("name", id);
                                            break;
                                        }
                                    }
                                }
                                String right;
                                int color = Ui.MUTED;
                                if ("checking".equals(status)) { right = t("检查中…"); color = Ui.BLUE; }
                                else if ("pending".equals(status)) { right = t("等待中"); }
                                else if ("cancelled".equals(status)) { right = t("已取消"); }
                                else if ("error".equals(status)) { right = t("检查失败"); color = Ui.DANGER; }
                                else {
                                    if (it.optBoolean("available", false)) {
                                        String cur = it.optString("current", ""), lat = it.optString("latest", "");
                                        right = (cur.isEmpty() ? "" : cur + " → ") + lat;
                                        color = Ui.WARN;
                                    } else {
                                        right = t("已是最新");
                                        color = Ui.OK;
                                    }
                                }
                                list.addView(checkItemRow(name, right, color));
                            }
                        } else if (running && svcs != null) {
                            for (int i = 0; i < svcs.length(); i++) {
                                JSONObject s = svcs.optJSONObject(i);
                                if (s != null) list.addView(checkItemRow(s.optString("name", ""), t("等待中"), Ui.MUTED));
                            }
                        }
                        // 列表短就贴合内容收缩，长（>6 行）才固定可滚动高度
                        LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) sc.getLayoutParams();
                        slp.height = list.getChildCount() > 6 ? Ui.dp(DashboardActivity.this, 320)
                                : ViewGroup.LayoutParams.WRAP_CONTENT;
                        sc.setLayoutParams(slp);
                        if (running) {
                            idle[0] = 0;
                            h.postDelayed(pollRef[0], 700);
                        } else {
                            idle[0]++;
                            if (idle[0] <= 3) h.postDelayed(pollRef[0], 1000);
                        }
                    }
                }, 15000);
            }
        };
        pollRef[0] = poll;
        h.postDelayed(poll, 350);
    }

    private LinearLayout checkItemRow(String name, String right, int color) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        TextView nv = Ui.text(this, name, 13.5f, Ui.TEXT, true);
        nv.setSingleLine(true);
        nv.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(nv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView rv = Ui.text(this, right, 12, color, true);
        rv.setSingleLine(true);
        r.addView(rv);
        return r;
    }

    private void installAll() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.request("install-all", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (!ok) { toast(t("操作失败") + "：" + friendly(error)); return; }
                int started = data == null ? 0 : data.optInt("started", 0);
                toast(started > 0 ? t("正在更新") + " " + started + " " + t("个服务") : t("没有可更新的服务"));
                if (started > 0) ui.postDelayed(new Runnable() {
                    @Override public void run() { if (client != null && client.isReady()) client.snapshot(); }
                }, 1500);
            }
        });
    }

    private void stopAll() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        Ui.confirm(this, t("停止全部服务"), t("所有正在运行的服务都会被停止"), t("停止全部"), new Runnable() {
            @Override public void run() {
                client.request("stop-all", null, new ControlClient.Callback() {
                    @Override public void onResult(boolean ok, JSONObject data, String error) {
                        toast(ok ? t("已停止全部服务") : t("操作失败") + "：" + friendly(error));
                        if (ok) ui.postDelayed(new Runnable() {
                            @Override public void run() { if (client != null) client.snapshot(); }
                        }, 900);
                    }
                });
            }
        });
    }

    /* ---------------------------- 服务 */

    private void renderServices() {
        if (snap == null) {
            addHeader(t("服务"), null);
            LinearLayout wait = Ui.card(this);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 38), Ui.dp(this, 18), Ui.dp(this, 38));
            wait.addView(Ui.text(this, t("正在读取 Windows…"), 14, Ui.MUTED, false));
            content.addView(wait, lpTop(16));
            return;
        }
        JSONArray arr = snap.optJSONArray("services");
        JSONObject counts = snap.optJSONObject("counts");
        int total = counts == null ? (arr == null ? 0 : arr.length()) : counts.optInt("total", 0);
        int running = counts == null ? 0 : counts.optInt("running", 0);

        // 标题行只放「标题 + 搜索 + 更新」，两个按钮与标题同一条基线上；计数单独一行。
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.title(this, t("服务"), 24, Ui.TEXT),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        head.addView(Ui.iconButton(this, R.drawable.ic_search, Ui.MUTED, 40f,
                new View.OnClickListener() {
            @Override public void onClick(View v) { toggleSearch(); }
        }), new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));
        FrameLayout upd = Ui.iconButton(this, R.drawable.ic_download, Ui.PRIMARY, 40f,
                new View.OnClickListener() {
            @Override public void onClick(View v) { checkUpdates(); }
        });
        upd.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) { installAll(); return true; }
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        ulp.leftMargin = Ui.dp(this, 2);
        head.addView(upd, ulp);
        content.addView(head);
        TextView hsub = Ui.text(this, running + " / " + total + " " + t("运行中"), 12, Ui.MUTED, false);
        hsub.setPadding(0, Ui.dp(this, 2), 0, 0);
        content.addView(hsub);

        // 过滤 chips
        LinearLayout filters = Ui.row(this);
        filters.setPadding(0, Ui.dp(this, 6), 0, 0);
        String[] fids = {"all", "running", "stopped", "update"};
        String[] flabels = {t("全部"), t("运行中"), t("已停止"), t("有更新")};
        for (int i = 0; i < fids.length; i++) {
            final String id = fids[i];
            TextView chip = Ui.chip(this, flabels[i], id.equals(filter), new View.OnClickListener() {
                @Override public void onClick(View v) { filter = id; renderTab(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 34));
            lp.rightMargin = Ui.dp(this, 7);
            filters.addView(chip, lp);
        }
        content.addView(filters);

        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        int shown = 0;
        if (arr != null) {
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s == null || !matchesService(s)) continue;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                lp.topMargin = Ui.dp(this, 10);
                list.addView(serviceCard(s), lp);
                shown++;
            }
        }
        content.addView(list, lpTop(2));
        if (shown == 0) {
            LinearLayout empty = Ui.card(this);
            empty.setGravity(Gravity.CENTER);
            empty.setPadding(Ui.dp(this, 18), Ui.dp(this, 34), Ui.dp(this, 18), Ui.dp(this, 34));
            String msg;
            if (!query.isEmpty()) msg = t("没有找到匹配的服务");
            else if (arr == null) msg = t("没有收到服务列表，请刷新重试");
            else msg = t("没有服务");
            empty.addView(Ui.text(this, msg, 14, Ui.MUTED, false));
            content.addView(empty, lpTop(14));
        }
    }

    private boolean matchesService(JSONObject s) {
        String st = s.optString("state", "");
        JSONObject u = s.optJSONObject("update");
        if ("running".equals(filter) && !"running".equals(st)) return false;
        if ("stopped".equals(filter) && !("stopped".equals(st) || "error".equals(st))) return false;
        if ("update".equals(filter) && (u == null || !u.optBoolean("available", false))) return false;
        if (query == null || query.isEmpty()) return true;
        String q = query.toLowerCase(Locale.ROOT);
        return s.optString("name", "").toLowerCase(Locale.ROOT).contains(q)
                || s.optString("id", "").toLowerCase(Locale.ROOT).contains(q)
                || s.optString("subtitle", "").toLowerCase(Locale.ROOT).contains(q);
    }

    /** 服务卡：左侧图标块 + 名称/状态两行 + 右侧「启动/停止」「详情」并排，元信息收一行。 */
    private LinearLayout serviceCard(final JSONObject s) {
        final String id = s.optString("id", "");
        final String name = s.optString("name", id);
        String st = s.optString("state", "stopped");
        JSONObject update = s.optJSONObject("update");
        final boolean running = "running".equals(st) || "starting".equals(st);
        LinearLayout c = Ui.cardClickable(this, new View.OnClickListener() {
            @Override public void onClick(View v) { openDetail(s); }
        });
        c.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));

        LinearLayout top = Ui.row(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout av = new FrameLayout(this);
        av.setBackground(Ui.round(this, accentBg(s.optString("accent", "")), 12, 0, 0));
        String ico = s.optString("icon", "");
        String ch = ico.isEmpty() ? first(name) : ico;
        if (ch.codePointCount(0, ch.length()) > 2) ch = first(name);
        av.addView(Ui.centered(this, ch, 15, Ui.ON_PRIMARY_CONTAINER, true));
        top.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40)));

        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 8), 0);
        TextView nv = Ui.title(this, name, 15, Ui.TEXT);
        nv.setSingleLine(true);
        nv.setEllipsize(TextUtils.TruncateAt.END);
        mid.addView(nv);
        String sub = s.optString("subtitle", "");
        TextView sv = Ui.text(this, statusSpan(stateLabel(st), stateColor(st), ""), 11.5f, Ui.FAINT, false);
        sv.setSingleLine(true);
        sv.setEllipsize(TextUtils.TruncateAt.END);
        sv.setPadding(0, Ui.dp(this, 5), 0, 0);
        mid.addView(sv);
        top.addView(mid, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        LinearLayout primary = smallBtn(running ? t("停止") : t("启动"),
                running ? Ui.BTN_OUTLINED : Ui.BTN_FILLED, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (running) confirmService(id, name, "stop");
                        else doService(id, name, "start");
                    }
                });
        top.addView(primary, new LinearLayout.LayoutParams(Ui.dp(this, 64), Ui.dp(this, 32)));
        TextView detail = Ui.centered(this, t("详情"), 12, Ui.PRIMARY, true);
        Ui.press(detail, Ui.round(this, Color.TRANSPARENT, 10, 0, 0));
        detail.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { openDetail(s); }
        });
        top.addView(detail, new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 32)));
        c.addView(top);

        // 元信息一行，超出省略；不再把端口/CPU/内存拆成两行占高度。
        StringBuilder meta = new StringBuilder();
        if (!sub.isEmpty()) meta.append(sub);
        int port = s.optInt("port", 0);
        if (port > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(t("端口")).append(" ").append(port);
        }
        JSONArray pids = s.optJSONArray("pids");
        if (pids != null && pids.length() > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append("PID ").append(pids.opt(0));
        }
        double cpu = s.optDouble("cpu", 0);
        long mem = s.optLong("mem", 0);
        if (cpu > 0.05) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append("CPU ").append(pct(cpu));
        }
        if (mem > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(bytes(mem));
        }
        long uptime = s.optLong("uptime", 0);
        if (uptime > 0) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(uptime(uptime));
        }
        String tvv = s.optString("templateVersion", "");
        if (!tvv.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(t("模板")).append(" ").append(tvv);
        }
        if (meta.length() > 0) {
            TextView mv = Ui.text(this, meta.toString(), 11, Ui.FAINT, false);
            mv.setSingleLine(true);
            mv.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            mlp.topMargin = Ui.dp(this, 9);
            c.addView(mv, mlp);
        }

        String msg = s.optString("message", "");
        if (!msg.isEmpty() && ("error".equals(st) || "stopped".equals(st))) {
            TextView ev = Ui.text(this, msg, 11.5f, Ui.DANGER, false);
            ev.setMaxLines(2);
            ev.setEllipsize(TextUtils.TruncateAt.END);
            ev.setPadding(0, Ui.dp(this, 7), 0, 0);
            c.addView(ev);
        }
        if (update != null && update.optBoolean("available", false)) {
            LinearLayout up = Ui.row(this);
            up.setGravity(Gravity.CENTER_VERTICAL);
            up.setBackground(Ui.round(this, Ui.WARN_SOFT, Ui.R12, 0, 0));
            up.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
            up.addView(Ui.icon(this, R.drawable.ic_download, 14, Ui.WARN));
            StringBuilder us = new StringBuilder(t("有更新"));
            String latest = update.optString("latest", "");
            String cur = update.optString("current", "");
            if (!latest.isEmpty()) us.append(" ").append(cur.isEmpty() ? "" : cur + " → ").append(latest);
            TextView ut = Ui.text(this, us.toString(), 11.5f, Ui.WARN, true);
            ut.setPadding(Ui.dp(this, 6), 0, 0, 0);
            up.addView(ut);
            LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            ulp.topMargin = Ui.dp(this, 9);
            c.addView(up, ulp);
        }
        return c;
    }

    /** 服务卡状态行：实心圆点 + 着色状态词 + 中性色副标题，整行同字号基线对齐。 */
    private CharSequence statusSpan(String label, int color, String rest) {
        SpannableStringBuilder sb = new SpannableStringBuilder();
        sb.append("● ");
        sb.setSpan(new ForegroundColorSpan(color), 0, 1, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int start = sb.length();
        sb.append(label);
        sb.setSpan(new ForegroundColorSpan(color), start, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append(rest);
        return sb;
    }

    private LinearLayout.LayoutParams weightLp() {
        return new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1f);
    }

    private LinearLayout smallBtn(CharSequence label, int kind, View.OnClickListener click) {
        LinearLayout b = Ui.button(this, 0, label, kind, click);
        b.setMinimumHeight(Ui.dp(this, 38));
        return b;
    }

    private int accentBg(String accent) {
        if (accent != null && accent.startsWith("#")) {
            try {
                int color = Color.parseColor(accent);
                return Ui.tint(color, 0x33);
            } catch (Exception ignored) { }
        }
        return Ui.tint(Ui.PRIMARY, 0x33);
    }

    private void openDetail(JSONObject s) {
        if (target == null) return;
        Intent i = new Intent(this, ServiceDetailActivity.class);
        i.putExtra(ServiceDetailActivity.EXTRA_URL, target.url);
        i.putExtra(ServiceDetailActivity.EXTRA_ID, s.optString("id", ""));
        i.putExtra(ServiceDetailActivity.EXTRA_NAME, s.optString("name", ""));
        startActivity(i);
    }

    private void confirmService(final String id, final String name, final String action) {
        if ("stop".equals(action)) {
            Ui.confirm(this, t("停止服务"), name, t("停止"), new Runnable() {
                @Override public void run() { doService(id, name, action); }
            });
        } else doService(id, name, action);
    }

    private void doService(final String id, final String name, final String action) {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.service(id, action, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                toast(ok ? actionLabel(action) + " " + name : t("操作失败") + "：" + friendly(error));
                if (ok) ui.postDelayed(new Runnable() {
                    @Override public void run() { if (client != null && client.isReady()) client.snapshot(); }
                }, 900);
            }
        });
    }

    private void openWeb(JSONObject s) {
        String endpoint = client == null ? "" : client.currentEndpoint();
        String hostIp = endpoint;
        if (hostIp != null && hostIp.startsWith("[")) {
            int e = hostIp.indexOf(']');
            hostIp = e > 0 ? hostIp.substring(0, e + 1) : hostIp;
        } else if (hostIp != null) {
            int c = hostIp.indexOf(':');
            if (c > 0) hostIp = hostIp.substring(0, c);
        }
        String web = s.optString("web", "");
        int port = s.optInt("port", 0);
        if (web.isEmpty() || hostIp == null || hostIp.isEmpty() || port <= 0) return;
        Uri w = Uri.parse(web);
        String path = w.getPath() == null || w.getPath().isEmpty() ? "/" : w.getPath();
        String q = w.getQuery() == null ? "" : "?" + w.getQuery();
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("http://" + hostIp + ":" + port + path + q)));
        } catch (Exception e) { toast(t("无法打开浏览器")); }
    }

    /* ---------------------------- 资源 */

    /** 资源页「更多」：深度释放、硬件信息、采样历史、停止全部服务。 */
    private void showResourceMore(View anchor) {
        PopupMenu p = new PopupMenu(this, anchor);
        p.getMenu().add(1, 1, 0, t("深度释放内存"));
        p.getMenu().add(1, 2, 1, t("硬件信息"));
        p.getMenu().add(1, 3, 2, t("采样历史"));
        p.getMenu().add(1, 4, 3, t("停止全部服务"));
        p.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(android.view.MenuItem item) {
                switch (item.getItemId()) {
                    case 1:
                        Ui.confirm(DashboardActivity.this, t("深度释放内存"), t("将结束可回收的后台进程"),
                                t("释放"), new Runnable() {
                                    @Override public void run() { releaseMemory("full"); }
                                });
                        return true;
                    case 2: openHardware(); return true;
                    case 3: openHistory(); return true;
                    case 4: stopAll(); return true;
                }
                return false;
            }
        });
        p.show();
    }

    private void renderResources() {
        if (snap == null) {
            addHeader(t("资源"), null);
            LinearLayout wait = Ui.card(this);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(Ui.dp(this, 18), Ui.dp(this, 38), Ui.dp(this, 18), Ui.dp(this, 38));
            wait.addView(Ui.text(this, t("等待采样…"), 14, Ui.MUTED, false));
            content.addView(wait, lpTop(16));
            return;
        }
        JSONObject stats = snap.optJSONObject("stats");
        addHeaderWithSearch(t("资源"));

        // 唯一主操作：释放内存；「更多」是纯文本次操作，不再用描边胶囊和主操作抢视觉。
        LinearLayout actions = Ui.row(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.setPadding(0, Ui.dp(this, 8), 0, 0);
        actions.addView(Ui.button(this, R.drawable.ic_bolt, t("释放内存"), Ui.BTN_FILLED,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { releaseMemory("trim"); }
                }), new LinearLayout.LayoutParams(Ui.dp(this, 132), Ui.dp(this, 40)));
        TextView more = Ui.centered(this, t("更多"), 13, Ui.PRIMARY, true);
        Ui.press(more, Ui.round(this, Color.TRANSPARENT, Ui.R12, 0, 0));
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showResourceMore(v); }
        });
        actions.addView(more, new LinearLayout.LayoutParams(Ui.dp(this, 56), Ui.dp(this, 40)));
        content.addView(actions);

        if (stats != null) {
            double cpu = stats.optDouble("cpu", 0);
            long memUsed = stats.optLong("memUsed", 0), memTotal = stats.optLong("memTotal", 0);
            double memPct = stats.optDouble("memPct", memTotal > 0 ? memUsed * 100.0 / memTotal : 0);
            JSONObject gpu = stats.optJSONObject("gpu");
            String cpuSub = stats.optInt("cores", 0) + " " + t("核")
                    + tempSuffix(stats.optDouble("cpuTemp", 0));
            float gpu3d = gpu == null ? 0 : (float) gpu.optDouble("threeD", 0);
            long vmUsed = gpu == null ? 0 : gpu.optLong("memUsed", 0);
            long vmTotal = gpu == null ? 0 : gpu.optLong("memTotal", 0);
            float vmPct = vmTotal > 0 ? (float) (vmUsed * 100.0 / vmTotal) : 0f;
            long shUsed = gpu == null ? 0 : gpu.optLong("sharedUsed", 0);
            long shTotal = gpu == null ? 0 : gpu.optLong("sharedTotal", 0);
            float shPct = shTotal > 0 ? (float) (shUsed * 100.0 / shTotal) : 0f;
            String noGpu = t("未检测到 GPU");
            String gpuName = gpu == null ? noGpu
                    : (gpu.optString("name", "").isEmpty() ? "GPU" : gpu.optString("name", ""));

            // 资源磁贴统一两列网格：CPU / 内存 / GPU 3D / 显存 / 共享内存 / 各磁盘，一律一行 2 个，
            // 每块固定 112dp 高，行与行、列与列基线完全对齐（不再出现左高右低和“孤零零一块”）。
            List<View> tiles = new ArrayList<View>();
            tiles.add(resourceTile("CPU", pct(cpu), cpuSub, (float) cpu, Ui.PRIMARY));
            tiles.add(resourceTile(t("内存"), pct(memPct), bytesPair(memUsed, memTotal),
                    (float) memPct, Ui.BLUE));
            tiles.add(resourceTile(t("GPU 3D"), gpu == null ? "—" : pct(gpu3d), gpuName, gpu3d, Ui.PRIMARY));
            tiles.add(resourceTile(t("显存"), gpu == null ? "—" : pct(vmPct),
                    gpu == null ? noGpu : bytesPair(vmUsed, vmTotal), vmPct, Ui.PRIMARY));
            tiles.add(resourceTile(t("共享内存"), gpu == null ? "—" : pct(shPct),
                    gpu == null ? noGpu : bytesPair(shUsed, shTotal), shPct, Ui.BLUE));
            JSONArray disks = stats.optJSONArray("disks");
            if (disks != null) {
                for (int i = 0; i < disks.length(); i++) {
                    JSONObject d = disks.optJSONObject(i);
                    if (d != null) tiles.add(diskCard(d));
                }
            }
            for (int i = 0; i < tiles.size(); i += 2) {
                View right = i + 1 < tiles.size() ? tiles.get(i + 1) : new View(this);
                content.addView(twoTileRow(tiles.get(i), right), lpTop(i == 0 ? 12 : 8));
            }
            // 网络
            LinearLayout netCard = Ui.card(this);
            LinearLayout nt = Ui.row(this);
            nt.addView(Ui.title(this, t("整机网络"), 16, Ui.TEXT), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            nt.addView(Ui.icon(this, R.drawable.ic_wifi, 17, Ui.OK));
            netCard.addView(nt);
            LinearLayout nrow = Ui.row(this);
            nrow.setPadding(0, Ui.dp(this, 12), 0, 0);
            LinearLayout downCol = new LinearLayout(this);
            downCol.setOrientation(LinearLayout.VERTICAL);
            downCol.addView(Ui.text(this, "↓ " + t("下载"), 11.5f, Ui.MUTED, false));
            downCol.addView(Ui.title(this, rate(stats.optDouble("netDown", 0)), 19, Ui.OK));
            nrow.addView(downCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout upCol = new LinearLayout(this);
            upCol.setOrientation(LinearLayout.VERTICAL);
            upCol.addView(Ui.text(this, "↑ " + t("上传"), 11.5f, Ui.MUTED, false));
            upCol.addView(Ui.title(this, rate(stats.optDouble("netUp", 0)), 19, Ui.BLUE));
            nrow.addView(upCol, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            netCard.addView(nrow);
            String totals = t("累计") + "  ↓ " + bytes(stats.optLong("netDownTotal", 0)) + "  ↑ " + bytes(stats.optLong("netUpTotal", 0));
            TextView nt2 = Ui.text(this, totals, 11.5f, Ui.FAINT, false);
            nt2.setPadding(0, Ui.dp(this, 10), 0, 0);
            netCard.addView(nt2);
            content.addView(netCard, lpTop(10));

        }

        // 进程（全量列表：可搜索、任意列排序、分批展示防卡顿）
        addSection(t("进程"));
        JSONArray procs = snap.optJSONArray("procs");
        List<JSONObject> all = new ArrayList<JSONObject>();
        if (procs != null) {
            for (int i = 0; i < procs.length(); i++) {
                JSONObject p = procs.optJSONObject(i);
                if (p != null) all.add(p);
            }
        }
        final String pq = procQuery == null ? "" : procQuery.trim().toLowerCase(Locale.ROOT);
        List<JSONObject> list = new ArrayList<JSONObject>();
        for (int i = 0; i < all.size(); i++) {
            JSONObject p = all.get(i);
            if (pq.isEmpty() || procMatches(p, pq)) list.add(p);
        }
        LinearLayout sorts = Ui.row(this);
        String[] sids = {"cpu", "mem", "gpu", "net", "disk", "name"};
        String[] sl = {t("CPU"), t("内存"), t("显存"), t("网络"), t("磁盘"), t("名称")};
        for (int i = 0; i < sids.length; i++) {
            final String sid = sids[i];
            TextView chip = Ui.chip(this, sl[i], sid.equals(sort), new View.OnClickListener() {
                @Override public void onClick(View v) { sort = sid; procLimit = 80; renderTab(); }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, Ui.dp(this, 34));
            lp.rightMargin = Ui.dp(this, 6);
            sorts.addView(chip, lp);
        }
        android.widget.HorizontalScrollView sortScroll = new android.widget.HorizontalScrollView(this);
        sortScroll.setHorizontalScrollBarEnabled(false);
        sortScroll.addView(sorts);
        content.addView(sortScroll, lpTop(10));

        Collections.sort(list, new Comparator<JSONObject>() {
            @Override public int compare(JSONObject a, JSONObject b) {
                if ("name".equals(sort)) return a.optString("name", "").compareToIgnoreCase(b.optString("name", ""));
                int d = Double.compare(value(b), value(a));
                if (d != 0) return d;
                return Double.compare(b.optDouble("cpu", 0), a.optDouble("cpu", 0));
            }
            private double value(JSONObject o) {
                if ("mem".equals(sort)) return o.optLong("mem", 0);
                if ("gpu".equals(sort)) return o.optLong("gpuMem", 0) + o.optLong("gpuShared", 0);
                if ("net".equals(sort)) return o.optDouble("netDown", 0) + o.optDouble("netUp", 0);
                if ("disk".equals(sort)) return o.optDouble("disk", 0);
                return o.optDouble("cpu", 0);
            }
        });

        String countLine = t("共") + " " + all.size() + " " + t("个进程")
                + (pq.isEmpty() ? "" : " · " + t("匹配") + " " + list.size());
        TextView cnt = Ui.text(this, countLine, 11.5f, Ui.FAINT, false);
        cnt.setPadding(0, Ui.dp(this, 8), 0, 0);
        content.addView(cnt);

        LinearLayout pc = Ui.card(this);
        pc.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4));
        if (all.isEmpty()) {
            TextView e = Ui.centered(this, t("没有进程数据"), 13, Ui.MUTED, false);
            e.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 22));
            pc.addView(e);
        } else if (list.isEmpty()) {
            TextView e = Ui.centered(this, t("没有匹配的进程"), 13, Ui.MUTED, false);
            e.setPadding(0, Ui.dp(this, 22), 0, Ui.dp(this, 22));
            pc.addView(e);
        } else {
            int max = Math.min(list.size(), procLimit);
            for (int i = 0; i < max; i++) {
                pc.addView(procRow(list.get(i), true));
            }
            if (list.size() > max) {
                final int moreStep = Math.min(80, list.size() - max);
                TextView btn = Ui.centered(this, t("显示更多") + " · " + (list.size() - max), 12.5f, Ui.PRIMARY, true);
                btn.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
                Ui.press(btn, Ui.round(this, Color.TRANSPARENT, 12, 0, 0));
                btn.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { procLimit += moreStep; renderTab(); }
                });
                pc.addView(btn);
            }
        }
        content.addView(pc, lpTop(10));
    }

    private boolean procMatches(JSONObject p, String q) {
        if (p.optString("name", "").toLowerCase(Locale.ROOT).contains(q)) return true;
        if (String.valueOf(p.optInt("pid", 0)).contains(q)) return true;
        if (p.optString("svc", "").toLowerCase(Locale.ROOT).contains(q)) return true;
        if (p.optString("exe", "").toLowerCase(Locale.ROOT).contains(q)) return true;
        return false;
    }

    private View procRow(final JSONObject p, boolean dividers) {
        LinearLayout r = Ui.row(this);
        r.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
        FrameLayout av = new FrameLayout(this);
        av.setBackground(Ui.circle(this, Ui.SURFACE_3, 0));
        av.addView(Ui.centered(this, first(p.optString("name", "?")), 13, Ui.PRIMARY, true));
        r.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        String name = p.optString("name", "?");
        TextView nv = Ui.text(this, name, 13.5f, Ui.TEXT, true);
        nv.setSingleLine(true);
        nv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(nv);
        String svc = p.optString("svc", "");
        String sub = "#" + p.optInt("pid", 0) + (svc.isEmpty() ? "" : " · " + svc);
        TextView sv = Ui.text(this, sub, 10.5f, Ui.FAINT, false);
        sv.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(sv);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 11);
        clp.rightMargin = Ui.dp(this, 8);
        r.addView(col, clp);
        LinearLayout vals = new LinearLayout(this);
        vals.setOrientation(LinearLayout.VERTICAL);
        vals.setGravity(Gravity.END);
        long gpuBytes = p.optLong("gpuMem", 0) + p.optLong("gpuShared", 0);
        String mainVal;
        int color = Ui.PRIMARY;
        if ("mem".equals(sort)) { mainVal = bytes(p.optLong("mem", 0)); color = Ui.BLUE; }
        else if ("gpu".equals(sort)) { mainVal = gpuBytes > 0 ? bytes(gpuBytes) : "—"; color = Ui.PRIMARY; }
        else if ("net".equals(sort)) { mainVal = rate(p.optDouble("netDown", 0) + p.optDouble("netUp", 0)); color = Ui.OK; }
        else if ("disk".equals(sort)) { mainVal = rate(p.optDouble("disk", 0)); color = Ui.WARN; }
        else { mainVal = pct(p.optDouble("cpu", 0)); }
        TextView mv = Ui.text(this, mainVal, 12.5f, color, true);
        mv.setGravity(Gravity.END);
        vals.addView(mv);
        String cpuTxt = "CPU " + pct(p.optDouble("cpu", 0));
        String memTxt = "内存 " + bytes(p.optLong("mem", 0));
        String gpuTxt = gpuBytes > 0 ? "显存 " + bytes(gpuBytes) : "";
        String sec;
        if ("mem".equals(sort)) sec = cpuTxt + (gpuTxt.isEmpty() ? "" : " · " + gpuTxt);
        else if ("gpu".equals(sort) || "net".equals(sort) || "disk".equals(sort)) sec = cpuTxt + " · " + memTxt;
        else sec = memTxt + (gpuTxt.isEmpty() ? "" : " · " + gpuTxt); // cpu / name：主值已是 CPU
        TextView sm = Ui.text(this, sec, 10, Ui.FAINT, false);
        sm.setGravity(Gravity.END);
        sm.setPadding(0, Ui.dp(this, 3), 0, 0);
        vals.addView(sm);
        r.addView(vals);
        if (dividers) {
            r.setBackground(Ui.round(this, Color.TRANSPARENT, 12, 0, 0));
            r.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { procMenu(p); }
            });
        }
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(r, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (dividers) wrap.addView(Ui.listDivider(this));
        return wrap;
    }

    private void procMenu(final JSONObject p) {
        final String name = p.optString("name", "?");
        final int pid = p.optInt("pid", 0);
        String body = "PID " + pid + " · CPU " + pct(p.optDouble("cpu", 0)) + " · " + bytes(p.optLong("mem", 0));
        long gb = p.optLong("gpuMem", 0) + p.optLong("gpuShared", 0);
        if (gb > 0) body += " · 显存 " + bytes(gb);
        body += "\n↓ " + rate(p.optDouble("netDown", 0)) + " · ↑ " + rate(p.optDouble("netUp", 0))
                + " · 磁盘 " + rate(p.optDouble("disk", 0));
        if (!p.optString("exe", "").isEmpty()) body += "\n" + p.optString("exe", "");
        final android.app.Dialog d = Ui.dialog(this, name, body, t("结束进程"), t("取消"), new Runnable() {
            @Override public void run() {
                if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
                client.kill(pid, new ControlClient.Callback() {
                    @Override public void onResult(boolean ok, JSONObject data, String error) {
                        toast(ok ? t("已结束") + " " + name : t("操作失败") + "：" + friendly(error));
                        if (ok) ui.postDelayed(new Runnable() {
                            @Override public void run() { if (client != null) client.snapshot(); }
                        }, 700);
                    }
                });
            }
        });
        d.show();
    }

    private void releaseMemory(final String mode) {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.releaseMemory(mode, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                toast(ok ? t(mode.equals("full") ? "深度释放完成" : "轻度释放完成") : t("操作失败") + "：" + friendly(error));
                if (ok && client != null) client.snapshot();
            }
        });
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

    /** 磁贴窄，容量对合并只保留一个单位，避免换行。 */
    private String bytesPair(long used, long total) {
        if (total <= 0) return bytes(used);
        double v = total;
        String[] u = {"B", "KB", "MB", "GB", "TB"};
        int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        double uv = (double) used;
        for (int k = 0; k < i; k++) uv /= 1024;
        return String.format(Locale.US, i == 0 ? "%.0f / %.0f %s" : "%.1f / %.1f %s", uv, v, u[i]);
    }

    private String rate(double bps) {
        if (bps <= 0) return "0 B/s";
        return bytes((long) bps) + "/s";
    }

    private String uptime(long s) {
        if (s <= 0) return "";
        long d = s / 86400, h = (s % 86400) / 3600, m = (s % 3600) / 60;
        if (d > 0) return d + " " + t("天") + " " + h + " " + t("小时");
        if (h > 0) return h + " " + t("小时") + " " + m + " " + t("分");
        return Math.max(1, m) + " " + t("分钟");
    }

    private String first(String s) {
        if (s == null || s.isEmpty()) return "?";
        return s.substring(0, 1).toUpperCase(Locale.ROOT);
    }

    private String stateLabel(String st) {
        if ("running".equals(st)) return t("运行中");
        if ("starting".equals(st)) return t("启动中");
        if ("stopping".equals(st)) return t("停止中");
        if ("error".equals(st)) return t("异常");
        return t("已停止");
    }

    private int stateColor(String st) {
        if ("running".equals(st)) return Ui.ON_PRIMARY_CONTAINER;
        if ("error".equals(st)) return Ui.WARN;
        if ("starting".equals(st) || "stopping".equals(st)) return Ui.BLUE;
        return Ui.MUTED;
    }

    private int stateBg(String st) {
        if ("running".equals(st)) return Ui.PRIMARY_CONTAINER;
        if ("error".equals(st)) return Ui.DANGER_SOFT;
        if ("starting".equals(st) || "stopping".equals(st)) return Ui.INFO_SOFT;
        return Ui.SURFACE_3;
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
        if (e.startsWith("unknown-action")) return t("不支持的操作");
        if (e.startsWith("protected-process")) return t("系统关键进程，已拒绝");
        if (e.startsWith("protected-pid")) return t("该进程受保护");
        if (e.startsWith("process-not-found")) return t("进程已退出");
        if (e.startsWith("host-unavailable")) return t("Windows 未开启远程控制");
        if (e.contains("pairing-replaced") || e.contains("auth-failed") || e.contains("配对链接")) return t("配对已失效，请重新配对");
        if (e.contains("尚未连接")) return t("尚未连接 Windows");
        return e;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}



