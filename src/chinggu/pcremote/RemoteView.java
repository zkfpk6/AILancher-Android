package chinggu.pcremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

/**
 * 原生屏幕画布：绘制解密后的 JPEG 帧，处理触摸手势。
 * 手势与Windows网页版一致（Alma 风格）：
 *   轻点 = 左键单击；长按 = 右键；按住再拖 = 拖拽；
 *   双指上下滑 = 滚轮；双指捏合 = 本地缩放；缩放后双指拖动 = 平移；双击 = 放大/还原。
 */
final class RemoteView extends View {
    interface Input {
        void move(float x, float y);
        void button(float x, float y, int button, boolean down);
        void click(float x, float y, int button);
        void wheel(int dy);
        void haptic();
    }

    private static final int HOLD_MS = 550;
    private static final int DRAG_DELAY_MS = 250;
    private static final int MOVE_INTERVAL_MS = 40;

    private Bitmap bmp;
    private int imgW, imgH;
    private float zoom = 1f;
    private float panX, panY;

    private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
    private final RectF dst = new RectF();
    private final Handler handler = new Handler(Looper.getMainLooper());

    private Input input;
    private float downX, downY, startNx, startNy;
    private long downAt;
    private boolean moved, dragging, holdFired;
    private long lastMoveAt;
    private long lastTapAt;
    private float lastTapX, lastTapY;

    private boolean multi;
    private boolean pinching;
    private float pinchStartDist, pinchStartZoom;
    private float lastCx, lastCy;
    private float wheelAcc;

    /** Alma 的「指针模式」：手指像触控板一样相对移动光标，轻点在光标处单击。 */
    private boolean pointerMode;
    /** 0=适应（整屏可见） 1=铺满（裁边） 2=1:1 原始像素。Alma 的显示模式循环。 */
    private int scaleMode;
    private float cursorNx = 0.5f, cursorNy = 0.5f;
    private float trackLastX, trackLastY;
    private final Paint cursorOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorInner = new Paint(Paint.ANTI_ALIAS_FLAG);

    RemoteView(Context c) {
        super(c);
        setBackgroundColor(0xFF000000);
        setFocusable(true);
        cursorOuter.setStyle(Paint.Style.STROKE);
        cursorOuter.setStrokeWidth(Ui.dp(c, 1.5f));
        cursorOuter.setColor(0xCC000000);
        cursorInner.setStyle(Paint.Style.FILL);
        cursorInner.setColor(0xFFFFFFFF);
    }

    void setInput(Input in) { this.input = in; }

    void setPointerMode(boolean on) {
        pointerMode = on;
        if (on && input != null) input.move(cursorNx, cursorNy);
        invalidate();
    }

    void setScaleMode(int mode) {
        scaleMode = ((mode % 3) + 3) % 3;
        zoom = 1f;
        panX = 0;
        panY = 0;
        invalidate();
    }

    int scaleMode() { return scaleMode; }

    void setFrame(Bitmap frame, int width, int height) {
        Bitmap old = bmp;
        bmp = frame;
        imgW = width;
        imgH = height;
        if (old != null && old != frame && !old.isRecycled()) old.recycle();
        invalidate();
    }

    /** 页面重建时带走当前帧，新 RemoteView 先画旧帧，避免黑屏/一直显示连接中。 */
    Bitmap copyFrame() {
        return bmp == null || bmp.isRecycled() ? null : bmp.copy(Bitmap.Config.ARGB_8888, false);
    }

    int frameWidth() { return imgW; }

    int frameHeight() { return imgH; }

    float zoom() { return zoom; }

    /* ------------------------------------------------------------ 布局 */

    private void layoutImage() {
        if (imgW <= 0 || imgH <= 0) return;
        float vw = getWidth(), vh = getHeight();
        if (vw <= 0 || vh <= 0) return;
        float base;
        if (scaleMode == 1) base = Math.max(vw / imgW, vh / imgH);
        else if (scaleMode == 2) base = 1f;
        else base = Math.min(vw / imgW, vh / imgH);
        float scale = base * zoom;
        float dw = imgW * scale, dh = imgH * scale;
        float left = (vw - dw) / 2f + panX;
        float top = (vh - dh) / 2f + panY;
        if (dw <= vw) panX = 0; else {
            float max = (dw - vw) / 2f;
            panX = Math.max(-max, Math.min(max, panX));
            left = (vw - dw) / 2f + panX;
        }
        if (dh <= vh) panY = 0; else {
            float max = (dh - vh) / 2f;
            panY = Math.max(-max, Math.min(max, panY));
            top = (vh - dh) / 2f + panY;
        }
        dst.set(left, top, left + dw, top + dh);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        layoutImage();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        canvas.drawColor(0xFF000000);
        if (bmp == null || bmp.isRecycled()) return;
        layoutImage();
        canvas.drawBitmap(bmp, null, dst, paint);
        if (pointerMode) {
            float cx = dst.left + cursorNx * dst.width();
            float cy = dst.top + cursorNy * dst.height();
            canvas.drawCircle(cx, cy, Ui.dp(getContext(), 8), cursorOuter);
            canvas.drawCircle(cx, cy, Ui.dp(getContext(), 4.5f), cursorInner);
        }
    }

