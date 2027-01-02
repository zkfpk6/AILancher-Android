package chinggu.pcremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

/**
 * 参考远程会话 鼠标指针模式浮层（layout/dj.xml + ScrollRollerView + ScrollBarTouchHandler 移植）。
 *
 *  - 底部居中两个 44dp 圆形鼠标键（bottom 80dp、间距 20dp，参考 左/右键资源）；
 *  - 右下 24×100dp 圆角滚轮条（#66444444、圆角 6dp、right 20dp、bottom 200dp），
 *    内部居中放 24×34dp 拨片（drawable/f9 = bx / pressed ry），拖动时拨片上下各最多移动 33dp；
 *  - 滚轮条左侧 10dp 的 44dp 中键（drawable/ep = rz / pressed k1），垂直居中于滚轮条；
 *  - 手指在拨片上移动每满 5px 按 参考 OkHttpMerged.dispatchWheelScroll 规则发送
 *    -round(deltaPx * 2.2)（50% 灵敏度），松手拨片回中；
 *  - 所有按键作用于当前本地光标位置，不重新定位。
 */
final class PointerMouseController extends View {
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
    private final GestureTuning tuning;
    private final float d;
    private final Drawable leftN, leftP, rightN, rightP, middleN, middleP, knobN, knobP;
    private final Paint rollerBg = new Paint(Paint.ANTI_ALIAS_FLAG);

    private int mode = MODE_NONE;
    private boolean pressedLeft, pressedRight, pressedMiddle;
    private int activePointerId = -1;
    private float downRawY, lastEmitRawY, knobOffset;

    PointerMouseController(Context c, Host h) {
        super(c);
        host = h;
        tuning = new GestureTuning(c);
        d = c.getResources().getDisplayMetrics().density;
        leftN = c.getResources().getDrawable(R.drawable.rem_ptr_left, null);
        leftP = c.getResources().getDrawable(R.drawable.rem_ptr_left_pressed, null);
        rightN = c.getResources().getDrawable(R.drawable.rem_ptr_right, null);
        rightP = c.getResources().getDrawable(R.drawable.rem_ptr_right_pressed, null);
        middleN = c.getResources().getDrawable(R.drawable.rem_ptr_middle, null);
        middleP = c.getResources().getDrawable(R.drawable.rem_ptr_middle_pressed, null);
        knobN = c.getResources().getDrawable(R.drawable.rem_ptr_roller_knob, null);
        knobP = c.getResources().getDrawable(R.drawable.rem_ptr_roller_knob_pressed, null);
        rollerBg.setColor(Color.argb(0x66, 0x44, 0x44, 0x44));
        setClickable(true);
    }

    private float btnSize() { return 44f * d; }
    private float btnGap() { return 20f * d; }
    private float bottomMargin() { return 80f * d; }

    private float leftBtnLeft(int w) { return (w - (btnSize() * 2 + btnGap())) / 2f; }
    private float leftBtnTop(int h) { return h - bottomMargin() - btnSize(); }
    private float rightBtnLeft(int w) { return leftBtnLeft(w) + btnSize() + btnGap(); }

    private float rollerW() { return 24f * d; }
    private float rollerH() { return 100f * d; }
    private float knobW() { return 24f * d; }
    private float knobH() { return 34f * d; }
    private float rollerLeft(int w) { return w - 20f * d - rollerW(); }
    private float rollerTop(int h) { return h - 200f * d - rollerH(); }
    private float knobRestTop(int h) { return rollerTop(h) + (rollerH() - knobH()) / 2f; }
    private float knobMaxTravel() { return (rollerH() - knobH()) / 2f; }

    private float middleSize() { return 44f * d; }
    private float middleLeft(int w) { return rollerLeft(w) - 10f * d - middleSize(); }
    private float middleTop(int h) { return rollerTop(h) + (rollerH() - middleSize()) / 2f; }

    private boolean inRect(float x, float y, float l, float t, float w, float h) {
        return x >= l && x <= l + w && y >= t && y <= t + h;
    }

