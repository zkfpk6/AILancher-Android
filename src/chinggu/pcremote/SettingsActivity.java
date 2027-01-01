package chinggu.pcremote;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.List;

/** 独立全屏设置页（Material 3 列表风格）：连接、画面、语言、Windows同步、关于与更新。 */
public class SettingsActivity extends BaseActivity implements ControlClient.Listener {
    public static final String EXTRA_URL = "url";

    private Target target;
    private ControlClient client;
    private LinearLayout content;
    private ScrollView scroll;
    private TextView topSub;
    private View topDot;
    private boolean probing;
    private LinearLayout probeButton;
    private boolean autoProbed;
    private boolean wasReady;
    private int restoreScrollY = -1;
    private static int pendingScrollY = -1;
    private List<EndpointSelector.Pick> picks = Collections.emptyList();
    private JSONObject appUpdate;
    private TextView wuStatus, wuMeta, wuProgress;
    private Ui.Meter wuMeter;
    private LinearLayout wuButtonSlot;
    private boolean appUpdatePolling;
    private long appUpdatePollStarted;
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        restoreScrollY = pendingScrollY;
        pendingScrollY = -1;
        I18n.apply(this);
        Theme.sync(this);
        target = Target.parse(getIntent().getStringExtra(EXTRA_URL));
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        buildShell();
        boolean restoring = restoreScrollY >= 0;
        renderAll();
        if (restoring) fadeIn();
        if (target != null) {
            client = new ControlClient(this, target, this);
            client.start();
        }
    }

    /** 主题/主色切换：不重建 Activity、不断开连接，只按新色板重画当前页并做淡入过渡。 */
    private void applyAppearance(final Runnable change) {
        final int y = scroll == null ? 0 : scroll.getScrollY();
        View contentRoot = getWindow().getDecorView().findViewById(android.R.id.content);
        final int oldBg = Ui.BG;
        change.run();
        Theme.apply(this);
        Theme.adopt(this);
        restoreScrollY = y;
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        // 只改 root 背景不够：淡入时 decor 的 alpha=0 会先露出 Window 默认黑底。
        getWindow().setBackgroundDrawable(new ColorDrawable(Ui.BG));
        Theme.systemBars(this);
        buildShell();
        renderAll();
        crossFade(contentRoot, oldBg);
    }

    /** 用切换前的纯色盖住新页再淡出：截图在部分 GPU 上可能整张黑，反而造成黑闪。 */
    private void crossFade(View contentRoot, int oldBg) {
        if (!(contentRoot instanceof ViewGroup)) return;
        View overlay = new View(this);
        overlay.setBackgroundColor(oldBg);
        ((ViewGroup) contentRoot).addView(overlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.animate().alpha(0f).setDuration(180).withEndAction(new Runnable() {
            @Override public void run() {
                ViewGroup parent = (ViewGroup) overlay.getParent();
                if (parent != null) parent.removeView(overlay);
            }
        }).start();
    }

    private Bitmap captureView(View v) {
        if (v == null || v.getWidth() <= 0 || v.getHeight() <= 0) return null;
        try {
            Bitmap b = Bitmap.createBitmap(v.getWidth(), v.getHeight(), Bitmap.Config.ARGB_8888);
            v.draw(new Canvas(b));
            return b;
        } catch (Exception ignored) {
            return null;
        }
    }

    private void fadeIn() {
        final View v = getWindow().getDecorView().findViewById(android.R.id.content);
        v.setAlpha(0f);
        v.animate().alpha(1f).setDuration(180).start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        I18n.apply(this);
        Theme.sync(this);
        renderAll();
    }

    @Override
    protected void onDestroy() {
        ui.removeCallbacksAndMessages(null);
        if (client != null) client.stop();
        super.onDestroy();
    }

    private String t(String zh) { return I18n.t(this, zh); }

    private void buildShell() {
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
        col.addView(Ui.title(this, t("设置"), Ui.FS_H1, Ui.TEXT));
        LinearLayout subRow = Ui.row(this);
        topDot = new View(this);
        topDot.setBackground(Ui.circle(this, Ui.FAINT, 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 7), Ui.dp(this, 7));
        dlp.rightMargin = Ui.dp(this, 6);
        subRow.addView(topDot, dlp);
        topSub = Ui.text(this, t("连接中…"), 11.5f, Ui.MUTED, false);
        subRow.addView(topSub);
        subRow.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(subRow);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = Ui.dp(this, 4);
        bar.addView(col, clp);
        root.addView(bar);

        content = Ui.pageContent(this);
        scroll = Ui.scroll(this, content);
        root.addView(scroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        Insets.applyPage(this, root, bar, null, content);
    }

    private void renderAll() {
        if (content == null) return;
        int y = restoreScrollY >= 0 ? restoreScrollY : scroll.getScrollY();
        restoreScrollY = -1;
        content.removeAllViews();
        addSection(t("连接"));
        addConnectionCard();
        addSection(t("远程画面"));
        addStreamCard();
        addSection(t("语言"));
        addLanguageCard();
        addSection(t("外观"));
        addAppearanceCard();
        addSection(t("更新配置"));
        addSyncCard();
        addSection(t("关于"));
        addAboutCard();
        updateHeader();
        scroll.post(new Runnable() {
            @Override public void run() { scroll.scrollTo(0, Math.min(y, scroll.getChildAt(0) == null ? 0 : scroll.getChildAt(0).getHeight())); }
        });
    }

    private void addSection(String s) {
        TextView tv = Ui.sectionHeader(this, s);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, Ui.S24);
        lp.bottomMargin = Ui.dp(this, Ui.S12);
        content.addView(tv, lp);
    }

    private LinearLayout card() {
        LinearLayout c = Ui.card(this);
        c.setPadding(Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6), Ui.dp(this, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        content.addView(c, lp);
        return c;
    }

    private void addConnectionCard() {
        LinearLayout c = card();
        if (target == null) {
            c.addView(plainRow(t("没有有效的配对链接"), null, null));
            return;
        }

        // 连接状态：不再重复显示「当前地址」大字，当前端点由下面列表的选中态表达。
        LinearLayout status = Ui.row(this);
        status.setGravity(Gravity.CENTER_VERTICAL);
        status.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        View sdot = new View(this);
        boolean ready = client != null && client.isReady();
        sdot.setBackground(Ui.circle(this, ready ? Ui.OK : Ui.WARN, 0));
        LinearLayout.LayoutParams sdlp = new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8));
        sdlp.rightMargin = Ui.dp(this, 9);
        status.addView(sdot, sdlp);
        TextView sv = Ui.text(this, ready ? t("已连接") : t("连接中…"), 13, ready ? Ui.OK : Ui.MUTED, true);
        status.addView(sv, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        int rtt = client == null ? -1 : client.rtt();
        if (ready && rtt > 0) {
            TextView lat = Ui.text(this, rtt + " ms", 12, latencyColor(rtt), true);
            status.addView(lat);
        }
        c.addView(status);
        c.addView(Ui.listDivider(this));

        String manual = EndpointSelector.manualOverride();
        String active = client == null ? "" : client.currentEndpoint();
        if (active == null || active.isEmpty()) active = EndpointSelector.currentEndpoint();
        if (active == null || active.isEmpty()) active = host().lastEndpoint;
        boolean autoSelected = manual == null || manual.isEmpty();

        // 自动选择行显示当前实际使用端点的探测延迟，避免与列表里同一地址的数字不一致。
        long autoLatency = -1;
        for (EndpointSelector.Pick p : picks) {
            if (p.endpoint.label().equals(active)) {
                autoLatency = p.latencyMs;
                break;
            }
        }
        if (autoLatency < 0 && ready) autoLatency = rtt;
        c.addView(endpointRow(t("自动选择"), t("按同网段和延迟自动选最优"), autoSelected,
                autoSelected ? autoLatency : -1, true, new View.OnClickListener() {
                    @Override public void onClick(View v) { autoSwitch(); }
                }));

        if (picks.isEmpty()) {
            for (final Target.Endpoint e : target.endpoints) {
                boolean selected = !autoSelected && e.label().equals(manual);
                boolean inUse = e.label().equals(active);
                c.addView(endpointRow(e.label(), inUse ? t("使用中") : t("直连地址"),
                        selected, -1, false, new View.OnClickListener() {
                            @Override public void onClick(View v) { manualSwitch(e.label()); }
                        }));
            }
        } else {
            for (final EndpointSelector.Pick p : picks) {
                boolean selected = !autoSelected && p.endpoint.label().equals(manual);
                String sub = p.latencyMs < 0 ? t("不可达 · 重试")
                        : (p.sameSubnet ? t("同网段") : t("直连"));
                if (p.endpoint.label().equals(active)) sub = t("使用中") + (p.latencyMs >= 0 ? " · " + sub : "");
                c.addView(endpointRow(p.endpoint.label(), sub, selected, p.latencyMs, false,
                        new View.OnClickListener() {
                            @Override public void onClick(View v) { manualSwitch(p.endpoint.label()); }
                        }));
            }
        }
        if (target.endpoints.isEmpty()) {
            c.addView(plainRow(t("链接里没有可用地址"), null, null));
        }
        c.addView(Ui.listDivider(this));
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 10), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 6));
        probeButton = Ui.button(this, R.drawable.ic_refresh, probing ? t("测速中…") : t("测速"), Ui.BTN_TONAL,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { probeEndpoints(); }
                });
        probeButton.setEnabled(!probing);
        probeButton.setAlpha(probing ? 0.65f : 1f);
        row.addView(probeButton, new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f));
        row.addView(Ui.hspace(this, 8));
        row.addView(Ui.compact(Ui.button(this, R.drawable.ic_download, t("读取设置"), Ui.BTN_OUTLINED,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { fetchPcSettings(true); }
                })), new LinearLayout.LayoutParams(0, Ui.dp(this, 40), 1f));
        c.addView(row);

        // 首次进入设置页自动探一次，列表里先有延迟；用户点「测速」仍可重测。
        if (picks.isEmpty() && !probing && !autoProbed && !target.endpoints.isEmpty()) {
            autoProbed = true;
            ui.postDelayed(new Runnable() {
                @Override public void run() { probeEndpoints(); }
            }, 260);
        }
    }

    /** 端点行：左圆点（延迟分级着色）+ IP，右侧延迟数值与选中勾。 */
    private LinearLayout endpointRow(String title, String sub, boolean selected, long latency, boolean auto,
                                     View.OnClickListener click) {
        LinearLayout row = Ui.row(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 9), Ui.dp(this, 12), Ui.dp(this, 9));
        row.setMinimumHeight(Ui.dp(this, 54));
        View dot = new View(this);
        dot.setBackground(Ui.circle(this, latencyColor(latency), 0));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(this, 9), Ui.dp(this, 9));
        dlp.rightMargin = Ui.dp(this, 10);
        row.addView(dot, dlp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = Ui.text(this, title, auto ? 13.5f : 13, Ui.TEXT, true);
        if (!auto) tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setSingleLine(true);
        tv.setEllipsize(TextUtils.TruncateAt.END);
        col.addView(tv);
        TextView sv = Ui.text(this, sub, 10.5f, Ui.MUTED, false);
        sv.setMaxLines(2);
        sv.setEllipsize(TextUtils.TruncateAt.END);
        sv.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(sv);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView lat = Ui.text(this, latency >= 0 ? latency + " ms" : (auto ? t("自动") : "—"),
                12, latencyColor(latency), true);
        lat.setPadding(Ui.dp(this, 8), 0, 0, 0);
        row.addView(lat);
        if (selected) {
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 18), Ui.dp(this, 18));
            ilp.leftMargin = Ui.dp(this, 8);
            row.addView(Ui.icon(this, R.drawable.ic_check, 18, Ui.PRIMARY), ilp);
        }
        Ui.press(row, Ui.round(this, selected ? Ui.tint(Ui.PRIMARY, 0x24) : Color.TRANSPARENT,
                16, selected ? Ui.PRIMARY : 0, selected ? 1.4f : 0));
        row.setOnClickListener(click);
        return row;
    }

    private int latencyColor(long latency) {
        if (latency < 0) return Ui.FAINT;
        if (latency < 30) return Ui.OK;
        if (latency < 80) return Ui.WARN;
        if (latency <= 150) return Ui.SLOW;
        return Ui.DANGER;
    }

    private void autoSwitch() {
        EndpointSelector.clearManual();
        if (client != null) client.switchEndpoint("");
        toast(t("已切换为自动选择"));
        renderAll();
    }

    private void addStreamCard() {
        LinearLayout c = card();
        final StreamSettings s = StreamSettings.load(this);
        c.addView(switchRow(t("自适应"), t("按实时帧率自动升降档"), s.adaptive, new Ui.OnToggle() {
            @Override public void onToggle(boolean checked) {
                StreamSettings n = StreamSettings.load(SettingsActivity.this);
                n.adaptive = checked;
                n.ladderIndex = StreamSettings.nearestLadder(n.height, n.fps);
                n.save(SettingsActivity.this);
                renderAll();
            }
        }));

        LinearLayout resWrap = new LinearLayout(this);
        resWrap.setOrientation(LinearLayout.VERTICAL);
        resWrap.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 6));
        resWrap.addView(Ui.text(this, t("分辨率（16:9）"), 11.5f, Ui.MUTED, false));
        LinearLayout resRow = Ui.row(this);
        resRow.setPadding(0, Ui.dp(this, 8), 0, 0);
        for (int i = 0; i < StreamSettings.HEIGHT_OPTIONS.length; i++) {
            final int h = StreamSettings.HEIGHT_OPTIONS[i];
            TextView chip = Ui.chip(this, StreamSettings.HEIGHT_LABELS[i], !s.adaptive && s.height == h,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            StreamSettings n = StreamSettings.load(SettingsActivity.this);
                            n.adaptive = false;
                            n.height = h;
                            n.save(SettingsActivity.this);
                            renderAll();
                        }
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, 6);
            resRow.addView(chip, lp);
        }
        resWrap.addView(resRow);
        c.addView(resWrap);

        LinearLayout fpsWrap = new LinearLayout(this);
        fpsWrap.setOrientation(LinearLayout.VERTICAL);
        fpsWrap.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 10));
        fpsWrap.addView(Ui.text(this, t("帧率"), 11.5f, Ui.MUTED, false));
        LinearLayout fpsRow = Ui.row(this);
        fpsRow.setPadding(0, Ui.dp(this, 8), 0, 0);
        for (int i = 0; i < StreamSettings.FPS_OPTIONS.length; i++) {
            final int f = StreamSettings.FPS_OPTIONS[i];
            TextView chip = Ui.chip(this, f + " fps", !s.adaptive && s.fps == f,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            StreamSettings n = StreamSettings.load(SettingsActivity.this);
                            n.adaptive = false;
                            n.fps = f;
                            n.save(SettingsActivity.this);
                            renderAll();
                        }
                    });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 34), 1f);
            if (i > 0) lp.leftMargin = Ui.dp(this, 5);
            fpsRow.addView(chip, lp);
        }
        fpsWrap.addView(fpsRow);
        TextView sum = Ui.text(this, s.summary(this), 11.5f, Ui.FAINT, false);
        sum.setPadding(0, Ui.dp(this, 10), 0, 0);
        fpsWrap.addView(sum);
        c.addView(fpsWrap);
    }

    private void addLanguageCard() {
        LinearLayout c = card();
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        final boolean en = "en".equals(Prefs.language(this));
        TextView zh = Ui.chip(this, "简体中文", !en, new View.OnClickListener() {
            @Override public void onClick(View v) { switchLang("zh"); }
        });
        TextView eng = Ui.chip(this, "English", en, new View.OnClickListener() {
            @Override public void onClick(View v) { switchLang("en"); }
        });
        row.addView(zh, new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f));
        row.addView(Ui.hspace(this, 8));
        row.addView(eng, new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f));
        c.addView(row);
    }

    /** 外观：主题（跟随系统/浅色/深色）+ 主色（紫/蓝/绿/橙），切换后立即重建界面。 */
    private void addAppearanceCard() {
        LinearLayout c = card();

        LinearLayout trow = Ui.row(this);
        trow.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 4));
        final String cur = Prefs.theme(this);
        String[] modes = {Theme.SYSTEM, Theme.LIGHT, Theme.DARK};
        for (int i = 0; i < modes.length; i++) {
            final String mode = modes[i];
            TextView chip = Ui.chip(this, Theme.modeLabel(this, mode), mode.equals(cur), new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (mode.equals(Prefs.theme(SettingsActivity.this))) return;
                    applyAppearance(new Runnable() {
                        @Override public void run() { Prefs.setTheme(SettingsActivity.this, mode); }
                    });
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 36), 1f);
            if (i < modes.length - 1) lp.rightMargin = Ui.dp(this, 8);
            trow.addView(chip, lp);
        }
        c.addView(trow);
        c.addView(Ui.listDivider(this));

        LinearLayout arow = Ui.row(this);
        arow.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        boolean dark = Theme.isDark(this);
        int[] swatches = Theme.accentSwatches(dark);
        int current = Prefs.accent(this);
        for (int i = 0; i < swatches.length; i++) {
            final int idx = i;
            FrameLayout dot = new FrameLayout(this);
            dot.setClickable(true);
            View ring = new View(this);
            if (i == current) {
                ring.setBackground(Ui.circle(this, Color.TRANSPARENT, Ui.PRIMARY));
                dot.addView(ring, new FrameLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44), Gravity.CENTER));
            }
            View fill = new View(this);
            fill.setBackground(Ui.circle(this, swatches[i], 0));
            dot.addView(fill, new FrameLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30), Gravity.CENTER));
            dot.setContentDescription(Theme.ACCENT_ZH[i]);
            dot.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx == Prefs.accent(SettingsActivity.this)) return;
                    applyAppearance(new Runnable() {
                        @Override public void run() { Prefs.setAccent(SettingsActivity.this, idx); }
                    });
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 46), 1f);
            dot.setLayoutParams(lp);
            arow.addView(dot);
        }
        c.addView(arow);
    }

    private void addSyncCard() {
        LinearLayout c = card();
        final boolean sync = Prefs.pcSync(this);
        TextView note = Ui.text(this, t("仅用于检查 Android 新版本，不影响配对与远程连接"), 11.5f, Ui.MUTED, false);
        note.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 14), 0);
        c.addView(note);
        c.addView(switchRow(t("同步 Windows 配置"), sync ? t("只读，来自 Windows") : t("Android 独立设置"), sync,
                new Ui.OnToggle() {
                    @Override public void onToggle(boolean checked) {
                        Prefs.setPcSync(SettingsActivity.this, checked);
                        if (checked) fetchPcSettings(false);
                        renderAll();
                    }
                }));
        c.addView(Ui.listDivider(this));

        LinearLayout tokenBox = new LinearLayout(this);
        tokenBox.setOrientation(LinearLayout.VERTICAL);
        tokenBox.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 6));
        tokenBox.addView(Ui.text(this, "GitHub Token", 12, Ui.MUTED, false));
        final EditText token = Ui.textField(this, "ghp_…", false);
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        token.setText(Prefs.githubToken(this));
        token.setEnabled(!sync);
        token.setAlpha(sync ? 0.72f : 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tlp.topMargin = Ui.dp(this, 8);
        tokenBox.addView(token, tlp);
        if (!sync) {
            token.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
                @Override public void afterTextChanged(Editable s) {
                    Prefs.setGithubToken(SettingsActivity.this, s.toString().trim());
                }
            });
        }
        c.addView(tokenBox);

        c.addView(switchRow(t("使用镜像站"), null, Prefs.mirrorEnabled(this), new Ui.OnToggle() {
            @Override public void onToggle(boolean checked) {
                if (Prefs.pcSync(SettingsActivity.this)) {
                    toast(t("已同步自 Windows"));
                    renderAll();
                    return;
                }
                Prefs.setMirrorEnabled(SettingsActivity.this, checked);
                renderAll();
            }
        }));
        c.addView(Ui.listDivider(this));
        LinearLayout mir = new LinearLayout(this);
        mir.setOrientation(LinearLayout.VERTICAL);
        mir.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        mir.addView(Ui.text(this, t("镜像站列表"), 11.5f, Ui.MUTED, false));
        TextView list = Ui.text(this, mirrorsText(), 12.5f, Ui.TEXT, false);
        list.setPadding(0, Ui.dp(this, 6), 0, 0);
        mir.addView(list);
        c.addView(mir);
        if (!sync) {
            LinearLayout btnRow = Ui.row(this);
            btnRow.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 10));
            btnRow.addView(Ui.button(this, R.drawable.ic_download, t("读取设置"), Ui.BTN_TONAL,
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { fetchPcSettings(true); }
                    }), new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 40)));
            c.addView(btnRow);
        }
    }

    /** Windows 本体更新：检查、下载、安装、重启全过程都在 Windows 侧完成，Android 只发起与观察。 */
    private void addWindowsUpdateCard() {
        LinearLayout c = card();
        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 8));
        head.addView(Ui.icon(this, R.drawable.ic_cloud, 21, Ui.PRIMARY),
                new LinearLayout.LayoutParams(Ui.dp(this, 29), Ui.dp(this, 29)));
        LinearLayout hc = new LinearLayout(this);
        hc.setOrientation(LinearLayout.VERTICAL);
        hc.addView(Ui.title(this, t("Windows 本体"), 15.5f, Ui.TEXT));
        TextView hs = Ui.text(this, t("与 Windows「关于」共用同一更新源"), 11, Ui.MUTED, false);
        hs.setPadding(0, Ui.dp(this, 3), 0, 0);
        hc.addView(hs);
        head.addView(hc, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(head);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 14), Ui.dp(this, 2), Ui.dp(this, 14), Ui.dp(this, 12));
        wuStatus = Ui.text(this, "", 13, Ui.MUTED, true);
        body.addView(wuStatus);
        wuMeta = Ui.text(this, "", 11, Ui.FAINT, false);
        wuMeta.setPadding(0, Ui.dp(this, 5), 0, 0);
        body.addView(wuMeta);
        wuMeter = new Ui.Meter(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 8));
        mlp.topMargin = Ui.dp(this, 10);
        body.addView(wuMeter, mlp);
        wuProgress = Ui.text(this, "", 11, Ui.MUTED, false);
        wuProgress.setPadding(0, Ui.dp(this, 6), 0, 0);
        body.addView(wuProgress);
        wuButtonSlot = new LinearLayout(this);
        wuButtonSlot.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42));
        blp.topMargin = Ui.dp(this, 12);
        body.addView(wuButtonSlot, blp);
        c.addView(body);
        updateWindowsUpdateCard();
    }

    private void updateWindowsUpdateCard() {
        if (wuStatus == null) return;
        String phase = appUpdate == null ? "idle" : appUpdate.optString("phase", "idle");
        String current = appUpdate == null ? "" : appUpdate.optString("current", "");
        String latest = appUpdate == null ? "" : appUpdate.optString("latest", "");
        String error = appUpdate == null ? "" : appUpdate.optString("error", "");
        String status;
        int color = Ui.MUTED;
        if ("checking".equals(phase)) { status = t("正在检查 Windows 版本…"); color = Ui.BLUE; }
        else if ("available".equals(phase)) { status = t("发现新版本") + " " + latest; color = Ui.WARN; }
        else if ("up-to-date".equals(phase)) { status = t("已是最新版本"); color = Ui.OK; }
        else if ("downloading".equals(phase)) { status = t("正在下载更新…"); color = Ui.BLUE; }
        else if ("installing".equals(phase)) { status = t("正在安装更新…"); color = Ui.BLUE; }
        else if ("restarting".equals(phase)) { status = t("Windows 正在重启，客户端会自动重连…"); color = Ui.WARN; }
        else if ("error".equals(phase)) { status = t("更新失败") + (error.isEmpty() ? "" : "：" + error); color = Ui.DANGER; }
        else if (appUpdate == null) { status = t("尚未检查 Windows 版本"); }
        else { status = t("尚未检查 Windows 版本"); }
        wuStatus.setText(status);
        wuStatus.setTextColor(color);

        StringBuilder meta = new StringBuilder();
        if (!current.isEmpty()) meta.append(t("当前")).append(" ").append(current);
        if (!latest.isEmpty()) {
            if (meta.length() > 0) meta.append(" · ");
            meta.append(t("最新")).append(" ").append(latest);
        }
        if (meta.length() == 0) meta.append(t("连接后可检查并安装 Windows 本体更新"));
        wuMeta.setText(meta.toString());

        boolean downloading = "downloading".equals(phase);
        boolean installing = "installing".equals(phase) || "restarting".equals(phase);
        int percent = appUpdate == null ? 0 : appUpdate.optInt("percent", 0);
        wuMeter.setVisibility(downloading ? View.VISIBLE : View.GONE);
        wuMeter.set(percent, Ui.PRIMARY);
        if (downloading) {
            wuProgress.setVisibility(View.VISIBLE);
            wuProgress.setText(percent + "%");
        } else if (installing) {
            wuProgress.setVisibility(View.VISIBLE);
            wuProgress.setText(t("即将重启 Windows，请保持连接"));
        } else {
            wuProgress.setVisibility(View.GONE);
        }

        if (wuButtonSlot != null) {
            wuButtonSlot.removeAllViews();
            boolean busy = "checking".equals(phase) || downloading || installing;
            String label;
            int kind;
            if ("available".equals(phase)) { label = t("安装") + " " + latest; kind = Ui.BTN_FILLED; }
            else if (busy) { label = t("更新中…"); kind = Ui.BTN_OUTLINED; }
            else if ("up-to-date".equals(phase)) { label = t("重新检查"); kind = Ui.BTN_TONAL; }
            else { label = t("检查更新"); kind = Ui.BTN_TONAL; }
            LinearLayout btn = Ui.button(this, R.drawable.ic_refresh, label, kind, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    String p = appUpdate == null ? "" : appUpdate.optString("phase", "");
                    if ("available".equals(p)) confirmInstallWindowsUpdate();
                    else checkWindowsUpdate();
                }
            });
            btn.setEnabled(!busy);
            btn.setAlpha(busy ? 0.6f : 1f);
            wuButtonSlot.addView(btn, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42)));
        }
    }

    private void checkWindowsUpdate() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.request("app-update-check", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) appUpdate = data;
                else toast(t("操作失败") + "：" + friendly(error));
                updateWindowsUpdateCard();
                startAppUpdatePolling();
            }
        });
    }

    private void confirmInstallWindowsUpdate() {
        String latest = appUpdate == null ? "" : appUpdate.optString("latest", "");
        Ui.confirm(this, t("安装 Windows 更新"),
                t("Windows 会下载并替换程序，然后自动重启；正在运行的服务会停止。安装期间请保持连接。"),
                t("安装") + (latest.isEmpty() ? "" : " " + latest), new Runnable() {
                    @Override public void run() { installWindowsUpdate(); }
                });
    }

    private void installWindowsUpdate() {
        if (client == null || !client.isReady()) { toast(t("尚未连接 Windows")); return; }
        client.request("app-update-install", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) appUpdate = data;
                else toast(t("操作失败") + "：" + friendly(error));
                updateWindowsUpdateCard();
                startAppUpdatePolling();
            }
        });
    }

    private void startAppUpdatePolling() {
        if (appUpdatePolling) return;
        appUpdatePolling = true;
        appUpdatePollStarted = System.currentTimeMillis();
        ui.postDelayed(new Runnable() {
            @Override public void run() { pollAppUpdate(); }
        }, 700);
    }

    private void pollAppUpdate() {
        if (!appUpdatePolling || isFinishing()) return;
        if (client == null || !client.isReady()) {
            if (System.currentTimeMillis() - appUpdatePollStarted > 90000) { appUpdatePolling = false; return; }
            ui.postDelayed(new Runnable() {
                @Override public void run() { pollAppUpdate(); }
            }, 1500);
            return;
        }
        client.request("app-update-status", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) {
                    appUpdate = data;
                    updateWindowsUpdateCard();
                }
                String phase = appUpdate == null ? "" : appUpdate.optString("phase", "");
                boolean busy = "checking".equals(phase) || "downloading".equals(phase)
                        || "installing".equals(phase) || "restarting".equals(phase);
                if (busy && System.currentTimeMillis() - appUpdatePollStarted < 90000) {
                    ui.postDelayed(new Runnable() {
                        @Override public void run() { pollAppUpdate(); }
                    }, 1000);
                } else {
                    appUpdatePolling = false;
                }
            }
        });
    }

    private void addAboutCard() {
        LinearLayout c = card();
        LinearLayout ver = Ui.row(this);
        ver.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 12));
        ver.addView(Ui.icon(this, R.drawable.ic_info, 22, Ui.PRIMARY), new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.title(this, "AILancher " + UpdateChecker.currentVersion(this), 17, Ui.TEXT));
        TextView tag = Ui.text(this, t("Android 控制器 · 连接 Windows 控制本地服务与桌面"), 11.5f, Ui.MUTED, false);
        tag.setPadding(0, Ui.dp(this, 3), 0, 0);
        col.addView(tag);
        ver.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        c.addView(ver);

        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("版本号"), UpdateChecker.currentVersion(this) + " (" + versionCode() + ")"));
        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("包名"), getPackageName()));
        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("安装时间"), installTime()));
        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("安装包大小"), apkSize()));
        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("更新源"), t("GitHub Releases（APK / zip）")));
        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("连接方式"), t("局域网或虚拟局域网直连，同网段优先")));
        c.addView(Ui.listDivider(this));
        c.addView(infoRow(t("传输"), t("WebSocket + 端到端加密，低清预览只读")));
        c.addView(Ui.listDivider(this));
        c.addView(switchRow(t("自动检查更新"), null, Prefs.autoCheckUpdate(this), new Ui.OnToggle() {
            @Override public void onToggle(boolean checked) {
                Prefs.setAutoCheckUpdate(SettingsActivity.this, checked);
                renderAll();
            }
        }));
        c.addView(Ui.listDivider(this));
        LinearLayout upd = new LinearLayout(this);
        upd.setOrientation(LinearLayout.VERTICAL);
        upd.setPadding(Ui.dp(this, 14), Ui.dp(this, 12), Ui.dp(this, 14), Ui.dp(this, 12));
        upd.addView(Ui.text(this, updateStatusText(), 13, UpdateChecker.hasUpdate(this) ? Ui.WARN : Ui.MUTED, UpdateChecker.hasUpdate(this)));
        boolean has = UpdateChecker.hasUpdate(this);
        LinearLayout btn = has
                ? Ui.button(this, R.drawable.ic_download, t("立即更新"), Ui.BTN_FILLED, new View.OnClickListener() {
                    @Override public void onClick(View v) { openUpdate(); }
                })
                : Ui.button(this, R.drawable.ic_refresh, t("检查更新"), Ui.BTN_TONAL, new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        toast(t("正在检查更新"));
                        UpdateChecker.check(SettingsActivity.this, true, new UpdateChecker.Callback() {
                            @Override public void onDone(boolean available, String version, String url, String error) {
                                renderAll();
                            }
                        });
                    }
                });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(this, 42));
        blp.topMargin = Ui.dp(this, 10);
        upd.addView(btn, blp);
        c.addView(upd);

        addSection(t("链接"));
        LinearLayout links = card();
        links.addView(linkRow(R.drawable.ic_remote, t("Windows 端 AILancher"),
                t("被控端：先装 Windows 并开启远程控制"),
                "https://github.com/zkfpk6/AILancher/releases/latest"));
        links.addView(Ui.listDivider(this));
        links.addView(linkRow(R.drawable.ic_cloud, t("Android 仓库"),
                "github.com/zkfpk6/AILancher-Android",
                "https://github.com/zkfpk6/AILancher-Android"));
        links.addView(Ui.listDivider(this));
        links.addView(linkRow(R.drawable.ic_download, t("发布页"),
                t("历史版本与更新说明"),
                "https://github.com/zkfpk6/AILancher-Android/releases"));
        links.addView(Ui.listDivider(this));
        links.addView(linkRow(R.drawable.ic_terminal, t("问题反馈"),
                "github.com/zkfpk6/AILancher-Android/issues",
                "https://github.com/zkfpk6/AILancher-Android/issues"));

        addSection(t("帮助"));
        LinearLayout help = card();
        help.addView(linkRow(R.drawable.ic_info, t("使用说明"),
                t("配对、连接、服务与远程控制"),
                "https://github.com/zkfpk6/AILancher-Android/blob/main/README.md"));
        help.addView(Ui.listDivider(this));
        help.addView(linkRow(R.drawable.ic_folder, t("文档索引"),
                "docs/00_索引.md",
                "https://github.com/zkfpk6/AILancher-Android/blob/main/docs/00_索引.md"));
        help.addView(Ui.listDivider(this));
        help.addView(Ui.listRow(this, R.drawable.ic_copy, t("复制诊断信息"),
                t("版本、系统、连接地址，反馈时用"), null, false,
                new View.OnClickListener() {
                    @Override public void onClick(View v) { Ui.copy(SettingsActivity.this, t("诊断信息"), diagnostics()); }
                }));

        TextView legal = Ui.text(this,
                t("MIT License · © 2026 zkfpk6") + "\n" + t("本应用只连接你指定的 Windows，不上传任何使用数据。"),
                11, Ui.FAINT, false);
        legal.setPadding(Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 6), 0);
        content.addView(legal);
    }

    private LinearLayout infoRow(String label, String value) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 14), Ui.dp(this, 11));
        TextView lab = Ui.text(this, label, 13, Ui.MUTED, false);
        lab.setSingleLine(true);
        r.addView(lab, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView v = Ui.text(this, value, 12.5f, Ui.TEXT, false);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        v.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        vlp.leftMargin = Ui.dp(this, 12);
        r.addView(v, vlp);
        return r;
    }

    private LinearLayout linkRow(int icon, String title, String sub, final String url) {
        return Ui.listRow(this, icon, title, sub, null, true, new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
                catch (Exception e) { toast(t("无法打开浏览器")); }
            }
        });
    }

    private String versionCode() {
        try {
            return String.valueOf(getPackageManager().getPackageInfo(getPackageName(), 0).versionCode);
        } catch (Exception e) { return "—"; }
    }

    private String installTime() {
        try {
            long at = getPackageManager().getPackageInfo(getPackageName(), 0).lastUpdateTime;
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.getDefault())
                    .format(new java.util.Date(at));
        } catch (Exception e) { return "—"; }
    }

    private String apkSize() {
        try {
            android.content.pm.ApplicationInfo ai =
                    getPackageManager().getApplicationInfo(getPackageName(), 0);
            long len = new java.io.File(ai.sourceDir).length();
            return String.format(java.util.Locale.US, "%.1f MB", len / 1048576.0);
        } catch (Exception e) { return "—"; }
    }

    private String diagnostics() {
        String ep = target == null ? "—" : target.url;
        return "AILancher " + UpdateChecker.currentVersion(this) + " (" + versionCode() + ")\n"
                + "Android " + android.os.Build.VERSION.RELEASE + " / API " + android.os.Build.VERSION.SDK_INT + "\n"
                + "Device " + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL + "\n"
                + "Endpoint " + ep + "\n"
                + "Theme " + Prefs.theme(this) + " / accent " + Prefs.accent(this) + " / lang " + Prefs.language(this);
    }

    private void openUpdate() {
        String u = Prefs.updateUrl(this);
        if (u == null || u.isEmpty()) u = "https://github.com/zkfpk6/AILancher-Android/releases";
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); }
        catch (Exception e) { toast(t("无法打开浏览器")); }
    }

    private LinearLayout plainRow(String title, String sub, String trailing) {
        LinearLayout r = Ui.listRow(this, 0, title, sub, trailing, false, null);
        return r;
    }

    private LinearLayout switchRow(String title, String sub, boolean checked, final Ui.OnToggle toggle) {
        LinearLayout r = Ui.row(this);
        r.setPadding(Ui.dp(this, 14), Ui.dp(this, 11), Ui.dp(this, 12), Ui.dp(this, 11));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(Ui.text(this, title, 14.5f, Ui.TEXT, true));
        if (sub != null && !sub.isEmpty()) {
            TextView s = Ui.text(this, sub, 11.5f, Ui.MUTED, false);
            s.setPadding(0, Ui.dp(this, 3), 0, 0);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        r.addView(new Ui.SwitchView(this, checked, new Ui.OnToggle() {
            @Override public void onToggle(boolean c) {
                if (toggle != null) toggle.onToggle(c);
            }
        }));
        return r;
    }

    private void probeEndpoints() {
        if (target == null || probing) return;
        probing = true;
        // 只更新按钮状态，不重建整页：旧实现一进来就 renderAll，正在测速的列表会闪一下并回到顶部。
        if (probeButton != null) {
            probeButton.setEnabled(false);
            probeButton.setAlpha(0.65f);
        }
        Thread th = new Thread(new Runnable() {
            @Override public void run() {
                final List<EndpointSelector.Pick> res = EndpointSelector.probeAll(SettingsActivity.this, target);
                ui.post(new Runnable() {
                    @Override public void run() {
                        probing = false;
                        picks = res == null ? Collections.<EndpointSelector.Pick>emptyList() : res;
                        renderAll();
                    }
                });
            }
        }, "ep-probe");
        th.setDaemon(true);
        th.start();
    }

    private void manualSwitch(String endpoint) {
        if (TextUtils.isEmpty(endpoint)) return;
        EndpointSelector.setManual(endpoint);
        if (client != null) client.switchEndpoint(endpoint);
        toast(t("已切换到 ") + endpoint);
        // 立即重画选中态，不等重连回来：否则用户只看到 toast，列表还是旧勾选。
        renderAll();
    }

    private void switchLang(String lang) {
        Prefs.setLanguage(this, lang);
        recreate();
    }

    private String updateStatusText() {
        if (UpdateChecker.hasUpdate(this)) {
            return t("发现新版本") + " " + Prefs.updateVersion(this);
        }
        long at = Prefs.updateCheckedAt(this);
        String err = Prefs.updateError(this);
        if (at > 0 && err != null && !err.isEmpty()) return t("检查失败");
        if (at > 0) return t("已是最新版本");
        return t("尚未检查更新");
    }

    private String mirrorsText() {
        String raw = Prefs.mirrorsJson(this);
        if ((raw == null || raw.isEmpty())) {
            String cache = Prefs.pcSettingsCache(this);
            if (!cache.isEmpty()) {
                try {
                    JSONArray arr = new JSONObject(cache).optJSONArray("mirrors");
                    if (arr != null) raw = arr.toString();
                } catch (Exception ignored) { }
            }
        }
        if (raw == null || raw.isEmpty()) return "—";
        StringBuilder sb = new StringBuilder();
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(o.optBoolean("enabled", true) ? "● " : "○ ")
                        .append(o.optString("name", "mirror"))
                        .append("  ").append(o.optString("prefix", ""));
            }
        } catch (Exception e) { return raw; }
        return sb.length() == 0 ? "—" : sb.toString();
    }

    /** 连接中也要能回显准备连的 IP：优先用本次连接目标，避免显示上一次成功过的旧端点。 */
    private String currentEndpointLabel() {
        String ep = client == null ? "" : client.currentEndpoint();
        if (ep != null && !ep.isEmpty()) return ep;
        if (target != null && !target.endpoints.isEmpty()) return target.endpoints.get(0).label();
        ep = host().lastEndpoint;
        return ep == null || ep.isEmpty() ? "—" : ep;
    }

    private Prefs.Host host() {
        if (target == null) return new Prefs.Host();
        for (Prefs.Host h : Prefs.hosts(this)) {
            Target t = Target.parse(h.url);
            if (target.url.equals(h.url) || (t != null && target.code.equals(t.code))) return h;
        }
        return new Prefs.Host();
    }

    private void fetchPcSettings(final boolean manual) {
        if (client == null || !client.isReady()) {
            if (manual) toast(t("尚未连接 Windows"));
            return;
        }
        client.request("settings", null, new ControlClient.Callback() {
            @Override public void onResult(boolean ok, JSONObject data, String error) {
                if (ok && data != null) {
                    Prefs.cachePcSettings(SettingsActivity.this, data);
                    if (manual) toast(t("同步成功"));
                    renderAll();
                } else if (manual || Prefs.pcSync(SettingsActivity.this)) {
                    toast(t("同步失败") + (error == null || error.isEmpty() ? "" : "：" + error));
                }
            }
        });
    }

    private void updateHeader() {
        if (topSub == null) return;
        boolean ready = client != null && client.isReady();
        if (!ready && target == null) {
            if (topDot != null) topDot.setBackground(Ui.circle(this, Ui.MUTED, 0));
            topSub.setText(t("未连接"));
            return;
        }
        if (topDot != null) topDot.setBackground(Ui.circle(this, ready ? Ui.OK : Ui.WARN, 0));
        if (ready) {
            int rtt = client == null ? -1 : client.rtt();
            topSub.setText(t("已连接") + (rtt > 0 ? " · " + rtt + " ms" : ""));
        } else {
            topSub.setText(t("连接中…"));
        }
    }

    @Override
    public void onState(final String state, final String detail) {
        ui.post(new Runnable() { @Override public void run() { updateHeader(); } });
    }

    @Override
    public void onReady(final String name) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (name != null && !name.isEmpty() && target != null) Prefs.rename(SettingsActivity.this, target.url, name);
                updateHeader();
                // 连上电脑即读取并缓存Windows token 与镜像站配置
                fetchPcSettings(false);
                if (client != null && client.isReady()) {
                    client.request("app-update-status", null, new ControlClient.Callback() {
                        @Override public void onResult(boolean ok, JSONObject data, String error) {
                            if (ok && data != null) {
                                appUpdate = data;
                                updateWindowsUpdateCard();
                            }
                        }
                    });
                }
                if (!wasReady) {
                    wasReady = true;
                    renderAll();
                }
            }
        });
    }

    @Override public void onSnapshot(JSONObject snapshot) { }

    @Override
    public void onAddrs() {
        ui.post(new Runnable() {
            @Override public void run() {
                if (target != null) target = Target.parse(target.url);
                renderAll();
            }
        });
    }

    @Override
    public void onFatal(final String message) {
        ui.post(new Runnable() {
            @Override public void run() { toast(friendly(message)); }
        });
    }

    @Override
    public void onToast(final String message) {
        ui.post(new Runnable() {
            @Override public void run() { toast(friendly(message)); }
        });
    }

    private String friendly(String m) {
        if (m == null) return "";
        if (m.contains("pairing-replaced") || m.contains("auth-failed") || m.contains("配对链接")) return t("配对已失效，请重新配对");
        return m;
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }
}