    private float nx(float x) {
        if (dst.width() <= 0) return 0;
        return Math.max(0f, Math.min(1f, (x - dst.left) / dst.width()));
    }

    private float ny(float y) {
        if (dst.height() <= 0) return 0;
        return Math.max(0f, Math.min(1f, (y - dst.top) / dst.height()));
    }

    private boolean inside(float x, float y) {
        return dst.contains(x, y);
    }

    /* ------------------------------------------------------------ 触摸 */

    private final Runnable hold = new Runnable() {
        @Override public void run() {
            if (bmp == null || moved || multi) return;
            holdFired = true;
            if (input != null) {
                input.button(startNx, startNy, 2, true);
                input.button(startNx, startNy, 2, false);
                input.haptic();
            }
        }
    };

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (bmp == null) return true;
        if (pointerMode) return trackpad(ev);
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                downX = ev.getX();
                downY = ev.getY();
                downAt = System.currentTimeMillis();
                moved = false;
                dragging = false;
                holdFired = false;
                multi = false;
                pinching = false;
                wheelAcc = 0;
                startNx = nx(downX);
                startNy = ny(downY);
                if (inside(downX, downY)) {
                    if (input != null) input.move(startNx, startNy);
                    handler.postDelayed(hold, HOLD_MS);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                handler.removeCallbacks(hold);
                if (ev.getPointerCount() == 2) {
                    multi = true;
                    pinching = true;
                    pinchStartDist = dist(ev);
                    pinchStartZoom = zoom;
                    lastCx = (ev.getX(0) + ev.getX(1)) / 2f;
                    lastCy = (ev.getY(0) + ev.getY(1)) / 2f;
                    wheelAcc = 0;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (multi || ev.getPointerCount() >= 2) {
                    handleTwoFinger(ev);
                    return true;
                }
                float x = ev.getX(), y = ev.getY();
                if (!moved) {
                    float dx = x - downX, dy = y - downY;
                    if (Math.hypot(dx, dy) > Ui.dp(getContext(), 8)) {
                        moved = true;
                        handler.removeCallbacks(hold);
                    }
                }
                if (!moved) return true;
                long now = System.currentTimeMillis();
                if (!dragging && now - downAt > DRAG_DELAY_MS && !holdFired && inside(downX, downY)) {
                    dragging = true;
                    if (input != null) input.button(startNx, startNy, 1, true);
                }
                if (now - lastMoveAt >= MOVE_INTERVAL_MS) {
                    lastMoveAt = now;
                    if (input != null) input.move(nx(x), ny(y));
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (ev.getPointerCount() <= 2) {
                    pinching = false;
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                handler.removeCallbacks(hold);
                float x = ev.getX(), y = ev.getY();
                if (multi) {
                    multi = false;
                    pinching = false;
                    return true;
                }
                if (dragging) {
                    dragging = false;
                    if (input != null) input.button(nx(x), ny(y), 1, false);
                    return true;
                }
                if (moved || holdFired) return true;
                if (!inside(x, y)) return true;
                long now = System.currentTimeMillis();
                boolean doubleTap = now - lastTapAt < 320
                        && Math.hypot(x - lastTapX, y - lastTapY) < Ui.dp(getContext(), 28);
                if (doubleTap) {
                    lastTapAt = 0;
                    toggleZoom(x, y);
                    return true;
                }
                lastTapAt = now;
                lastTapX = x;
                lastTapY = y;
                if (input != null) {
                    input.click(nx(x), ny(y), 1);
                    input.haptic();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                handler.removeCallbacks(hold);
                if (dragging && input != null) input.button(startNx, startNy, 1, false);
                dragging = false;
                moved = false;
                multi = false;
                pinching = false;
                return true;
            }
            default:
                return true;
        }
    }

    /** 指针模式：单指相对移动光标，轻点在光标处单击，长按右键，双指仍负责滚动/缩放。 */
    private boolean trackpad(MotionEvent ev) {
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                downAt = System.currentTimeMillis();
                moved = false;
                holdFired = false;
                multi = false;
                pinching = false;
                wheelAcc = 0;
                trackLastX = ev.getX();
                trackLastY = ev.getY();
                startNx = cursorNx;
                startNy = cursorNy;
                handler.postDelayed(hold, HOLD_MS);
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                handler.removeCallbacks(hold);
                if (ev.getPointerCount() == 2) {
                    multi = true;
                    pinching = true;
                    pinchStartDist = dist(ev);
                    pinchStartZoom = zoom;
                    lastCx = (ev.getX(0) + ev.getX(1)) / 2f;
                    lastCy = (ev.getY(0) + ev.getY(1)) / 2f;
                    wheelAcc = 0;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (multi || ev.getPointerCount() >= 2) {
                    handleTwoFinger(ev);
                    return true;
                }
                float x = ev.getX(), y = ev.getY();
                float dx = x - trackLastX;
                float dy = y - trackLastY;
                trackLastX = x;
                trackLastY = y;
                if (Math.hypot(dx, dy) > Ui.dp(getContext(), 2.5f)) {
                    moved = true;
                    handler.removeCallbacks(hold);
                }
                float span = Math.max(1f, getWidth() * 0.72f);
                cursorNx = clamp(cursorNx + dx / span, 0f, 1f);
                cursorNy = clamp(cursorNy + dy / span, 0f, 1f);
                if (input != null) input.move(cursorNx, cursorNy);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (ev.getPointerCount() <= 2) pinching = false;
                return true;
            }
            case MotionEvent.ACTION_UP: {
                handler.removeCallbacks(hold);
                if (multi) {
                    multi = false;
                    pinching = false;
                    return true;
                }
                if (!moved && !holdFired && input != null) {
                    input.click(cursorNx, cursorNy, 1);
                    input.haptic();
                }
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                handler.removeCallbacks(hold);
                moved = false;
                multi = false;
                pinching = false;
                return true;
            }
            default:
                return true;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void handleTwoFinger(MotionEvent ev) {
        if (ev.getPointerCount() < 2) return;
        float cx = (ev.getX(0) + ev.getX(1)) / 2f;
        float cy = (ev.getY(0) + ev.getY(1)) / 2f;
        if (pinching && pinchStartDist > 0) {
            float d = dist(ev);
            float want = pinchStartZoom * (d / pinchStartDist);
            float clamped = Math.max(1f, Math.min(4f, want));
            if (Math.abs(clamped - zoom) > 0.01f) {
                // 以双指中心为焦点缩放：缩放后让该点仍在手指下
                float vw = getWidth(), vh = getHeight();
                float fit = Math.min(vw / imgW, vh / imgH);
                float oldScale = fit * zoom, newScale = fit * clamped;
                float oldLeft = (vw - imgW * oldScale) / 2f + panX;
                float oldTop = (vh - imgH * oldScale) / 2f + panY;
                float fx = (cx - oldLeft) / (imgW * oldScale);
                float fy = (cy - oldTop) / (imgH * oldScale);
                zoom = clamped;
                float newLeft = (vw - imgW * newScale) / 2f;
                float newTop = (vh - imgH * newScale) / 2f;
                panX = cx - (newLeft + fx * imgW * newScale);
                panY = cy - (newTop + fy * imgH * newScale);
                invalidate();
            }
        }
        float dx = cx - lastCx;
        float dy = cy - lastCy;
        lastCx = cx;
        lastCy = cy;
        if (zoom > 1.01f) {
            panX += dx;
            panY += dy;
            invalidate();
        } else {
            wheelAcc += dy;
            float step = Ui.dp(getContext(), 42);
            while (Math.abs(wheelAcc) >= step) {
                int dyWheel = wheelAcc > 0 ? 120 : -120;
                if (input != null) input.wheel(dyWheel);
                wheelAcc -= wheelAcc > 0 ? step : -step;
            }
        }
    }

    private void toggleZoom(float x, float y) {
        if (zoom > 1.05f) {
            zoom = 1f;
            panX = 0;
            panY = 0;
        } else {
            zoom = 2.2f;
            layoutImage();
            float vw = getWidth(), vh = getHeight();
            float fit = Math.min(vw / imgW, vh / imgH);
            float scale = fit * zoom;
            float left = (vw - imgW * scale) / 2f;
            float top = (vh - imgH * scale) / 2f;
            float fx = (x - left) / (imgW * scale);
            float fy = (y - top) / (imgH * scale);
            panX = vw / 2f - (left + fx * imgW * scale);
            panY = vh / 2f - (top + fy * imgH * scale);
        }
        layoutImage();
        invalidate();
        if (input != null) input.haptic();
    }

    private static float dist(MotionEvent ev) {
        if (ev.getPointerCount() < 2) return 0;
        return (float) Math.hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1));
    }
}