    @Override protected void onDraw(Canvas canvas) {
        int w = getWidth(), h = getHeight();
        if (w == 0 || h == 0) return;
        draw(canvas, pressedLeft ? leftP : leftN, leftBtnLeft(w), leftBtnTop(h), btnSize(), btnSize());
        draw(canvas, pressedRight ? rightP : rightN, rightBtnLeft(w), leftBtnTop(h), btnSize(), btnSize());
        draw(canvas, pressedMiddle ? middleP : middleN, middleLeft(w), middleTop(h), 44f * d, 44f * d);

        float rl = rollerLeft(w), rt = rollerTop(h);
        canvas.drawRoundRect(rl, rt, rl + rollerW(), rt + rollerH(),
                6f * d, 6f * d, rollerBg);
        float kt = knobRestTop(h) + knobOffset;
        draw(canvas, mode == MODE_ROLLER ? knobP : knobN, rl, kt, 24f * d, 34f * d);
    }

    private void draw(Canvas c, Drawable dr, float x, float y, float w, float h) {
        if (dr == null) return;
        dr.setAlpha(255);
        dr.setBounds(Math.round(x), Math.round(y), Math.round(x + w), Math.round(y + h));
        dr.draw(c);
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        float rawY = ev.getRawY();
        int action = ev.getActionMasked();
        int w = getWidth(), h = getHeight();

        if (action == MotionEvent.ACTION_DOWN) {
            if (inRect(x, y, leftBtnLeft(w), leftBtnTop(h), btnSize(), btnSize())) {
                mode = MODE_LEFT;
                activePointerId = ev.getPointerId(0);
                pressedLeft = true;
                host.pointerButton(1, true);
                haptic();
                invalidate();
                return true;
            }
            if (inRect(x, y, rightBtnLeft(w), leftBtnTop(h), btnSize(), btnSize())) {
                mode = MODE_RIGHT;
                activePointerId = ev.getPointerId(0);
                pressedRight = true;
                host.pointerButton(2, true);
                haptic();
                invalidate();
                return true;
            }
            if (inRect(x, y, middleLeft(w), middleTop(h), middleSize(), middleSize())) {
                mode = MODE_MIDDLE;
                activePointerId = ev.getPointerId(0);
                pressedMiddle = true;
                host.pointerButton(3, true);
                haptic();
                invalidate();
                return true;
            }
            // 参考 的触摸监听挂在 24×34dp 拨片 ImageView 上，而不是整条 24×100dp 容器。
            if (inRect(x, y, rollerLeft(w), knobRestTop(h) + knobOffset, knobW(), knobH())) {
                mode = MODE_ROLLER;
                activePointerId = ev.getPointerId(0);
                downRawY = rawY;
                lastEmitRawY = rawY;
                knobOffset = 0f;
                invalidate();
                return true;
            }
            return false;
        }

        int idx = ev.findPointerIndex(activePointerId);
        if (idx < 0) {
            cancel();
            return true;
        }
        switch (action) {
            case MotionEvent.ACTION_MOVE:
                if (mode == MODE_NONE) return false;
                if (mode == MODE_ROLLER) {
                    float delta = rawY - downRawY;
                    knobOffset = clamp(delta, -knobMaxTravel(), knobMaxTravel());
                    float emit = rawY - lastEmitRawY;
                    if (Math.abs(emit) >= 5f) {
                        lastEmitRawY = rawY;
                        // 参考: dispatchWheelScroll(0, (int) emit) → TwoFingersScroll(0, -scale(emit * 4, 50))
                        // GestureTuning.scaleBySensitivity(x, 50) = 0.55x → -round(emit * 2.2)
                        int dy = -Math.round(tuning.scaleBySensitivity(emit * 4f, 50));
                        if (dy != 0) host.pointerWheel(dy);
                    }
                    invalidate();
                }
                return true;
            case MotionEvent.ACTION_POINTER_UP: {
                int upId = ev.getPointerId(ev.getActionIndex());
                if (upId == activePointerId) release();
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                if (mode == MODE_NONE) return false;
                release();
                return true;
            default:
                return mode != MODE_NONE;
        }
    }

    private void release() {
        if (mode == MODE_LEFT && pressedLeft) host.pointerButton(1, false);
        if (mode == MODE_RIGHT && pressedRight) host.pointerButton(2, false);
        if (mode == MODE_MIDDLE && pressedMiddle) host.pointerButton(3, false);
        pressedLeft = pressedRight = pressedMiddle = false;
        mode = MODE_NONE;
        activePointerId = -1;
        knobOffset = 0f;
        invalidate();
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
        knobOffset = 0f;
        invalidate();
    }

    @Override protected void onDetachedFromWindow() {
        cancel();
        super.onDetachedFromWindow();
    }
}
