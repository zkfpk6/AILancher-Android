package chinggu.pcremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * UU 远程 4.52.0 鼠标指针模式下的 PointerMouseController 移植（layout/dj.xml）：
 *  - 底部居中「左键 / 右键」两个圆形鼠标键（bottomMargin 80dp，间距 20dp）；
 *  - 右下方 24×100dp 竖向滚轮条（bottomMargin 200dp，rightMargin 20dp），拖动产生滚轮；
 *  - 滚轮条左侧 10dp 处为中键（垂直居中，只发中键不移动光标）；
 *  - 所有按键都作用于当前本地光标热点位置，不重新定位。
 */
final class UuPointerPanel extends View {
    interface Host {
        void pointerButton(int button, boolean down);
        void pointerWheel(int dy);
        void pointerChanged();
        void pointerInvalidate();
    }

    private static final int MODE_NONE = 0;
    private static final int MODE_LEFT = 1;
    private static final int MODE_RIGHT = 2;
    private static final int MODE_MIDDLE = 3;
    private static final int MODE_ROLLER = 4;

    private final Host host;
    private final float d;
    private final Drawable leftIcn, rightIcn, middleIcn;
    private final Paint rollerBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rollerKnob = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rollerThumb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int slop;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private int mode = MODE_NONE;
    private boolean pressedLeft, pressedRight, pressedMiddle;
    private float downY, lastEmitY;
    private float knobY;
    private int activePointerId = -1;

    UuPointerPanel(Context c, Host h) {
        super(c);
        host = h;
        d = c.getResources().getDisplayMetrics().density;
        leftIcn = c.getResources().getDrawable(R.drawable.uu_mouse_left, null);
        rightIcn = c.getResources().getDrawable(R.drawable.uu_mouse_right, null);
        middleIcn = c.getResources().getDrawable(R.drawable.uu_mouse_middle, null);
        rollerBg.setColor(RemoteTheme.VM_BG);
        rollerKnob.setColor(RemoteTheme.UU_WHITE);
        rollerThumb.setColor(RemoteTheme.VM_TEXT);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClickable(true);
    }

    private float btnSize() { return 48f * d; }
    private float btnGap() { return 20f * d; }
    private float bottomMargin() { return 80f * d; }

    private float leftBtnLeft(int w) { return (w - (btnSize() * 2 + btnGap())) / 2f; }
    private float leftBtnTop(int h) { return h - bottomMargin() - btnSize(); }
    private float rightBtnLeft(int w) { return leftBtnLeft(w) + btnSize() + btnGap(); }

    private float rollerW() { return 24f * d; }
    private float rollerH() { return 100f * d; }
    private float rollerLeft(int w) { return w - 20f * d - rollerW(); }
    private float rollerTop(int h) { return h - 200f * d - rollerH(); }

    private float middleSize() { return 44f * d; }
    private float middleLeft(int w) { return rollerLeft(w) - 10f * d - middleSize(); }
    private float middleTop(int h) { return rollerTop(h) + (rollerH() - middleSize()) / 2f; }

    private boolean inRect(float x, float y, float l, float t, float w, float h, float pad) {
        return x >= l - pad && x <= l + w + pad && y >= t - pad && y <= t + h + pad;
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        draw(canvas, leftIcn, leftBtnLeft(w), leftBtnTop(h), btnSize(), pressedLeft ? 0.62f : 1f);
        draw(canvas, rightIcn, rightBtnLeft(w), leftBtnTop(h), btnSize(), pressedRight ? 0.62f : 1f);
        draw(canvas, middleIcn, middleLeft(w), middleTop(h), middleSize(), pressedMiddle ? 0.62f : 1f);
        float rl = rollerLeft(w), rt = rollerTop(h), rw = rollerW(), rh = rollerH();
        canvas.drawRoundRect(rl, rt, rl + rw, rt + rh, rw / 2f, rw / 2f, rollerBg);
        float track = rh - rw;
        float cy = rt + rw / 2f + knobY * track;
        canvas.drawRoundRect(rl + rw * 0.25f, rt + rw * 0.6f, rl + rw * 0.75f, rt + rh - rw * 0.6f,
                rw / 4f, rw / 4f, rollerThumb);
        canvas.drawCircle(rl + rw / 2f, cy, rw * 0.44f, rollerKnob);
    }

