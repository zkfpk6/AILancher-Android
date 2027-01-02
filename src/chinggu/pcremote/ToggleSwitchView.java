package chinggu.pcremote;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/**
 * 参考远程会话 {@code widget/GVSwitch} 的原生移植：
 * 32×20dp 圆角轨道、1dp 描边、12dp 白色圆点、3dp 边距；开=品牌蓝 #3A7BFC 描边 #275BD6。
 */
final class ToggleSwitchView extends View {
    interface OnChange { void onChanged(ToggleSwitchView v, boolean checked, boolean fromUser); }

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint borderPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint thumbPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private boolean checked;
    private float thumbPos;
    private OnChange listener;
    private ValueAnimator anim;

    ToggleSwitchView(Context c) {
        super(c);
        density = c.getResources().getDisplayMetrics().density;
        trackPaint.setStyle(Paint.Style.FILL);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(dp(1f));
        thumbPaint.setStyle(Paint.Style.FILL);
        thumbPaint.setColor(RemoteTheme.参考_WHITE);
        setClickable(true);
        setFocusable(true);
        paintState();
    }

    private float dp(float v) { return v * density; }

    void setCheckedSilent(boolean on) {
        checked = on;
        thumbPos = on ? 1f : 0f;
        if (anim != null) anim.cancel();
        paintState();
        invalidate();
    }

    boolean isChecked() { return checked; }

    void setOnChange(OnChange l) { listener = l; }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.2f);
    }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        int w = (int) dp(32f);
        int h = (int) dp(20f);
        setMeasuredDimension(resolveSize(w, wSpec), resolveSize(h, hSpec));
    }

    private void paintState() {
        trackPaint.setColor(checked ? RemoteTheme.参考_BLUE : RemoteTheme.参考_TRACK_OFF);
        borderPaint.setColor(checked ? RemoteTheme.参考_BLUE_DARK : RemoteTheme.参考_TRACK_OFF_BORDER);
    }

    private void animateTo(boolean on) {
        if (anim != null) anim.cancel();
        final float from = thumbPos;
        final float to = on ? 1f : 0f;
        anim = ValueAnimator.ofFloat(from, to);
        anim.setDuration(180);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                thumbPos = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    @Override public boolean performClick() {
        super.performClick();
        if (!isEnabled()) return false;
        checked = !checked;
        paintState();
        animateTo(checked);
        performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY);
        if (listener != null) listener.onChanged(this, checked, true);
        return true;
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        float radius = h / 2f;
        rect.set(0, 0, w, h);
        canvas.drawRoundRect(rect, radius, radius, trackPaint);
        float inset = dp(1f) / 2f;
        rect.set(inset, inset, w - inset, h - inset);
        float r2 = Math.max(0f, (h - dp(1f)) / 2f);
        canvas.drawRoundRect(rect, r2, r2, borderPaint);
        float thumb = dp(12f);
        float margin = dp(3f);
        float left = margin + thumbPos * (w - thumb - margin * 2f);
        float top = (h - thumb) / 2f;
        canvas.drawCircle(left + thumb / 2f, top + thumb / 2f, thumb / 2f, thumbPaint);
    }
}
