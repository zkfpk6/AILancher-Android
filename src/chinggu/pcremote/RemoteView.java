package chinggu.pcremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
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
    private int pinchMode; // 0=未判定 1=缩放 2=滚动/平移
    private float pinchingAt;
    private boolean dragHolding;
    private float pinchStartDist, pinchStartZoom;
    private float lastCx, lastCy;
    private float wheelAcc;

    /** Alma 的「指针模式」：手指像触控板一样相对移动光标，轻点在光标处单击。 */
    private boolean pointerMode;
    /** 0=适应（整屏可见） 1=铺满（裁边） 2=1:1 原始像素。Alma 的显示模式循环。 */
    // 竖屏优先：默认「适应」，整块桌面都在画面里，点哪里都能到；
    // 铺满会裁掉 4K 桌面两侧，竖屏下大部分区域根本够不到，用户会直接判定“无法操控”。
    private int scaleMode = 0;
    private float cursorNx = 0.5f, cursorNy = 0.5f;
    private float trackLastX, trackLastY;
    private final Paint cursorOuter = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint cursorInner = new Paint(Paint.ANTI_ALIAS_FLAG);

    RemoteView(Context c) {
        super(c);
        setBackgroundColor(0xFF000000);
        setFocusable(true);
        cursorOuter.setStyle(Paint.Style.STROKE);
        cursorOuter.setStrokeWidth(Ui.dp(c, 1.2f));
        cursorOuter.setColor(0xFF1B1B1B);
        cursorOuter.setStrokeJoin(Paint.Join.ROUND);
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
        // 光标必须一直画：PC 桌面是静态文档时服务端会跳过相同帧，若不画本地光标，
        // 用户看到的就是「连上了但画面一动不动」。UU 在两种触控模式下都常驻光标。
        float cx = dst.left + cursorNx * dst.width();
        float cy = dst.top + cursorNy * dst.height();
        drawCursor(canvas, cx, cy);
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
            if (input == null) return;
            if (pointerMode) {
                // 鼠标模式：按住不放 = 左键按下，之后移动就是拖拽（UU「按下拖动」），
                // 松开才抬起；不能像以前那样长按直接右键，否则永远拖不动窗口/文件。
                dragHolding = true;
                input.button(cursorNx, cursorNy, 1, true);
            } else {
                input.button(startNx, startNy, 2, true);
                input.button(startNx, startNy, 2, false);
            }
            input.haptic();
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
                // 直点也要同步虚拟光标的位置：否则从「屏幕触控」切到「鼠标指针/虚拟鼠标」时，
                // 面板第一步会把光标拽回上次记住的旧位置（用户会看到光标瞬移）。
                cursorNx = startNx;
                cursorNy = startNy;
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
                    pinching = false;
                    pinchMode = 0;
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
                // 屏幕触控模式：手指一动就是拖拽（按下起点、跟着手指移动、抬起松开），
                // 不再等 250ms——等待会让快速拖窗口/拖文件变成只移动光标。
                if (!dragging && !holdFired && inside(downX, downY)) {
                    dragging = true;
                    if (input != null) input.button(startNx, startNy, 1, true);
                }
                if (now - lastMoveAt >= MOVE_INTERVAL_MS) {
                    lastMoveAt = now;
                    cursorNx = nx(x);
                    cursorNy = ny(y);
                    if (input != null) input.move(cursorNx, cursorNy);
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                if (ev.getPointerCount() <= 2) {
                    pinching = false;
                    pinchMode = 0;
                }
                return true;
            }
            case MotionEvent.ACTION_UP: {
                handler.removeCallbacks(hold);
                float x = ev.getX(), y = ev.getY();
                if (inside(x, y)) {
                    cursorNx = nx(x);
                    cursorNy = ny(y);
                }
                if (multi) {
                    multi = false;
                    pinching = false;
                    pinchMode = 0;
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
                    // 双击桌面图标/文件要用真正的双击，而不是本地缩放（UU/Windows 远程一致）。
                    if (input != null) {
                        input.click(nx(x), ny(y), 1);
                        try { Thread.sleep(40); } catch (InterruptedException ignored) { }
                        input.click(nx(x), ny(y), 1);
                        input.haptic();
                    }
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
                pinchMode = 0;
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
                dragHolding = false;
                multi = false;
                pinching = false;
                pinchMode = 0;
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
                if (dragHolding) {
                    dragHolding = false;
                    if (input != null) input.button(cursorNx, cursorNy, 1, false);
                }
                if (ev.getPointerCount() == 2) {
                    multi = true;
                    pinching = false;
                    pinchMode = 0;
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
                if (Math.hypot(dx, dy) > Ui.dp(getContext(), pointerMode ? 24 : 2.5f)) {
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
                    pinchMode = 0;
                    return true;
                }
                if (dragHolding) {
                    dragHolding = false;
                    if (input != null) input.button(cursorNx, cursorNy, 1, false);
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
                if (dragHolding) {
                    dragHolding = false;
                    if (input != null) input.button(cursorNx, cursorNy, 1, false);
                }
                moved = false;
                multi = false;
                pinching = false;
                pinchMode = 0;
                return true;
            }
            default:
                return true;
        }
    }

    private static float clamp(float v, float lo, float hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /* ---------------------------------------------------- 虚拟鼠标面板 API */

    /** 相对移动光标，dx/dy 是归一化位移（可正可负）。越界只停在屏幕边缘，不会丢事件。 */
    void mouseMoveBy(float dx, float dy) {
        cursorNx = clamp(cursorNx + dx, 0f, 1f);
        cursorNy = clamp(cursorNy + dy, 0f, 1f);
        if (input != null) input.move(cursorNx, cursorNy);
        invalidate();
    }

    void mouseClick(int button) {
        if (input != null) {
            input.click(cursorNx, cursorNy, button);
            input.haptic();
        }
    }

    void mouseDown(int button) {
        if (input != null) input.button(cursorNx, cursorNy, button, true);
    }

    void mouseUp(int button) {
        if (input != null) input.button(cursorNx, cursorNy, button, false);
    }

    void wheelBy(int dy) {
        if (input != null) input.wheel(dy);
    }

    /** 20dp 白色箭头光标（UU 的 PointerMouseView 尺寸），尖端就是 PC 的 (cursorNx,cursorNy)。 */
    private void drawCursor(Canvas canvas, float x, float y) {
        float d = Ui.dp(getContext(), 1);
        Path p = new Path();
        p.moveTo(x, y);
        p.lineTo(x, y + 16.5f * d);
        p.lineTo(x + 4.1f * d, y + 12.6f * d);
        p.lineTo(x + 7.1f * d, y + 19.6f * d);
        p.lineTo(x + 10.1f * d, y + 18.2f * d);
        p.lineTo(x + 7.2f * d, y + 11.4f * d);
        p.lineTo(x + 12.2f * d, y + 10.9f * d);
        p.close();
        canvas.drawPath(p, cursorInner);
        canvas.drawPath(p, cursorOuter);
    }

    private void handleTwoFinger(MotionEvent ev) {
        if (ev.getPointerCount() < 2) return;
        float cx = (ev.getX(0) + ev.getX(1)) / 2f;
        float cy = (ev.getY(0) + ev.getY(1)) / 2f;
        float d = dist(ev);
        float dp = Ui.dp(getContext(), 1);
        // 先判手势：手指间距变化超过 18dp 才算双指放大，否则算双指滚动。
        // 以前只要两指落下就立刻缩放，滚一点距离画面跟着变，滚动永远做不出来。
        if (pinchMode == 0) {
            if (Math.abs(d - pinchStartDist) > dp * 18) {
                pinchMode = 1;
                pinching = true;
                pinchStartDist = d;
                pinchStartZoom = zoom;
            } else if (Math.abs(cy - lastCy) > dp * 4) {
                pinchMode = 2;
                pinching = false;
            }
        }
        if (pinchMode == 1 && pinchStartDist > 0) {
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
            lastCx = cx;
            lastCy = cy;
            return;
        }
        float dx = cx - lastCx;
        float dy = cy - lastCy;
        lastCx = cx;
        lastCy = cy;
        if (!pointerMode) {
            // 屏幕触控模式：双指平移画面（铺满时桌面两侧靠它够到），缩放后也用它看局部。
            panX += dx;
            panY += dy;
            invalidate();
            return;
        }
        wheelAcc += dy;
        float step = Ui.dp(getContext(), 42);
        while (Math.abs(wheelAcc) >= step) {
            int dyWheel = wheelAcc > 0 ? 120 : -120;
            if (input != null) input.wheel(dyWheel);
            wheelAcc -= wheelAcc > 0 ? step : -step;
        }
    }

    private static float dist(MotionEvent ev) {
        if (ev.getPointerCount() < 2) return 0;
        return (float) Math.hypot(ev.getX(0) - ev.getX(1), ev.getY(0) - ev.getY(1));
    }
}
