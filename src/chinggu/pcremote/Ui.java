package chinggu.pcremote;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.text.InputType;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/**
 * AILancher Material 3 Expressive 设计系统（参考 Read You / Material Files 的 M3 信息架构）。
 * 纯原生控件，无 AndroidX 依赖。
 */
final class Ui {
    /**
     * 色板在运行时由 {@link Theme#apply} 赋值（深色/浅色 + 4 套主色）。
     * 这里给的是深色·紫色默认值，任何界面构造前都必须先调用 I18n.apply(…) / Theme.apply(…)。
     */
    static int BG = 0xFF101116;
    static int SURFACE = 0xFF181920;
    static int SURFACE_1 = 0xFF1C1D24;
    static int SURFACE_2 = 0xFF24252D;
    static int SURFACE_3 = 0xFF2E3039;
    static int SURFACE_4 = 0xFF383A44;
    static int DIVIDER = 0xFF3A443D;
    static int CARD_BORDER = 0xFF3A443D;
    static int CONTROL_BORDER = 0xFF5D6A60;
    static int STROKE = DIVIDER;
    static int OUTLINE = CONTROL_BORDER;
    static int OUTLINE_VAR = DIVIDER;
    static int TEXT = 0xFFE8EFE9;
    static int MUTED = 0xFFC3CCC4;
    static int FAINT = 0xFF93A098;
    static int DISABLED_TEXT = 0xFF6B756D;
    static int PRIMARY = 0xFFD0BCFF;
    static int ACCENT = PRIMARY;
    static int ON_PRIMARY = 0xFF381E72;
    static int ON_ACCENT = ON_PRIMARY;
    static int PRIMARY_CONTAINER = 0xFF4F378B;
    static int ON_PRIMARY_CONTAINER = 0xFFEADDFF;
    static int ACCENT_PRESSED = 0xFFBBA4F5;
    static int SECONDARY = 0xFFCCC2DC;
    static int SECONDARY_CONTAINER = 0xFF4A4458;
    static int ON_SECONDARY_CONTAINER = 0xFFE8DEF8;
    static int SURFACE_VARIANT = 0xFF49454F;
    static int DANGER = 0xFFF2B8B5;
    static int ERROR_CONTAINER = 0xFF8C1D18;
    static int ON_ERROR_CONTAINER = 0xFFFFDAD6;
    static int OK = 0xFF8CD8A3;
    static int WARN = 0xFFF2C46D;
    static int SLOW = 0xFFF0A65C;
    static int OK_SOFT = 0x228CD8A3;
    static int WARN_SOFT = 0x22F2C46D;
    static int DANGER_SOFT = 0x33F2B8B5;
    static int INFO_SOFT = 0x33264B73;
    static int BLUE = 0xFFA8C7FA;
    static int ON_BLUE = 0xFF0A315F;
    static int MONO_COLOR = 0xFFD5CBE5;
    /** 概览「进入桌面」大卡：深色板在所有主题下都保持同一块深色，避免浅色主题下变白失去主入口感。 */
    static int HERO = 0xFF101413;
    static int ON_HERO = 0xFFF1F5F1;
    static int HERO_MUTED = 0xFFB9C6BC;
    static int HERO_FAINT = 0xFF8E9A90;
    static int HERO_OK_SOFT = 0x2E6FD08A;
    static int ON_HERO_OK = 0xFFCFEFD6;
    /** 按压波纹颜色（浅色主题下用深色波纹，否则看不见）。 */
    static int RIPPLE_TINT = 0x38FFFFFF;
    /** 当前是否深色主题。 */
    static boolean dark = true;

    static final int BTN_FILLED = 0;
    static final int BTN_TONAL = 1;
    static final int BTN_OUTLINED = 2;
    static final int BTN_TEXT = 3;
    static final int BTN_DANGER = 4;