    private void draw(Canvas c, Drawable dr, float x, float y, float size, float alpha) {
        if (dr == null) return;
        dr.setAlpha(Math.round(255 * alpha));
        dr.setBounds(Math.round(x), Math.round(y), Math.round(x + size), Math.round(y + size));
        dr.draw(c);
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        int action = ev.getActionMasked();
        int w = getWidth(), h = getHeight();
        if (action == MotionEvent.ACTION_DOWN) {
            if (inRect(x, y, leftBtnLeft(w), leftBtnTop(h), btnSize(), btnSize(), 4 * d)) {
                mode = MODE_LEFT;
                activePointerId = ev.getPointerId(0);
                pressedLeft = true;
                host.pointerButton(1, true);
                haptic();
                invalidate();
                return true;
            }
            if (inRect(x, y, rightBtnLeft(w), leftBtnTop(h), btnSize(), btnSize(), 4 * d)) {
                mode = MODE_RIGHT;
                activePointerId = ev.getPointerId(0);
                pressedRight = true;
                host.pointerButton(2, true);
                haptic();
                invalidate();
                return true;
            }
            if (inRect(x, y, middleLeft(w), middleTop(h), middleSize(), middleSize(), 4 * d)) {
                mode = MODE_MIDDLE;
                activePointerId = ev.getPointerId(0);
                pressedMiddle = true;
                host.pointerButton(3, true);
                haptic();
                invalidate();
                return true;
            }
            if (inRect(x, y, rollerLeft(w), rollerTop(h), rollerW(), rollerH(), 8 * d)) {
                mode = MODE_ROLLER;
                activePointerId = ev.getPointerId(0);
                downY = lastEmitY = y;
                knobY = (y - rollerTop(h) - rollerW() / 2f) / Math.max(1f, rollerH() - rollerW());
                knobY = clamp(knobY, 0f, 1f);
                invalidate();
                return true;
            }
            return false;
        }

        int idx = ev.findPointerIndex(activePointerId);
        if (idx < 0) idx = 0;
        float py = ev.getY(idx);
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_NONE) return false;
                if (mode == MODE_ROLLER) {
                    float total = py - lastEmitY;
                    float step = Math.max(5f * d, 5f);
                    while (Math.abs(total) >= step) {
                        int sign = total > 0 ? -1 : 1; // 手指下滑 = 滚轮向上滚动
                        // 每 5px 位移约 2.2 倍像素量，按 1 格 120 发送。
                        int mag = Math.max(120, Math.round(Math.abs(total) * 2.2f / 120f) * 120);
                        host.pointerWheel(sign * mag);
                        lastEmitY += total > 0 ? step : -step;
                        total = py - lastEmitY;
                    }
                    knobY = clamp((py - rollerTop(h) - rollerW() / 2f)
                            / Math.max(1f, rollerH() - rollerW()), 0f, 1f);
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_NONE) return false;
                if (mode == MODE_LEFT && pressedLeft) host.pointerButton(1, false);
                if (mode == MODE_RIGHT && pressedRight) host.pointerButton(2, false);
                if (mode == MODE_MIDDLE && pressedMiddle) host.pointerButton(3, false);
                pressedLeft = pressedRight = pressedMiddle = false;
                mode = MODE_NONE;
                activePointerId = -1;
                invalidate();
                return true;
            default:
                return mode != MODE_NONE;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private void haptic() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != View.VISIBLE && mode != MODE_NONE) cancel();
    }

    private void cancel() {
        if (mode == MODE_LEFT && pressedLeft) host.pointerButton(1, false);
        if (mode == MODE_RIGHT && pressedRight) host.pointerButton(2, false);
        if (mode == MODE_MIDDLE && pressedMiddle) host.pointerButton(3, false);
        pressedLeft = pressedRight = pressedMiddle = false;
        mode = MODE_NONE;
        activePointerId = -1;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }
}
