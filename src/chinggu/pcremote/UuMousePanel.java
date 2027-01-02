package chinggu.pcremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.Drawable;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * UU 远程 4.52.0 {@code layout/w.xml} 虚拟鼠标浮层的原生移植：
 * 36dp 鼠标球（内 32dp 图标 hn）；点开是 156×119dp 按键面板：
 * 左上 24dp 指针图标 co、右上 24dp 关闭 f3、左键 55×70(oh)、右键 55×70(pi)、
 * 滚轮 28×36(ja)、中键 28×28(am)、掌托 108×51(f6，上移 2dp 与左右键相接)。
 */
final class UuMousePanel extends View {
    interface OnDismiss { void onDismiss(); }

    private static final int MODE_NONE = 0;
    private static final int MODE_THUMB_CLICK = 1;
    private static final int MODE_THUMB_DRAG = 2;
    private static final int MODE_LEFT = 3;
    private static final int MODE_RIGHT = 4;
    private static final int MODE_MIDDLE = 5;
    private static final int MODE_WHEEL = 6;
    private static final int MODE_PALM = 7;
    private static final int MODE_CLOSE = 8;

    private final float d;
    private final Drawable ball, cursor, close, left, right, wheel, middle, palm;
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private RemoteView remote;
    private OnDismiss onDismiss;
    private float thumbX, thumbY;
    private float panelX, panelY;
    private boolean expanded, placed;
    private boolean pressedLeft, pressedRight, pressedMiddle, pressedClose;
    private int mode = MODE_NONE;
    private float lastX, lastY, wheelAcc;
    private boolean moved;
    private final int slop;

    UuMousePanel(Context c, RemoteView remote) {
        super(c);
        this.remote = remote;
        d = c.getResources().getDisplayMetrics().density;
        ball = c.getResources().getDrawable(R.drawable.uu_mouse_ball, null);
        cursor = c.getResources().getDrawable(R.drawable.uu_mouse_cursor, null);
        close = c.getResources().getDrawable(R.drawable.uu_ic_close, null);
        left = c.getResources().getDrawable(R.drawable.uu_mouse_left, null);
        right = c.getResources().getDrawable(R.drawable.uu_mouse_right, null);
        wheel = c.getResources().getDrawable(R.drawable.uu_mouse_wheel, null);
        middle = c.getResources().getDrawable(R.drawable.uu_mouse_middle, null);
        palm = c.getResources().getDrawable(R.drawable.uu_mouse_palm, null);
        shadowPaint.setColor(RemoteTheme.UU_SHADOW);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        setClickable(true);
    }

    void setOnDismiss(OnDismiss l) { onDismiss = l; }

    boolean isExpanded() { return expanded; }

    void setExpanded(boolean on) {
        expanded = on;
        if (on && !placed) {
            placeDefault();
        }
        invalidate();
    }

    void resetPosition() {
        placed = false;
        expanded = false;
        placeDefault();
        invalidate();
    }

    private int W() { return getWidth(); }
    private int H() { return getHeight(); }

    private float thumbPx() { return 36f * d; }
    private float panelW() { return 156f * d; }
    private float panelH() { return 119f * d; }

    private float clamp(float v, float lo, float hi) { return Math.max(lo, Math.min(hi, v)); }

    private void placeDefault() {
        if (W() <= 0 || H() <= 0) return;
        placed = true;
        thumbX = clamp(W() - 36f * d - 8f * d, 0, Math.max(0, W() - thumbPx()));
        thumbY = H() * 0.34f;
    }