    // 间距、圆角、字号：页面只能引用这些 token，不再写裸数字。
    static final int S4 = 4;
    static final int S8 = 8;
    static final int S12 = 12;
    static final int S16 = 16;
    static final int S20 = 20;
    static final int S24 = 24;
    static final int S32 = 32;
    static final int S40 = 40;
    static final int R8 = 8;
    static final int R12 = 12;
    static final int R16 = 16;
    static final int R18 = 18;
    static final int R20 = 20;
    static final int R24 = 24;
    static final int R_PILL = 999;
    static final float FS_DISPLAY = 28f;
    static final float FS_H1 = 22f;
    static final float FS_H2 = 18f;
    static final float FS_BODY = 15f;
    static final float FS_BODY_S = 13f;
    static final float FS_CAPTION = 11.5f;
    static final float FS_BUTTON = 14f;

    interface OnNav { void onNav(String id); }
    interface OnToggle { void onToggle(boolean checked); }

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    /** 取颜色 RGB 并套一个 alpha，用于状态胶囊/浅色底；不要在页面里手写掩码。 */
    static int tint(int color, int alpha) {
        return (color & 0x00FFFFFF) | ((alpha & 0xFF) << 24);
    }

    static GradientDrawable round(Context c, int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(c, radiusDp));
        d.setColor(color);
        if (strokeDp > 0) d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    static GradientDrawable pill(Context c, int color, int strokeColor) {
        return round(c, color, 999, strokeColor, strokeColor == 0 ? 0 : 1f);
    }

