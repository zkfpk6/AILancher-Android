package chinggu.pcremote;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;

/**
 * 远程画面视口与触控输入（按 参考 4.52.0 会话输入模型整体重写）。
 *
 * 屏幕触控模式：
 *  - 单指轻点(<300ms、位移<touchSlop)：在落点处左键单击；
 *  - 单指移动超过 touchSlop：按住左键直接拖动（绝对坐标）；
 *  - 单指长按 300ms：发送左键 DOWN，继续移动为绝对拖动，抬起 UP；
 *  - 双指轻点：右键单击；
 *  - 双指上下滑：远端滚轮；双指捏合：本地 1~4x 缩放；放大后双指拖动：平移画面。
 *
 * 鼠标指针模式：
 *  - 单指按下/移动直接把本地光标绝对定位到触点（PointerAbsoluteDetector 语义），
 *    不使用触控板相对位移；
 *  - 单指轻点：在当前光标位置左键点击；
 *  - 单指移动超过 touchSlop 或长按 300ms：在当前位置按下左键并拖动；
 *  - 双指轻点：右键点击；双指上下滑：滚轮；双指捏合：本地缩放。
 */
final class ScreenSurfaceView extends View {
    interface Session {
        void moveAbs(float nx, float ny);
        void button(float nx, float ny, int button, boolean down);
        void wheel(int dy);
        void haptic();
        void onVideoTouched();
    }

    /** 兼容 Dashboard 只读预览页的旧输入适配接口。 */
    interface Input {
        void move(float x, float y);
        void button(float x, float y, int button, boolean down);
        void click(float x, float y, int button);
        void wheel(int dy);
        void haptic();
    }

    private static final Session NO_OP = new Session() {
        @Override public void moveAbs(float nx, float ny) { }
        @Override public void button(float nx, float ny, int button, boolean down) { }
        @Override public void wheel(int dy) { }
        @Override public void haptic() { }
        @Override public void onVideoTouched() { }
    };

    static final int MODE_TOUCH = 0;
    static final int MODE_POINTER = 1;
    static final int SCALE_FIT = 0;
    static final int SCALE_FILL = 1;
    static final int SCALE_ORIGINAL = 2;

    private static final int G_NONE = 0;
    private static final int G_SINGLE = 1;
    private static final int G_TWO_PENDING = 2;
    private static final int G_SCALE = 3;
    private static final int G_SCROLL = 4;
    private static final int G_PAN = 5;

    private Session session;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final int touchSlop;
    private final Paint bgPaint = new Paint();
    private final Paint letterPaint = new Paint();
    private final Drawable cursorDrawable;
    private final int cursorSize;

    private Bitmap frame;
    private int imgW, imgH;
    private int scaleMode = SCALE_FIT;
    private float zoom = 1f;
    private float panX, panY;
    private final RectF content = new RectF();

    private int mode = MODE_TOUCH;
    private boolean virtualMouseActive;
    private boolean viewOnly;

    /** 远端光标位置（0..1，远端虚拟桌面归一化坐标）。 */
    private float cursorNx = 0.5f;
    private float cursorNy = 0.5f;

    private int gesture = G_NONE;
    private int activeId = -1;
    private int secondId = -1;
    private float downX, downY, lastX, lastY;
    private long downTime;
    private boolean moved;
    private boolean longFired;
    private boolean leftDown;
    private boolean twoCandidate;
    private float twoDownDist, twoLastMidX, twoLastMidY, twoStartMidX, twoStartMidY;
    private long twoDownTime;
    private float baseZoom;
    private float wheelAccum;

    private final Runnable longPressTask = new Runnable() {
        @Override public void run() {
            if (gesture != G_SINGLE || moved || longFired) return;
            longFired = true;
            if (mode == MODE_POINTER) {
                sendButton(1, true);
            } else {
                if (syncCursorTo(lastX, lastY, true)) {
                    sendButton(1, true);
                }
            }
            session.haptic();
            invalidate();
        }
    };

    ScreenSurfaceView(Context c) {
        this(c, NO_OP);
    }

    void setInput(final Input in) {
        if (in == null) {
            session = NO_OP;
            return;
        }
        session = new Session() {
            @Override public void moveAbs(float nx, float ny) { in.move(nx, ny); }
            @Override public void button(float nx, float ny, int button, boolean down) {
                in.button(nx, ny, button, down);
            }
            @Override public void wheel(int dy) { in.wheel(dy); }
            @Override public void haptic() { in.haptic(); }
            @Override public void onVideoTouched() { }
        };
    }

