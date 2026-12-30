package chinggu.pcremote;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.TextView;

/** 原生界面用的颜色、尺寸和常用控件工厂（不依赖 AndroidX / 资源布局）。 */
final class Ui {
    static final int BG = 0xFF0B0C0F;
    static final int SURFACE = 0xFF14161B;
    static final int SURFACE_2 = 0xFF1B1E26;
    static final int SURFACE_3 = 0xFF22252D;
    static final int STROKE = 0xFF2A2E38;
    static final int TEXT = 0xFFE7E9EE;
    static final int MUTED = 0xFF8A93A6;
    static final int FAINT = 0xFF5E6576;
    static final int ACCENT = 0xFF46C98B;
    static final int ACCENT_PRESSED = 0xFF3BB47B;
    static final int ON_ACCENT = 0xFF06130D;
    static final int DANGER = 0xFFF2555A;
    static final int BLUE = 0xFF4C8DF6;

    private Ui() {}

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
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
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(c, 999));
        d.setColor(color);
        if (strokeColor != 0) d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    static GradientDrawable circle(Context c, int color, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        if (strokeColor != 0) d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setIncludeFontPadding(false);
        return t;
    }

    static TextView centered(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = text(c, s, sp, color, bold);
        t.setGravity(Gravity.CENTER);
        return t;
    }
}
