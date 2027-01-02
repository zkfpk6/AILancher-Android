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
 * 参考远程会话 虚拟鼠标浮层（重写版）。
 *
 * 严格按反编译 VirtualMousePanelController 的行为实现：
 *  - 36dp 鼠标球与 156×119dp 面板原位互斥，同一时刻只绘制一个；
 *  - 展开时面板左上角即远端绝对光标，拖动面板即绝对移动鼠标；
 *  - 左/右键先绝对定位再按键，抬起抬起；中键只发按键不重新定位；
 *  - 滚轮按下隐藏面板，在左上方显示 110dp 摇杆（外框 158dp，内边距 24dp），
 *    按住期间每 50ms 按纵向归一化速度发送 round(-v*120) 滚轮；
 *  - 关闭/鼠标图标只收起为球，不关闭虚拟鼠标功能。
 */
final class VirtualMousePanelController extends View {
    interface OnDismiss { void onDismiss(); }

    private static final int MODE_NONE = 0;
    private static final int MODE_THUMB_PENDING = 1;
    private static final int MODE_THUMB_DRAG = 2;
    private static final int MODE_PANEL_DRAG = 3;
    private static final int MODE_LEFT = 4;
    private static final int MODE_RIGHT = 5;
    private static final int MODE_MIDDLE = 6;
    private static final int MODE_WHEEL = 7;
    private static final int MODE_PALM = 8;
    private static final int MODE_CLOSE = 9;

    private final float d;
    private final Drawable ball, cursor, close, left, right, wheel, middle, palm, scrollBall, scrollBar;
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint rollerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int slop;
    private final ScreenSurfaceView remote;
    private OnDismiss onDismiss;

    private float thumbX, thumbY;
    private float panelX, panelY;
    private boolean expanded;
    private boolean placed;
    private int mode = MODE_NONE;
    private float downX, downY, startParamX, startParamY;
    private boolean moved;
    private boolean pressedLeft, pressedRight, pressedMiddle, pressedPalm, pressedClose;
    private boolean rollerActive;
    private float rollerOuterX, rollerOuterY;
    private float savedPanelX, savedPanelY;
    private float knobX, knobY; // 相对 110dp 摇杆左上角的圆心坐标
    private float scrollVy;

    private final Runnable scrollTick = new Runnable() {
        @Override public void run() {
            if (!rollerActive) return;
            if (Math.abs(scrollVy) > 0.02f) {
                int dy = Math.round(-scrollVy * 120f);
                if (dy != 0) remote.sendWheel(dy);
            }
            handler.postDelayed(this, 50);
        }
    };

    VirtualMousePanelController(Context c, ScreenSurfaceView r) {
        super(c);
        remote = r;
        d = c.getResources().getDisplayMetrics().density;
        ball = c.getResources().getDrawable(R.drawable.rem_mouse_ball, null);
        cursor = c.getResources().getDrawable(R.drawable.rem_mouse_cursor, null);
        close = c.getResources().getDrawable(R.drawable.rem_ic_close, null);
        left = c.getResources().getDrawable(R.drawable.rem_mouse_left, null);
        right = c.getResources().getDrawable(R.drawable.rem_mouse_right, null);
        wheel = c.getResources().getDrawable(R.drawable.rem_mouse_wheel, null);
        middle = c.getResources().getDrawable(R.drawable.rem_mouse_middle, null);
        palm = c.getResources().getDrawable(R.drawable.rem_mouse_palm, null);
        scrollBall = c.getResources().getDrawable(R.drawable.rem_scroll_ball, null);
        scrollBar = c.getResources().getDrawable(R.drawable.rem_scroll_bar, null);
        shadowPaint.setColor(RemoteTheme.参考_SHADOW);
        rollerPaint.setColor(RemoteTheme.VM_BG);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClickable(true);
    }

    void setOnDismiss(OnDismiss l) { onDismiss = l; }

    boolean isExpanded() { return expanded; }

    private int W() { return getWidth(); }
    private int H() { return getHeight(); }

    private float thumbPx() { return 36f * d; }
    private float panelW() { return 156f * d; }
    private float panelH() { return 119f * d; }
    private float rollerOuter() { return 158f * d; }
    private float barPx() { return 110f * d; }

    private float clamp(float v, float lo, float hi) {
        if (hi < lo) return lo;
        return Math.max(lo, Math.min(hi, v));
    }

    private void placeDefault() {
        if (W() <= 0 || H() <= 0) return;
        placed = true;
        boolean landscape = W() > H();
        // 参考：竖屏贴在左侧垂直居中；横屏贴右（右侧工具条内侧）。
        thumbX = landscape ? Math.max(0f, W() - thumbPx()) : 0f;
        thumbY = Math.max(0f, (H() - thumbPx()) / 2f);
    }