    Bitmap copyFrame() { return frame; }
    int frameWidth() { return imgW; }
    int frameHeight() { return imgH; }

    ScreenSurfaceView(Context c, Session s) {
        super(c);
        session = s;
        touchSlop = ViewConfiguration.get(c).getScaledTouchSlop();
        setBackgroundColor(RemoteTheme.CANVAS);
        setFocusable(true);
        setClickable(true);
        bgPaint.setColor(RemoteTheme.CANVAS);
        letterPaint.setColor(RemoteTheme.参考_TEXT30);
        cursorDrawable = c.getResources().getDrawable(R.drawable.rem_mouse_cursor);
        cursorSize = Ui.dp(c, 20);
    }

    /* ------------------------------------------------------------ 帧与缩放 */

    void setFrame(Bitmap bmp, int w, int h) {
        frame = bmp;
        imgW = w;
        imgH = h;
        computeContent();
        invalidate();
    }

    int scaleMode() { return scaleMode; }

    void setScaleMode(int m) {
        scaleMode = Math.max(0, Math.min(2, m));
        zoom = 1f;
        panX = 0f;
        panY = 0f;
        computeContent();
        invalidate();
    }

    void resetTransform() {
        zoom = 1f;
        panX = 0f;
        panY = 0f;
        computeContent();
        invalidate();
    }

    void setPointerMode(boolean pointer) {
        mode = pointer ? MODE_POINTER : MODE_TOUCH;
        invalidate();
    }

    boolean pointerMode() { return mode == MODE_POINTER; }

    void setVirtualMouseActive(boolean on) {
        virtualMouseActive = on;
        invalidate();
    }

    void setViewOnly(boolean on) { viewOnly = on; }

    private void computeContent() {
        int vw = getWidth();
        int vh = getHeight();
        if (vw <= 0 || vh <= 0 || imgW <= 0 || imgH <= 0) {
            content.set(0, 0, vw, vh);
            return;
        }
        float base;
        if (scaleMode == SCALE_FILL) {
            base = Math.max(vw / (float) imgW, vh / (float) imgH);
        } else if (scaleMode == SCALE_ORIGINAL) {
            base = 1f;
        } else {
            base = Math.min(vw / (float) imgW, vh / (float) imgH);
        }
        float sc = base * zoom;
        float cw = imgW * sc;
        float ch = imgH * sc;
        clampPan(vw, vh, cw, ch);
        float left = (vw - cw) / 2f + panX;
        float top = (vh - ch) / 2f + panY;
        content.set(left, top, left + cw, top + ch);
    }

    private void clampPan(int vw, int vh, float cw, float ch) {
        float maxX = Math.max(0f, (cw - vw) / 2f);
        float maxY = Math.max(0f, (ch - vh) / 2f);
        if (cw <= vw) panX = 0f; else panX = Math.max(-maxX, Math.min(maxX, panX));
        if (ch <= vh) panY = 0f; else panY = Math.max(-maxY, Math.min(maxY, panY));
    }

    private void applyZoomAround(float newZoom, float focusX, float focusY) {
        newZoom = Math.max(1f, Math.min(4f, newZoom));
        if (Math.abs(newZoom - zoom) < 0.0001f) return;
        int vw = getWidth(), vh = getHeight();
        float cx = vw / 2f + panX;
        float cy = vh / 2f + panY;
        float ratio = newZoom / zoom;
        panX = (focusX - vw / 2f) - (focusX - cx) * ratio;
        panY = (focusY - vh / 2f) - (focusY - cy) * ratio;
        zoom = newZoom;
        computeContent();
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        computeContent();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int vw = getWidth(), vh = getHeight();
        canvas.drawRect(0, 0, vw, vh, bgPaint);
        if (frame != null && !frame.isRecycled()) {
            computeContent();
            canvas.drawBitmap(frame, null, content, null);
        }
        // 参考：屏幕触控模式不显示本地鼠标箭头；仅鼠标指针模式绘制本地光标。
        if (cursorDrawable != null && mode == MODE_POINTER) {
            float sx = content.left + cursorNx * content.width();
            float sy = content.top + cursorNy * content.height();
            if (sx >= -cursorSize && sx <= vw + cursorSize && sy >= -cursorSize && sy <= vh + cursorSize) {
                int half = cursorSize / 2;
                cursorDrawable.setBounds((int) sx - half, (int) sy - half,
                        (int) sx + half, (int) sy + half);
                cursorDrawable.draw(canvas);
            }
        }
    }

    /* ------------------------------------------------------------ 坐标换算 */

    private boolean insideContent(float x, float y) {
        if (content.width() <= 0 || content.height() <= 0) return false;
        return x >= content.left && x <= content.right && y >= content.top && y <= content.bottom;
    }