    @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        if (!placed) placeDefault();
        else {
            thumbX = clamp(thumbX, 0, Math.max(0, w - thumbPx()));
            thumbY = clamp(thumbY, 0, Math.max(0, h - thumbPx()));
        }
    }

    private void positionPanelFromThumb() {
        float pw = panelW(), ph = panelH(), ts = thumbPx();
        float margin = 6f * d;
        float px = thumbX + ts - pw;
        float py = thumbY - ph - 4f * d;
        if (py < margin) py = thumbY + ts + 4f * d;
        panelX = clamp(px, margin, Math.max(margin, W() - pw - margin));
        panelY = clamp(py, margin, Math.max(margin, H() - ph - margin));
    }

    @Override protected void onDraw(Canvas canvas) {
        if (W() == 0) return;
        if (expanded) {
            positionPanelFromThumb();
            float x = panelX, y = panelY;
            // 面板底影
            canvas.drawRoundRect(x + 2 * d, y + 4 * d, x + panelW(), y + panelH(), 10 * d, 10 * d, shadowPaint);
            // mouseIv (0,0)-(24,24)
            draw(canvas, cursor, x, y, 24, 24, 1f);
            // closeIv (132,0)-(156,24)
            draw(canvas, close, x + 132 * d, y, 24, 24, pressedClose ? 0.5f : 1f);
            // leftBtn (24,0)-(79,70)
            draw(canvas, left, x + 24 * d, y, 55, 70, pressedLeft ? 0.6f : 1f);
            // rightBtn (77,0)-(132,70)
            draw(canvas, right, x + 77 * d, y, 55, 70, pressedRight ? 0.6f : 1f);
            // scrollBtn centered (64,11)-(92,47)
            draw(canvas, wheel, x + 64 * d, y + 11 * d, 28, 36, 1f);
            // middleBtn centered (64,55)-(92,83)
            draw(canvas, middle, x + 64 * d, y + 55 * d, 28, 28, pressedMiddle ? 0.6f : 1f);
            // bottomBtn (24,68)-(132,119)
            draw(canvas, palm, x + 24 * d, y + 68 * d, 108, 51, 1f);
        }
        // thumbMouse 36dp，图标 32dp 居中（padding 2dp）
        draw(canvas, ball, thumbX, thumbY, 36, 36, 1f);
    }

    private void draw(Canvas c, Drawable dr, float x, float y, float wDp, float hDp, float alpha) {
        if (dr == null) return;
        int a = Math.round(255 * alpha);
        dr.setAlpha(a);
        dr.setBounds(Math.round(x), Math.round(y), Math.round(x + wDp * d), Math.round(y + hDp * d));
        dr.draw(c);
    }

    private boolean inThumb(float x, float y) {
        float ts = thumbPx();
        return x >= thumbX - 8 * d && x <= thumbX + ts + 8 * d
                && y >= thumbY - 8 * d && y <= thumbY + ts + 8 * d;
    }

    @Override public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        int action = ev.getActionMasked();
        if (!expanded) {
            if (action == MotionEvent.ACTION_DOWN) {
                if (inThumb(x, y)) {
                    mode = MODE_THUMB_CLICK;
                    lastX = x; lastY = y; moved = false;
                    return true;
                }
                return false;
            }
            if (mode == MODE_THUMB_CLICK || mode == MODE_THUMB_DRAG) {
                if (action == MotionEvent.ACTION_MOVE) {
                    float dx = x - lastX, dy = y - lastY;
                    if (!moved && Math.hypot(dx, dy) > Math.max(slop, 8 * d)) {
                        moved = true;
                        mode = MODE_THUMB_DRAG;
                    }
                    if (moved) {
                        moveThumbBy(x - lastX, y - lastY);
                    }
                    lastX = x; lastY = y;
                    return true;
                }
                if (action == MotionEvent.ACTION_UP) {
                    if (!moved) {
                        performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                        setExpanded(true);
                    }
                    mode = MODE_NONE;
                    return true;
                }
                if (action == MotionEvent.ACTION_CANCEL) { mode = MODE_NONE; return true; }
            }
            return false;
        }

        // expanded
        if (action == MotionEvent.ACTION_DOWN) {
            lastX = x; lastY = y; moved = false; wheelAcc = 0;
            float px = x - panelX, py = y - panelY;
            if (px >= 132 * d && px <= 156 * d && py >= 0 && py <= 24 * d) {
                mode = MODE_CLOSE; pressedClose = true; invalidate(); return true;
            }
            if (inThumb(x, y)) {
                mode = MODE_THUMB_CLICK; return true;
            }
            float lx = px / d, ly = py / d;
            if (lx >= 64 && lx <= 92 && ly >= 11 && ly <= 47) {
                mode = MODE_WHEEL; return true;
            }
            if (lx >= 64 && lx <= 92 && ly >= 55 && ly <= 83) {
                mode = MODE_MIDDLE; pressedMiddle = true;
                if (remote != null) remote.mouseDown(3);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                invalidate(); return true;
            }
            if (lx >= 24 && lx <= 79 && ly >= 0 && ly <= 70) {
                mode = MODE_LEFT; pressedLeft = true;
                if (remote != null) remote.mouseDown(1);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                invalidate(); return true;
            }
            if (lx > 79 && lx <= 132 && ly >= 0 && ly <= 70) {
                mode = MODE_RIGHT; pressedRight = true;
                if (remote != null) remote.mouseDown(2);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                invalidate(); return true;
            }
            if (lx >= 24 && lx <= 132 && ly >= 68 && ly <= 119) {
                mode = MODE_PALM; return true;
            }
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = x - lastX, dy = y - lastY;
            lastX = x; lastY = y;
            if (mode == MODE_THUMB_CLICK) {
                if (Math.abs(dx) + Math.abs(dy) > 2 * d) {
                    mode = MODE_THUMB_DRAG; moved = true;
                }
            }
            if (mode == MODE_THUMB_DRAG) {
                moveThumbBy(dx, dy);
            } else if (mode == MODE_LEFT || mode == MODE_PALM) {
                if (remote != null) {
                    float span = Math.max(1f, W() * 0.72f);
                    remote.mouseMoveBy(dx / span, dy / span);
                }
            } else if (mode == MODE_WHEEL) {
                wheelAcc += dy;
                float step = 9 * d;
                while (Math.abs(wheelAcc) >= step) {
                    if (remote != null) remote.wheelBy(wheelAcc > 0 ? 120 : -120);
                    wheelAcc -= wheelAcc > 0 ? step : -step;
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (mode == MODE_LEFT) {
                if (remote != null) remote.mouseUp(1);
            } else if (mode == MODE_RIGHT) {
                if (remote != null) remote.mouseUp(2);
            } else if (mode == MODE_MIDDLE) {
                if (remote != null) remote.mouseUp(3);
            } else if (mode == MODE_CLOSE && action == MotionEvent.ACTION_UP) {
                setExpanded(false);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (onDismiss != null) onDismiss.onDismiss();
            } else if (mode == MODE_THUMB_CLICK && action == MotionEvent.ACTION_UP && !moved) {
                // 面板展开时点鼠标球 = 收起面板
                setExpanded(false);
            }
            pressedLeft = pressedRight = pressedMiddle = pressedClose = false;
            mode = MODE_NONE;
            invalidate();
            return true;
        }
        return true;
    }

    private void moveThumbBy(float dx, float dy) {
        float ts = thumbPx();
        thumbX = clamp(thumbX + dx, 0, Math.max(0, W() - ts));
        thumbY = clamp(thumbY + dy, 0, Math.max(0, H() - ts));
        invalidate();
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}