    void resetPosition() {
        placed = false;
        collapse(false);
        placeDefault();
        invalidate();
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (!placed) placeDefault();
        else {
            thumbX = clamp(thumbX, 0, Math.max(0, w - thumbPx()));
            thumbY = clamp(thumbY, 0, Math.max(0, h - thumbPx()));
            panelX = clamp(panelX, 0, Math.max(0, w - panelW()));
            panelY = clamp(panelY, 0, Math.max(0, h - panelH()));
            if (expanded) syncRemotePointer();
        }
    }

    private void expand() {
        float pw = panelW(), ph = panelH();
        panelX = clamp(thumbX, 0, Math.max(0, W() - pw));
        panelY = clamp(thumbY, 0, Math.max(0, H() - ph));
        expanded = true;
        rollerActive = false;
        syncRemotePointer();
        invalidate();
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
    }

    private void collapse(boolean haptic) {
        if (rollerActive) stopRoller(false);
        if (expanded) {
            thumbX = clamp(panelX, 0, Math.max(0, W() - thumbPx()));
            thumbY = clamp(panelY, 0, Math.max(0, H() - thumbPx()));
        }
        expanded = false;
        if (haptic) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
        invalidate();
    }

    private void setExpandedInternal(boolean on) {
        if (on) {
            if (!placed) placeDefault();
            expand();
        } else {
            collapse(false);
        }
    }

    /** 兼容旧调用：展开到当前球位置；收起回球位置。 */
    void setExpanded(boolean on) { setExpandedInternal(on); }

    private void syncRemotePointer() {
        remote.panelPointerAt(panelX, panelY, panelW(), panelH());
    }

    @Override protected void onDraw(Canvas canvas) {
        if (W() == 0 || H() == 0) return;
        if (rollerActive) {
            drawRoller(canvas);
            return;
        }
        if (expanded) {
            float x = panelX, y = panelY;
            canvas.drawRoundRect(x + 2 * d, y + 4 * d, x + panelW(), y + panelH(),
                    10 * d, 10 * d, shadowPaint);
            float cx = x + 12 * d, cy = y + 12 * d;
            canvas.drawCircle(cx, cy, 11 * d, shadowPaint);
            draw(canvas, cursor, x, y, 24, 24, 1f);
            draw(canvas, close, x + 132 * d, y, 24, 24, pressedClose ? 0.5f : 1f);
            draw(canvas, left, x + 24 * d, y, 55, 70, pressedLeft ? 0.62f : 1f);
            draw(canvas, right, x + 77 * d, y, 55, 70, pressedRight ? 0.62f : 1f);
            draw(canvas, wheel, x + 64 * d, y + 11 * d, 28, 36, 1f);
            draw(canvas, palm, x + 24 * d, y + 68 * d, 108, 51, pressedPalm ? 0.78f : 1f);
            draw(canvas, middle, x + 64 * d, y + 55 * d, 28, 28, pressedMiddle ? 0.62f : 1f);
        } else {
            draw(canvas, ball, thumbX, thumbY, 36, 36, 1f);
        }
    }

    private void drawRoller(Canvas canvas) {
        float ox = rollerOuterX, oy = rollerOuterY;
        float pad = 24 * d;
        float bx = ox + pad, by = oy + pad;
        float bs = barPx();
        canvas.drawRoundRect(bx, by, bx + bs, by + bs, bs / 2f, bs / 2f, rollerPaint);
        if (scrollBar != null) {
            scrollBar.setBounds(Math.round(ox), Math.round(oy),
                    Math.round(ox + rollerOuter()), Math.round(oy + rollerOuter()));
            scrollBar.draw(canvas);
        }
        float ks = 30 * d;
        float kLeft = bx + knobX - ks / 2f;
        float kTop = by + knobY - ks / 2f;
        if (scrollBall != null) {
            scrollBall.setBounds(Math.round(kLeft), Math.round(kTop),
                    Math.round(kLeft + ks), Math.round(kTop + ks));
            scrollBall.draw(canvas);
        } else {
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(RemoteTheme.VM_PANEL_FILL);
            canvas.drawCircle(bx + knobX, by + knobY, ks / 2f, p);
        }
    }

    private void draw(Canvas c, Drawable dr, float x, float y, float wDp, float hDp, float alpha) {
        if (dr == null) return;
        dr.setAlpha(Math.round(255 * alpha));
        dr.setBounds(Math.round(x), Math.round(y), Math.round(x + wDp * d), Math.round(y + hDp * d));
        dr.draw(c);
    }