    private float normX(float x) {
        if (content.width() <= 0) return 0.5f;
        return clamp01((x - content.left) / content.width());
    }

    private float normY(float y) {
        if (content.height() <= 0) return 0.5f;
        return clamp01((y - content.top) / content.height());
    }

    private static float clamp01(float v) { return Math.max(0f, Math.min(1f, v)); }

    private boolean syncCursorTo(float sx, float sy, boolean send) {
        if (content.width() <= 0 || content.height() <= 0) return false;
        cursorNx = normX(sx);
        cursorNy = normY(sy);
        if (send && !viewOnly) session.moveAbs(cursorNx, cursorNy);
        invalidate();
        return true;
    }

    float[] cursorNorm() { return new float[]{cursorNx, cursorNy}; }

    /**
     * 虚拟鼠标面板左上角即远端绝对光标：把面板左上角在可移动范围里的位置映射为 0..1。
     */
    void panelPointerAt(float panelLeft, float panelTop, float panelW, float panelH) {
        int vw = getWidth(), vh = getHeight();
        float spanX = Math.max(1f, vw - panelW);
        float spanY = Math.max(1f, vh - panelH);
        cursorNx = clamp01(panelLeft / spanX);
        cursorNy = clamp01(panelTop / spanY);
        if (!viewOnly) session.moveAbs(cursorNx, cursorNy);
        invalidate();
    }

    void sendButtonAtCursor(int button, boolean down) {
        if (viewOnly) return;
        session.button(cursorNx, cursorNy, button, down);
    }

    void clickAtCursor(int button) {
        if (viewOnly) return;
        session.button(cursorNx, cursorNy, button, true);
        session.button(cursorNx, cursorNy, button, false);
    }

    void sendWheel(int dy) {
        if (viewOnly) return;
        session.wheel(dy);
    }

    void hapticFeedback() { session.haptic(); }

    private void sendButton(int button, boolean down) {
        if (viewOnly) return;
        if (button == 1) leftDown = down;
        session.button(cursorNx, cursorNy, button, down);
    }

    private void cancelLongPressTask() { handler.removeCallbacks(longPressTask); }