    static GradientDrawable circle(Context c, int color, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        if (strokeColor != 0) d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    static Drawable ripple(Drawable content) {
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE_TINT), content, null);
    }

    static void press(View v, Drawable bg) {
        v.setBackground(ripple(bg));
        v.setClickable(true);
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif",
                bold ? Typeface.NORMAL : Typeface.NORMAL));
        t.setIncludeFontPadding(false);
        t.setLineSpacing(dp(c, 2), 1f);
        return t;
    }

    static TextView title(Context c, CharSequence s, float sp, int color) {
        TextView t = text(c, s, sp, color, true);
        t.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        return t;
    }

    static TextView centered(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = text(c, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }

    static ImageView icon(Context c, int res, int sizeDp, int tint) {
        ImageView iv = new ImageView(c);
        iv.setImageResource(res);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setColorFilter(tint);
        iv.setLayoutParams(new FrameLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp), Gravity.CENTER));
        return iv;
    }

    static FrameLayout iconButton(Context c, int res, int tint, float sizeDp, View.OnClickListener click) {
        FrameLayout f = new FrameLayout(c);
        f.setLayoutParams(new LinearLayout.LayoutParams(dp(c, sizeDp), dp(c, sizeDp)));
        f.addView(icon(c, res, Math.round(sizeDp * 0.5f), tint));
        press(f, circle(c, 0x00000000, 0));
        f.setOnClickListener(click);
        return f;
    }

    /** Material 3 按钮：filled / tonal / outlined / text / danger。 */
    static LinearLayout button(Context c, int resOrZero, CharSequence label, int kind, View.OnClickListener click) {
        int bg, fg;
        if (kind == BTN_FILLED) { bg = PRIMARY; fg = ON_PRIMARY; }
        else if (kind == BTN_TONAL) { bg = SECONDARY_CONTAINER; fg = ON_SECONDARY_CONTAINER; }
        else if (kind == BTN_OUTLINED) { bg = Color.TRANSPARENT; fg = PRIMARY; }
        else if (kind == BTN_DANGER) { bg = ERROR_CONTAINER; fg = ON_ERROR_CONTAINER; }
        else { bg = Color.TRANSPARENT; fg = PRIMARY; }
        LinearLayout b = new LinearLayout(c);
        b.setOrientation(LinearLayout.HORIZONTAL);
        b.setGravity(Gravity.CENTER);
        if (resOrZero != 0) {
            ImageView iv = icon(c, resOrZero, 18, fg);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(c, 18), dp(c, 18));
            ilp.rightMargin = dp(c, S8);
            b.addView(iv, ilp);
        }
        TextView tv = text(c, label, FS_BUTTON, fg, true);
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        b.addView(tv);
        if (kind == BTN_OUTLINED) press(b, round(c, Color.TRANSPARENT, R_PILL, CONTROL_BORDER, 1.2f));
        else press(b, round(c, bg, R_PILL, 0, 0));
        b.setPadding(dp(c, S16), 0, dp(c, S16), 0);
        b.setMinimumHeight(dp(c, 44));
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 44)));
        b.setOnClickListener(click);
        return b;
    }

    /** 把按钮压紧（窄屏三列并排时避免文字被省略成「硬件…」）。 */
    static LinearLayout compact(LinearLayout b) {
        Context c = b.getContext();
        b.setPadding(dp(c, 8), 0, dp(c, 8), 0);
        for (int i = 0; i < b.getChildCount(); i++) {
            View ch = b.getChildAt(i);
            if (ch instanceof ImageView) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(c, 16), dp(c, 16));
                lp.rightMargin = dp(c, 4);
                ch.setLayoutParams(lp);
            } else if (ch instanceof TextView) {
                ((TextView) ch).setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f);
            }
        }
        return b;
    }

    static TextView textButton(Context c, CharSequence label, View.OnClickListener click) {
        TextView b = centered(c, label, FS_BUTTON, PRIMARY, true);
        press(b, round(c, Color.TRANSPARENT, R_PILL, 0, 0));
        b.setPadding(dp(c, S16), 0, dp(c, S16), 0);
        b.setMinHeight(dp(c, 40));
        b.setOnClickListener(click);
        return b;
    }

    /** M3 card：R20、16 内边距、1px 可见描边。 */
    static LinearLayout card(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(c, SURFACE, R18, 0, 0));
        l.setPadding(dp(c, S16), dp(c, S16), dp(c, S16), dp(c, S16));
        return l;
    }

    static LinearLayout cardHigh(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setBackground(round(c, SURFACE_2, R16, DIVIDER, 1f));
        l.setPadding(dp(c, S16), dp(c, S12), dp(c, S16), dp(c, S12));
        return l;
    }

    static LinearLayout cardClickable(Context c, View.OnClickListener click) {
        LinearLayout l = card(c);
        press(l, round(c, SURFACE, R18, 0, 0));
        l.setOnClickListener(click);
        return l;
    }

    /** 卡片内部的小标签（12sp 主色，不是章节标题）。 */
    static TextView sectionLabel(Context c, CharSequence s) {
        TextView t = text(c, s, 12, PRIMARY, true);
        t.setLetterSpacing(0.04f);
        return t;
    }

    /** 章节标题：15sp；章节之间的唯一标题样式（对齐 参考 的分区小标题，不抢页面主标题）。 */
    static TextView sectionHeader(Context c, CharSequence s) {
        return title(c, s, 15f, TEXT);
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(DIVIDER);
        v.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1)));
        return v;
    }

    /** 列表行之间的 1dp 分割线：左右 16 内缩；行自身有内边距，不再加垂直外边距。 */
    static View listDivider(Context c) {
        View v = divider(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.leftMargin = dp(c, S16);
        lp.rightMargin = dp(c, S16);
        v.setLayoutParams(lp);
        return v;
    }

    /** 章节之间的 1dp 分割线：上下 24，不内缩。 */
    static View sectionDivider(Context c) {
        View v = divider(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.topMargin = dp(c, S24);
        lp.bottomMargin = dp(c, S24);
        v.setLayoutParams(lp);
        return v;
    }

    /** 卡片内部的分割线：左右 16 内缩，垂直间距交给行内边距。 */
    static View cardDivider(Context c) {
        View v = divider(c);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(c, 1));
        lp.leftMargin = dp(c, S16);
        lp.rightMargin = dp(c, S16);
        v.setLayoutParams(lp);
        return v;
    }

    static View hspace(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c, dp), 1));
        return v;
    }

    static View vspace(Context c, int dp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, dp)));
        return v;
    }

    static LinearLayout row(Context c) {
        LinearLayout r = new LinearLayout(c);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        return r;
    }

    /** 页面内容容器：水平 16、顶部 8、底部 24；底部安全区由 Insets 再叠加。 */
    static LinearLayout pageContent(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(c, S16), dp(c, S8), dp(c, S16), dp(c, S24));
        return l;
    }

    /** 页面顶部栏：返回 + 标题/副标题 + 右侧操作。 */
    static LinearLayout topBar(Context c, String title, String subtitle, boolean back, View.OnClickListener backClick) {
        LinearLayout bar = row(c);
        bar.setPadding(dp(c, S8), dp(c, S8), dp(c, S8), dp(c, S8));
        if (back) bar.addView(iconButton(c, R.drawable.ic_back, TEXT, 44, backClick));
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = title(c, title, FS_H2, TEXT);
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tv);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, FS_CAPTION, FAINT, false);
            sub.setSingleLine(true);
            sub.setEllipsize(android.text.TextUtils.TruncateAt.END);
            sub.setPadding(0, dp(c, 3), 0, 0);
            col.addView(sub);
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = back ? dp(c, S4) : dp(c, S8);
        bar.addView(col, clp);
        return bar;
    }

    static LinearLayout listRow(Context c, int iconRes, String title, String subtitle, String trailing,
                                boolean chevron, View.OnClickListener click) {
        LinearLayout r = row(c);
        r.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        r.setPadding(dp(c, S16), dp(c, S12), dp(c, S16), dp(c, S12));
        r.setMinimumHeight(dp(c, 56));
        if (iconRes != 0) {
            FrameLayout ib = new FrameLayout(c);
            ib.setBackground(circle(c, PRIMARY_CONTAINER, 0));
            ib.addView(icon(c, iconRes, 20, ON_PRIMARY_CONTAINER));
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(c, 36), dp(c, 36));
            ilp.rightMargin = dp(c, S12);
            r.addView(ib, ilp);
        }
        LinearLayout col = new LinearLayout(c);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tv = text(c, title, FS_BODY, TEXT, true);
        col.addView(tv);
        if (subtitle != null && !subtitle.isEmpty()) {
            TextView sub = text(c, subtitle, 12.5f, FAINT, false);
            sub.setPadding(0, dp(c, 3), 0, 0);
            col.addView(sub);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        if (trailing != null && !trailing.isEmpty()) {
            TextView t = text(c, trailing, FS_BODY_S, MUTED, false);
            t.setPadding(dp(c, S8), 0, dp(c, S4), 0);
            r.addView(t);
        }
        if (chevron) r.addView(icon(c, R.drawable.ic_chevron, 18, FAINT));
        if (click != null) {
            press(r, round(c, Color.TRANSPARENT, R12, 0, 0));
            r.setOnClickListener(click);
        }
        return r;
    }

    static TextView chip(Context c, CharSequence label, boolean selected, View.OnClickListener click) {
        TextView t = centered(c, label, FS_BODY_S, selected ? ON_PRIMARY_CONTAINER : MUTED, selected);
        if (selected) t.setBackground(ripple(round(c, PRIMARY_CONTAINER, R_PILL, 0, 0)));
        else t.setBackground(ripple(round(c, Color.TRANSPARENT, R_PILL, CONTROL_BORDER, 1f)));
        // 分段控件一行四枚时，1080p / 60 fps 很容易被折成两行；统一单行并收窄内边距。
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(dp(c, S8), 0, dp(c, S8), 0);
        t.setMinHeight(dp(c, 34));
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 34)));
        t.setOnClickListener(click);
        return t;
    }

    static EditText textField(Context c, String hint, boolean multiline) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(FAINT);
        e.setTextColor(TEXT);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, FS_BODY);
        e.setSingleLine(!multiline);
        e.setInputType(multiline
                ? (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE)
                : (InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS));
        e.setBackground(round(c, SURFACE_2, R12, CONTROL_BORDER, 1f));
        e.setPadding(dp(c, S16), dp(c, S12), dp(c, S16), dp(c, S12));
        return e;
    }

    /** 自定义 M3 圆角开关。 */
    static final class SwitchView extends View {
        private boolean checked;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private OnToggle listener;

        SwitchView(Context c, boolean checked, OnToggle l) {
            super(c);
            this.checked = checked;
            this.listener = l;
            setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 52), Ui.dp(c, 32)));
            setClickable(true);
            setOnClickListener(new OnClickListener() {
                @Override public void onClick(View v) {
                    SwitchView.this.checked = !SwitchView.this.checked;
                    invalidate();
                    if (listener != null) listener.onToggle(SwitchView.this.checked);
                }
            });
        }
        boolean isChecked() { return checked; }
        void setChecked(boolean v) { if (checked != v) { checked = v; invalidate(); } }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight(), cy = h / 2f;
            float tw = w, th = Ui.dp(getContext(), 32);
            p.setColor(checked ? PRIMARY : SURFACE_3);
            canvas.drawRoundRect(new RectF(0, cy - th / 2f, tw, cy + th / 2f), th / 2f, th / 2f, p);
            if (!checked) {
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(Ui.dp(getContext(), 1.5f));
                p.setColor(CONTROL_BORDER);
                canvas.drawRoundRect(new RectF(Ui.dp(getContext(), 1), cy - th / 2f + 1, tw - Ui.dp(getContext(), 1), cy + th / 2f - 1), th / 2f, th / 2f, p);
                p.setStyle(Paint.Style.FILL);
            }
            float r = Ui.dp(getContext(), checked ? 12 : 8);
            float cx = checked ? w - Ui.dp(getContext(), 16) : Ui.dp(getContext(), 16);
            p.setColor(checked ? ON_PRIMARY : MUTED);
            canvas.drawCircle(cx, cy, r, p);
        }
    }

    /** M3 线性进度条（6dp）。 */
    static final class Meter extends View {
        private float pct;
        private int color = PRIMARY;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        Meter(Context c) {
            super(c);
            setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(c, 6)));
        }
        void set(float pct, int color) {
            this.pct = Math.max(0f, Math.min(100f, pct));
            this.color = color;
            invalidate();
        }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float h = getHeight();
            float r = h / 2f;
            Path track = new Path();
            track.addRoundRect(new RectF(0, 0, getWidth(), h), r, r, Path.Direction.CW);
            canvas.save();
            canvas.clipPath(track);
            p.setColor(SURFACE_3);
            canvas.drawRect(0, 0, getWidth(), h, p);
            if (pct > 0) {
                p.setColor(color);
                canvas.drawRect(0, 0, getWidth() * pct / 100f, h, p);
            }
            canvas.restore();
        }
    }

    /**
     * 底栏（对齐 参考：白底、顶部 1px 分隔线、图标 24 + 标签 10.5、选中只换主色不加胶囊）。
     *
     * <p>底栏本身高度固定 56dp，导航栏安全区由外部容器以 padding 承担，
     * 外部容器背景与底栏同色，所以手势条区域属于底栏，而不是一条空白带。</p>
     */
    static LinearLayout bottomNav(Context c, String[] ids, String[] labels, int[] icons, String selected, final OnNav nav) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER);
        bar.setBackgroundColor(SURFACE);
        bar.setMinimumHeight(dp(c, 56));
        for (int i = 0; i < ids.length; i++) {
            final String id = ids[i];
            boolean on = id.equals(selected);
            LinearLayout item = new LinearLayout(c);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);
            FrameLayout ind = new FrameLayout(c);
            ind.addView(icon(c, icons[i], 24, on ? PRIMARY : FAINT));
            item.addView(ind, new LinearLayout.LayoutParams(dp(c, 48), dp(c, 26)));
            TextView lab = centered(c, labels[i], 10.5f, on ? PRIMARY : FAINT, on);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            llp.topMargin = dp(c, 3);
            item.addView(lab, llp);
            press(item, round(c, Color.TRANSPARENT, R16, 0, 0));
            item.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { nav.onNav(id); }
            });
            bar.addView(item, new LinearLayout.LayoutParams(0, dp(c, 56), 1f));
        }
        return bar;
    }

    /** 自定义 M3 圆角对话框（避免系统灰色方框）。 */
    static Dialog dialog(Context c, String title, String body, String positive, String negative,
                         final Runnable onPositive) {
        final Dialog d = new Dialog(c);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = new LinearLayout(c);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(round(c, SURFACE_3, R24, 0, 0));
        root.setPadding(dp(c, S24), dp(c, S24), dp(c, S24), dp(c, S16));
        if (title != null && !title.isEmpty()) root.addView(title(c, title, 20, TEXT));
        if (body != null && !body.isEmpty()) {
            TextView b = text(c, body, FS_BODY, MUTED, false);
            b.setPadding(0, dp(c, S12), 0, dp(c, S8));
            root.addView(b);
        }
        LinearLayout actions = row(c);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(c, S12), 0, 0);
        if (negative != null && !negative.isEmpty()) {
            actions.addView(textButton(c, negative, new View.OnClickListener() {
                @Override public void onClick(View v) { d.dismiss(); }
            }));
        }
        if (positive != null && !positive.isEmpty()) {
            TextView ok = centered(c, positive, FS_BUTTON, ON_PRIMARY, true);
            ok.setPadding(dp(c, S20), 0, dp(c, S20), 0);
            ok.setMinHeight(dp(c, 44));
            press(ok, round(c, PRIMARY, R_PILL, 0, 0));
            ok.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    d.dismiss();
                    if (onPositive != null) onPositive.run();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(c, 44));
            lp.leftMargin = dp(c, S8);
            actions.addView(ok, lp);
        }
        root.addView(actions);
        d.setContentView(root);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(Math.min(dp(c, 340), c.getResources().getDisplayMetrics().widthPixels - dp(c, 40)),
                    ViewGroup.LayoutParams.WRAP_CONTENT);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.55f;
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setAttributes(lp);
        }
        return d;
    }

    static void confirm(Context c, String title, String body, String positive, Runnable ok) {
        dialog(c, title, body, positive, I18n.t(c, "取消"), ok).show();
    }

    /** 复制文本到手机剪贴板并提示。 */
    static void copy(Context c, String label, String text) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(ClipData.newPlainText(label == null ? "text" : label, text == null ? "" : text));
            Toast.makeText(c, I18n.t(c, "已复制"), Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(c, String.valueOf(e.getMessage()), Toast.LENGTH_SHORT).show();
        }
    }

    /** 只读值块（Windows 本机路径等不可编辑信息）。 */
    static TextView readOnly(Context c, CharSequence value) {
        TextView t = text(c, value, 12.5f, MONO_COLOR, false);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextIsSelectable(true);
        t.setBackground(round(c, SURFACE_2, R12, DIVIDER, 1f));
        t.setPadding(dp(c, S16), dp(c, S12), dp(c, S16), dp(c, S12));
        return t;
    }

    /** 底部安全区占位标签：真实高度，滚到底把最后一项抬到系统栏上方，滚动中途又不遮内容。 */
    static final String BOTTOM_SPACER_TAG = "ail_bottom_spacer";

    static ScrollView scroll(Context c, LinearLayout content) {
        ScrollView s = new ScrollView(c);
        s.setFillViewport(true);
        s.setVerticalScrollBarEnabled(false);
        s.setClipToPadding(false);
        // 让滚动容器自身先拿焦点：避免页面首次打开时焦点落到内容里的 EditText，导致 ScrollView 自动滚到输入框位置。
        s.setFocusable(true);
        s.setFocusableInTouchMode(true);
        // 页面内容外面再包一层：末尾挂一个可调高度的安全区占位。ScrollView 的 padding 在
        // clipToPadding=false 时不会限制滚动范围（内容仍能滚到系统栏下面），只有真实子视图高度才行。
        LinearLayout wrap = new LinearLayout(c);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(content, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        View spacer = new View(c);
        spacer.setTag(BOTTOM_SPACER_TAG);
        wrap.addView(spacer, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0));
        s.addView(wrap, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return s;
    }
}