    private boolean inThumb(float x, float y) {
        float ts = thumbPx();
        float slopPad = 8 * d;
        return x >= thumbX - slopPad && x <= thumbX + ts + slopPad
                && y >= thumbY - slopPad && y <= thumbY + ts + slopPad;
    }

    private boolean inPanelLeft(float x, float y) {
        return x >= panelX + 24 * d && x <= panelX + 79 * d
                && y >= panelY && y <= panelY + 70 * d;
    }

    private boolean inPanelRight(float x, float y) {
        return x >= panelX + 77 * d && x <= panelX + 132 * d
                && y >= panelY && y <= panelY + 70 * d;
    }

    private boolean inPanelWheel(float x, float y) {
        return x >= panelX + 64 * d && x <= panelX + 92 * d
                && y >= panelY + 11 * d && y <= panelY + 47 * d;
    }

    private boolean inPanelMiddle(float x, float y) {
        return x >= panelX + 64 * d && x <= panelX + 92 * d
                && y >= panelY + 55 * d && y <= panelY + 83 * d;
    }

    private boolean inPanelPalm(float x, float y) {
        return x >= panelX + 24 * d && x <= panelX + 132 * d
                && y >= panelY + 68 * d && y <= panelY + panelH();
    }

    private boolean inPanelHandle(float x, float y) {
        return x >= panelX && x <= panelX + 24 * d
                && y >= panelY && y <= panelY + 24 * d;
    }