    /* ------------------------------------------------------------ 触控状态机 */

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        int action = ev.getActionMasked();
        switch (action) {
            case MotionEvent.ACTION_DOWN: {
                if (!insideContent(ev.getX(), ev.getY())) return false;
                session.onVideoTouched();
                cancelLongPressTask();
                gesture = G_SINGLE;
                activeId = ev.getPointerId(0);
                downX = lastX = ev.getX();
                downY = lastY = ev.getY();
                downTime = System.currentTimeMillis();
                moved = false;
                longFired = false;
                leftDown = false;
                twoCandidate = false;
                syncCursorTo(downX, downY, mode == MODE_POINTER);
                handler.postDelayed(longPressTask, 300);
                invalidate();
                return true;
            }
            case MotionEvent.ACTION_POINTER_DOWN: {
                if (gesture == G_NONE) return false;
                int idx = ev.getActionIndex();
                int id = ev.getPointerId(idx);
                if (secondId == -1 && id != activeId) {
                    secondId = id;
                    cancelLongPressTask();
                    if (leftDown) {
                        sendButton(1, false);
                    }
                    int i0 = ev.findPointerIndex(activeId);
                    if (i0 < 0) i0 = 0;
                    float x0 = ev.getX(i0), y0 = ev.getY(i0);
                    float x1 = ev.getX(idx), y1 = ev.getY(idx);
                    twoDownDist = Math.max(1f, (float) Math.hypot(x1 - x0, y1 - y0));
                    twoStartMidX = twoLastMidX = (x0 + x1) / 2f;
                    twoStartMidY = twoLastMidY = (y0 + y1) / 2f;
                    twoDownTime = System.currentTimeMillis();
                    baseZoom = zoom;
                    wheelAccum = 0f;
                    twoCandidate = !moved && !leftDown;
                    gesture = G_TWO_PENDING;
                }
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                if (gesture == G_NONE) return false;
                int idx = ev.findPointerIndex(activeId);
                if (idx < 0) return true;
                float x = ev.getX(idx), y = ev.getY(idx);
                if (gesture == G_SINGLE) {
                    float dx = x - downX, dy = y - downY;
                    float dist = (float) Math.hypot(dx, dy);
                    lastX = x;
                    lastY = y;
                    if (mode == MODE_POINTER) {
                        syncCursorTo(x, y, true);
                        if (dist > touchSlop) moved = true;
                    } else {
                        if (leftDown) {
                            syncCursorTo(x, y, true);
                        } else if (!longFired && dist > touchSlop) {
                            cancelLongPressTask();
                            moved = true;
                            if (syncCursorTo(x, y, true)) {
                                sendButton(1, true);
                                session.haptic();
                            }
                        } else if (longFired) {
                            syncCursorTo(x, y, true);
                        } else if (dist > touchSlop * 0.5f) {
                            moved = true;
                        }
                    }
                    invalidate();
                    return true;
                }
                if (gesture == G_TWO_PENDING || gesture == G_SCALE || gesture == G_PAN || gesture == G_SCROLL) {
                    int i1 = ev.findPointerIndex(secondId);
                    if (i1 < 0) {
                        twoCandidate = false;
                        return true;
                    }
                    float x1 = ev.getX(i1), y1 = ev.getY(i1);
                    float midX = (x + x1) / 2f;
                    float midY = (y + y1) / 2f;
                    float dist = (float) Math.hypot(x1 - x, y1 - y);
                    if (gesture == G_TWO_PENDING) {
                        float midMove = (float) Math.hypot(midX - twoStartMidX, midY - twoStartMidY);
                        if (midMove > touchSlop) twoCandidate = false;
                        if (Math.abs(dist - twoDownDist) > Math.max(Ui.dp(getContext(), 16), twoDownDist * 0.14f)) {
                            gesture = G_SCALE;
                            twoCandidate = false;
                            baseZoom = zoom;
                        } else if (midMove > touchSlop) {
                            twoCandidate = false;
                            if (zoom > 1.01f) {
                                gesture = G_PAN;
                            } else {
                                gesture = G_SCROLL;
                                wheelAccum = 0f;
                            }
                        }
                        twoLastMidX = midX;
                        twoLastMidY = midY;
                    }
                    if (gesture == G_SCALE) {
                        float ratio = dist / twoDownDist;
                        applyZoomAround(baseZoom * ratio, midX, midY);
                    } else if (gesture == G_PAN) {
                        panX += midX - twoLastMidX;
                        panY += midY - twoLastMidY;
                        computeContent();
                        invalidate();
                    } else if (gesture == G_SCROLL) {
                        wheelAccum += (midY - twoLastMidY);
                        float step = Ui.dp(getContext(), 26);
                        while (Math.abs(wheelAccum) >= step) {
                            int sign = wheelAccum > 0 ? 1 : -1;
                            sendWheel(sign * 120);
                            wheelAccum -= sign * step;
                        }
                    }
                    twoLastMidX = midX;
                    twoLastMidY = midY;
                    return true;
                }
                return true;
            }
            case MotionEvent.ACTION_POINTER_UP: {
                int upId = ev.getPointerId(ev.getActionIndex());
                if (upId == secondId) secondId = -1;
                return true;
            }
            case MotionEvent.ACTION_UP: {
                if (gesture == G_NONE) return false;
                cancelLongPressTask();
                if (gesture == G_SINGLE) {
                    long elapsed = System.currentTimeMillis() - downTime;
                    if (leftDown) {
                        syncCursorTo(ev.getX(), ev.getY(), true);
                        sendButton(1, false);
                    } else if (!moved && elapsed < 300) {
                        if (mode == MODE_POINTER) syncCursorTo(ev.getX(), ev.getY(), true);
                        else syncCursorTo(downX, downY, true);
                        sendButton(1, true);
                        sendButton(1, false);
                        session.haptic();
                    } else if (longFired) {
                        sendButton(1, false);
                    }
                } else if (gesture == G_TWO_PENDING && twoCandidate) {
                    long elapsed = System.currentTimeMillis() - twoDownTime;
                    float move = (float) Math.hypot(twoLastMidX - twoStartMidX, twoLastMidY - twoStartMidY);
                    if (elapsed < 300 && move < touchSlop) {
                        if (mode == MODE_TOUCH) syncCursorTo(twoStartMidX, twoStartMidY, true);
                        sendButton(2, true);
                        sendButton(2, false);
                        session.haptic();
                    }
                }
                resetGesture();
                return true;
            }
            case MotionEvent.ACTION_CANCEL: {
                resetGesture();
                return true;
            }
            default:
                return true;
        }
    }

    private void resetGesture() {
        cancelLongPressTask();
        if (leftDown) {
            sendButton(1, false);
        }
        gesture = G_NONE;
        activeId = -1;
        secondId = -1;
        moved = false;
        longFired = false;
        twoCandidate = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        resetGesture();
        super.onDetachedFromWindow();
    }
}

