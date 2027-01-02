package chinggu.pcremote;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 参考远程会话 {@code TextTabLayout} 的原生移植：
 * 48dp 高、等宽页签、12sp 标题 + 9sp 说明、1px×12dp 分隔线、选中态 #3A7BFC 4dp 圆角胶囊。
 */
final class SegmentTabView extends LinearLayout {
    interface OnPick { void onPick(int index); }

    private final Context ctx;
    private final int bgColor;
    private final float radiusDp;
    private String[] titles = new String[0];
    private String[] descs;
    private int selected;
    private OnPick listener;

    SegmentTabView(Context c, int bgColor, float radiusDp) {
        super(c);
        ctx = c;
        this.bgColor = bgColor;
        this.radiusDp = radiusDp;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(c, 0);
        setPadding(pad, 0, pad, 0);
        GradientDrawable g = new GradientDrawable();
        g.setColor(bgColor);
        g.setCornerRadius(radiusDp * c.getResources().getDisplayMetrics().density);
        setBackground(g);
    }

    void setTabs(String[] titles, String[] descs, int selected, OnPick l) {
        this.titles = titles == null ? new String[0] : titles;
        this.descs = descs;
        this.listener = l;
        this.selected = Math.max(0, Math.min(selected, this.titles.length - 1));
        build();
    }

    int getSelected() { return selected; }

    void setSelectedSilent(int index) {
        if (index < 0 || index >= titles.length) return;
        selected = index;
        build();
    }

    private void build() {
        removeAllViews();
        int n = titles.length;
        if (n == 0) return;
        float d = ctx.getResources().getDisplayMetrics().density;
        for (int i = 0; i < n; i++) {
            final int idx = i;
            if (i > 0) {
                View line = new View(ctx);
                line.setBackgroundColor(RemoteTheme.参考_DIVIDER);
                LayoutParams dlp = new LayoutParams(Ui.dp(ctx, 1), Ui.dp(ctx, 12));
                dlp.gravity = Gravity.CENTER_VERTICAL;
                addView(line, dlp);
            }
            boolean sel = i == selected;
            LinearLayout cell = new LinearLayout(ctx);
            cell.setOrientation(VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(Ui.dp(ctx, 2), Ui.dp(ctx, 4), Ui.dp(ctx, 2), Ui.dp(ctx, 4));
            if (sel) {
                GradientDrawable pill = new GradientDrawable();
                pill.setColor(RemoteTheme.参考_BLUE);
                pill.setCornerRadius(4f * d);
                cell.setBackground(pill);
            }
            TextView title = new TextView(ctx);
            title.setText(titles[i]);
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
            title.setTextColor(sel ? RemoteTheme.参考_WHITE : RemoteTheme.参考_TEXT70);
            title.setGravity(Gravity.CENTER);
            title.setSingleLine(true);
            title.setIncludeFontPadding(false);
            title.setTypeface(Typeface.DEFAULT, sel ? Typeface.BOLD : Typeface.NORMAL);
            cell.addView(title);
            if (descs != null && i < descs.length && descs[i] != null && !descs[i].isEmpty()) {
                TextView desc = new TextView(ctx);
                desc.setText(descs[i]);
                desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f);
                desc.setTextColor(sel ? RemoteTheme.参考_TEXT60 : RemoteTheme.参考_TEXT40);
                desc.setGravity(Gravity.CENTER);
                desc.setSingleLine(true);
                desc.setIncludeFontPadding(false);
                LinearLayout.LayoutParams dp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                dp.topMargin = Ui.dp(ctx, 1);
                cell.addView(desc, dp);
            }
            cell.setClickable(true);
            cell.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (idx != selected) {
                        selected = idx;
                        build();
                        if (listener != null) listener.onPick(idx);
                    }
                }
            });
            LayoutParams lp = new LayoutParams(0, Ui.dp(ctx, 48), 1f);
            lp.leftMargin = Ui.dp(ctx, 3);
            lp.rightMargin = Ui.dp(ctx, 3);
            addView(cell, lp);
        }
    }
}