    private boolean inPanelClose(float x, float y) {
        return x >= panelX + 132 * d && x <= panelX + panelW()
                && y >= panelY && y <= panelY + 24 * d;
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            if (rollerActive) {
                mode = MODE_WHEEL;
                moved = false;
                updateKnobFromTouch(x, y);
                return true;
            }
            if (!expanded) {
                if (!inThumb(x, y)) return false;
                mode = MODE_THUMB_PENDING;
                downX = x; downY = y;
                startParamX = thumbX; startParamY = thumbY;
                moved = false;
                return true;
            }
            if (!inPanel(x, y)) return false;
            downX = x; downY = y;
            moved = false;
            if (inPanelClose(x, y)) {
                mode = MODE_CLOSE;
                pressedClose = true;
                invalidate();
                return true;
            }
            if (inPanelHandle(x, y)) {
                mode = MODE_PANEL_DRAG;
                startParamX = panelX; startParamY = panelY;
                return true;
            }
            // 参考 布局子视图叠放顺序（后声明者先命中）：中键 > 掌托 > 滚轮 > 右键 > 左键。
            if (inPanelMiddle(x, y)) {
                mode = MODE_MIDDLE;
                pressedMiddle = true;
                // 参考 中键内部编码 4；本机服务端协议：1 左 / 2 右 / 3 中。
                remote.sendButtonAtCursor(3, true);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                invalidate();
                return true;
            }
            if (inPanelPalm(x, y)) {
                mode = MODE_PALM;
                pressedPalm = true;
                invalidate();
                return true;
            }
            if (inPanelWheel(x, y)) {
                startRoller();
                return true;
            }
            if (inPanelRight(x, y)) {
                mode = MODE_RIGHT;
                pressedRight = true;
                syncRemotePointer();
                remote.sendButtonAtCursor(2, true);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                invalidate();
                return true;
            }
            if (inPanelLeft(x, y)) {
                mode = MODE_LEFT;
                pressedLeft = true;
                syncRemotePointer();
                remote.sendButtonAtCursor(1, true);
                performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP);
                invalidate();
                return true;
            }
            mode = MODE_PANEL_DRAG;
            startParamX = panelX; startParamY = panelY;
            return true;
        }

        switch (action) {
            case MotionEvent.ACTION_MOVE: {
                if (mode == MODE_NONE) return false;
                if (mode == MODE_WHEEL) {
                    updateKnobFromTouch(x, y);
                    return true;
                }
                if (!moved && Math.hypot(x - downX, y - downY) > slop) moved = true;
                if (mode == MODE_THUMB_PENDING && moved) mode = MODE_THUMB_DRAG;
                if (mode == MODE_THUMB_DRAG) {
                    thumbX = clamp(startParamX + (x - downX), 0, Math.max(0, W() - thumbPx()));
                    thumbY = clamp(startParamY + (y - downY), 0, Math.max(0, H() - thumbPx()));
                    invalidate();
                } else if (mode == MODE_PANEL_DRAG) {
                    // 面板位置 = 远端绝对光标；拖动每一步都立即发送绝对定位。
                    panelX = clamp(startParamX + (x - downX), 0, Math.max(0, W() - panelW()));
                    panelY = clamp(startParamY + (y - downY), 0, Math.max(0, H() - panelH()));
                    syncRemotePointer();
                    invalidate();
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (mode == MODE_NONE) return false;
                if (mode == MODE_THUMB_PENDING) {
                    expand();
                } else if (mode == MODE_PANEL_DRAG && !moved) {
                    collapse(true);
                } else if (mode == MODE_CLOSE) {
                    pressedClose = false;
                    collapse(true);
                } else if (mode == MODE_LEFT || mode == MODE_RIGHT || mode == MODE_MIDDLE) {
                    releaseButtonMode();
                } else if (mode == MODE_PALM) {
                    pressedPalm = false;
                } else if (mode == MODE_WHEEL) {
                    stopRoller(true);
                }
                mode = MODE_NONE;
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                cancelAll();
                return true;
            }
            default:
                return mode != MODE_NONE;
        }
    }

    private boolean inPanel(float x, float y) {
        return x >= panelX && x <= panelX + panelW()
                && y >= panelY && y <= panelY + panelH();
    }

    private void releaseButtonMode() {
        if (mode == MODE_LEFT) {
            if (pressedLeft) remote.sendButtonAtCursor(1, false);
            pressedLeft = false;
            if (expanded) syncRemotePointer();
        } else if (mode == MODE_RIGHT) {
            if (pressedRight) remote.sendButtonAtCursor(2, false);
            pressedRight = false;
            if (expanded) syncRemotePointer();
        } else if (mode == MODE_MIDDLE) {
            if (pressedMiddle) remote.sendButtonAtCursor(3, false);
            pressedMiddle = false;
        }
        invalidate();
    }

    private void cancelAll() {
        if (mode == MODE_LEFT || mode == MODE_RIGHT || mode == MODE_MIDDLE) releaseButtonMode();
        pressedPalm = false;
        pressedClose = false;
        if (rollerActive) stopRoller(false);
        mode = MODE_NONE;
        invalidate();
    }

    /* ------------------------------------------------------------ 滚轮摇杆 */

    private void startRoller() {
        float size = rollerOuter();
        savedPanelX = panelX;
        savedPanelY = panelY;
        rollerOuterX = clamp(panelX - 26f * d, 0, Math.max(0, W() - size));
        rollerOuterY = clamp(panelY - 26f * d, 0, Math.max(0, H() - size));
        rollerActive = true;
        expanded = false;
        mode = MODE_WHEEL;
        moved = false;
        float cx = barPx() / 2f;
        knobX = cx;
        knobY = cx;
        scrollVy = 0f;
        handler.removeCallbacks(scrollTick);
        handler.postDelayed(scrollTick, 50);
        invalidate();
    }

    private void updateKnobFromTouch(float x, float y) {
        float pad = 24 * d;
        float bx = rollerOuterX + pad;
        float by = rollerOuterY + pad;
        float bs = barPx();
        float cx = x - bx;
        float cy = y - by;
        float maxOffset = (bs - 30 * d) / 2f; // 30dp 球，中心可在 25..85dp
        float mid = bs / 2f;
        float dx = cx - mid;
        float dy = cy - mid;
        if (Math.abs(dy) >= Math.abs(dx)) {
            // 纵向主导：只在纵轴移动，横向归零。
            knobX = mid;
            knobY = clamp(mid + clamp(dy, -maxOffset, maxOffset), mid - maxOffset, mid + maxOffset);
            scrollVy = (knobY - mid) / maxOffset;
        } else {
            // 横向主导：本机服务端只支持纵向滚轮，摇杆仍按 参考 贴边，但不产生纵向滚动。
            knobY = mid;
            knobX = clamp(mid + clamp(dx, -maxOffset, maxOffset), mid - maxOffset, mid + maxOffset);
            scrollVy = 0f;
        }
        invalidate();
    }

    private void stopRoller(boolean restorePanel) {
        handler.removeCallbacks(scrollTick);
        scrollVy = 0f;
        rollerActive = false;
        mode = MODE_NONE;
        if (restorePanel) {
            panelX = clamp(savedPanelX, 0, Math.max(0, W() - panelW()));
            panelY = clamp(savedPanelY, 0, Math.max(0, H() - panelH()));
            expanded = true;
            syncRemotePointer();
        }
        invalidate();
    }

    @Override protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != View.VISIBLE && mode != MODE_NONE) cancelAll();
    }

    @Override protected void onDetachedFromWindow() {
        cancelAll();
        handler.removeCallbacksAndMessages(null);
        super.onDetachedFromWindow();
    }
}
