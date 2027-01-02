package chinggu.pcremote;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.ImageView;

/**
 * UU 远程 4.52.0 {@code ToolbarFloatingButton} 的移植：
 * 40dp 悬浮球，可拖拽；松手后按最近的一条边贴边（400ms 减速动画）；静置 2.5s 自动变淡。
 */
final class FloatingBallView extends ImageView {
    interface OnTap { void onTap(); }

    private final int sizePx;
    private final int slop;
    private OnTap onTap;
    private float downRawX, downRawY, startX, startY;
    private boolean dragging, moved;
    private Runnable fade = new Runnable() {
        @Override public void run() { animate().alpha(0.35f).setDuration(250).start(); }
    };

    FloatingBallView(Context c) {
        super(c);
        setImageResource(R.drawable.uu_float_ball);
        setScaleType(ScaleType.FIT_CENTER);
        setAlpha(0.92f);
        sizePx = Ui.dp(c, 40);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClickable(true);
        setContentDescription(I18n.t(c, "操作"));
    }

    void setOnTap(OnTap t) { onTap = t; }

    @Override protected void onMeasure(int wSpec, int hSpec) {
        setMeasuredDimension(sizePx, sizePx);
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        post(new Runnable() {
            @Override public void run() { placeInitial(); }
        });
    }

    void placeInitial() {
        ViewGroup p = (ViewGroup) getParent();
        if (p == null || p.getWidth() == 0) return;
        float margin = Ui.dp(getContext(), 6);
        setX(p.getWidth() - sizePx - margin);
        setY(p.getHeight() * 0.46f);
        scheduleFade();
    }

    private void scheduleFade() {
        removeCallbacks(fade);
        if (isShown()) postDelayed(fade, 2500);
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(fade);
        super.onDetachedFromWindow();
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                animate().cancel();
                setAlpha(1f);
                removeCallbacks(fade);
                downRawX = ev.getRawX();
                downRawY = ev.getRawY();
                startX = getX();
                startY = getY();
                dragging = false;
                moved = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = ev.getRawX() - downRawX;
                float dy = ev.getRawY() - downRawY;
                if (!dragging && Math.hypot(dx, dy) > slop) dragging = true;
                if (dragging) {
                    ViewGroup p = (ViewGroup) getParent();
                    if (p == null) return true;
                    float nx = startX + dx;
                    float ny = startY + dy;
                    float maxX = Math.max(0, p.getWidth() - sizePx);
                    float maxY = Math.max(0, p.getHeight() - sizePx);
                    nx = Math.max(0, Math.min(maxX, nx));
                    ny = Math.max(0, Math.min(maxY, ny));
                    if (Math.abs(nx - getX()) > 1f || Math.abs(ny - getY()) > 1f) moved = true;
                    setX(nx);
                    setY(ny);
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (dragging) {
                    if (moved) {
                        snapToEdge();
                    } else {
                        scheduleFade();
                    }
                } else if (action == MotionEvent.ACTION_UP) {
                    performClick();
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    scheduleFade();
                }
                dragging = false;
                return true;
        }
        return super.onTouchEvent(ev);
    }

    @Override public boolean performClick() {
        super.performClick();
        if (onTap != null) onTap.onTap();
        return true;
    }

    /** UU：比较到四条边的距离，取最近的边，400ms 动画贴边。 */
    private void snapToEdge() {
        ViewGroup p = (ViewGroup) getParent();
        if (p == null) return;
        float margin = Ui.dp(getContext(), 6);
        float left = getX();
        float top = getY();
        float right = p.getWidth() - sizePx - left;
        float bottom = p.getHeight() - sizePx - top;
        float min = Math.min(Math.min(left, right), Math.min(top, bottom));
        final float tx, ty;
        if (min == left) { tx = margin; ty = top; }
        else if (min == right) { tx = p.getWidth() - sizePx - margin; ty = top; }
        else if (min == top) { tx = left; ty = margin; }
        else { tx = left; ty = p.getHeight() - sizePx - margin; }
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(400);
        a.setInterpolator(new DecelerateInterpolator());
        final float sx = getX(), sy = getY();
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator v) {
                float f = (Float) v.getAnimatedValue();
                setX(sx + (tx - sx) * f);
                setY(sy + (ty - sy) * f);
            }
        });
        a.start();
        scheduleFade();
    }
}
