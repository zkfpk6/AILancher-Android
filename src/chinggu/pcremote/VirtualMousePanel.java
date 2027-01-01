package chinggu.pcremote;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

/**
 * 网易 UU 远程「屏幕触控 + 虚拟鼠标」浮层 1:1 复刻。
 *
 * <p>尺寸与分区来自 MuMu 内 UU 真机会话的 uiautomator 实测（1440×2560 / density 4）：
 * 收起态是右侧 30dp 深色鼠标球；点开后是 108×121dp 浅蓝面板，右边缘留 24dp 给关闭键。
 * 面板由上半 108×70 的左右键、下半 108×51 的掌托、中央 28×36 滚轮和 28×28 中键组成，
 * 填充 #DEEAFF、描边 #8A8D91 2dp；没有标题栏，没有方向键，没有自研的「拖动锁」。</p>
 *
 * <p>触摸只认面板和鼠标球，面板以外的区域返回 false，事件继续交给下面的 RemoteView，
 * 所以「屏幕触控」仍然可以直接点桌面；虚拟鼠标只是叠加的一组实体鼠标键。</p>
 */
final class VirtualMousePanel extends FrameLayout {

    private static final int MODE_NONE = 0;
    private static final int MODE_LEFT = 1;
    private static final int MODE_RIGHT = 2;
    private static final int MODE_SCROLL = 3;
    private static final int MODE_MIDDLE = 4;
    private static final int MODE_PAD = 5;

    private final RemoteView remote;
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint seam = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glyph = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint white = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ballPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint xFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    private boolean expanded;
    private float panelTop;
    private float bodyLeft;
    private float bodyW;
    private float bodyH;
    private float topH;
    private float trayH;
    private float gap;
    private float ballCx, ballCy, ballR;

    private int mode = MODE_NONE;
    private float lastX, lastY, wheelAcc;
    private boolean moved;

    VirtualMousePanel(Context c, RemoteView remote) {
        super(c);
        this.remote = remote;
        setWillNotDraw(false);
        setClipChildren(false);
        setClipToPadding(false);
        fill.setColor(RemoteTheme.VM_PANEL_FILL);
        fill.setStyle(Paint.Style.FILL);
        stroke.setColor(RemoteTheme.VM_PANEL_STROKE);
        stroke.setStyle(Paint.Style.STROKE);
        stroke.setStrokeWidth(Ui.dp(c, 2));
        seam.setColor(RemoteTheme.VM_PANEL_STROKE);
        seam.setStyle(Paint.Style.STROKE);
        seam.setStrokeWidth(Ui.dp(c, 2));
        glyph.setColor(RemoteTheme.VM_PANEL_GLYPH);
        glyph.setStyle(Paint.Style.STROKE);
        glyph.setStrokeWidth(Ui.dp(c, 2));
        glyph.setStrokeCap(Paint.Cap.ROUND);
        white.setColor(RemoteTheme.VM_INNER_WHITE);
        white.setStyle(Paint.Style.STROKE);
        white.setStrokeWidth(Ui.dp(c, 1));
        ballPaint.setColor(RemoteTheme.VM_BALL);
        ballPaint.setStyle(Paint.Style.FILL);
        xFill.setColor(RemoteTheme.VM_PANEL_X);
        xFill.setStyle(Paint.Style.FILL);
        setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setExpanded(false);
    }

    /** UU 开关刚打开时先给一个鼠标球，点一下才展开面板。 */
    void setExpanded(boolean on) {
        expanded = on;
        invalidate();
        if (!on) {
            mode = MODE_NONE;
            // 收起时如果还按着键，先松开，避免 PC 端停在按下状态。
            remote.mouseUp(1);
            remote.mouseUp(2);
            remote.mouseUp(3);
        }
    }

    boolean isExpanded() { return expanded; }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float d = getResources().getDisplayMetrics().density;
        bodyW = 108 * d;
        bodyH = 121 * d;
        topH = 70 * d;
        trayH = 51 * d;
        gap = 24 * d;
        panelTop = h * 0.472f;
        // 不要压到底部工具条（58dp）上。
        panelTop = Math.min(panelTop, h - 58 * d - bodyH - 8 * d);
        bodyLeft = w - gap - bodyW;
        ballR = 15 * d;
        ballCx = w - 21 * d;
        ballCy = panelTop + 111 * d;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (bodyW <= 0) return;
        if (!expanded) {
            drawBall(canvas);
            return;
        }
        drawPanel(canvas);
        drawClose(canvas);
    }

    private void drawPanel(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float l = bodyLeft, t = panelTop;
        float seamX = l + bodyW / 2f;
        float seamBottom = t + 68 * d;

        // 掌托先画，随后上半块压住它的上沿，和 UU 的 2dp 叠压一致。
        float[] trayR = {0, 0, 0, 0, 21 * d, 21 * d, 21 * d, 21 * d};
        roundRect(canvas, new RectF(l, t + 68 * d, l + bodyW, t + 68 * d + trayH), trayR, fill, stroke);

        float[] topR = {40 * d, 40 * d, 40 * d, 40 * d, 0, 0, 0, 0};
        roundRect(canvas, new RectF(l, t, l + bodyW, t + topH), topR, fill, stroke);

        // 左右键中间的分缝：UU 是一条 2dp 竖线，滚轮/中键正好盖在中间。
        canvas.drawLine(seamX, t, seamX, seamBottom, seam);

        // 中央滚轮 28×36，y=11dp。
        float sx = l + 40 * d, sy = t + 11 * d, sw = 28 * d, sh = 36 * d;
        float[] sr = {7 * d, 7 * d, 7 * d, 7 * d, 7 * d, 7 * d, 7 * d, 7 * d};
        roundRect(canvas, new RectF(sx, sy, sx + sw, sy + sh), sr, fill, stroke);
        roundRect(canvas, new RectF(sx + 1.5f * d, sy + 1.5f * d, sx + sw - 1.5f * d,
                sy + sh - 1.5f * d), sr, null, white);
        drawArrow(canvas, sx + sw / 2f, sy + 10.5f * d, true);
        drawArrow(canvas, sx + sw / 2f, sy + 25.5f * d, false);

        // 中键 28×28，y=55dp，里面是两横。
        float mx = l + 40 * d, my = t + 55 * d, mw = 28 * d, mh = 28 * d;
        roundRect(canvas, new RectF(mx, my, mx + mw, my + mh), sr, fill, stroke);
        roundRect(canvas, new RectF(mx + 1.5f * d, my + 1.5f * d, mx + mw - 1.5f * d,
                my + mh - 1.5f * d), sr, null, white);
        canvas.drawLine(mx + 9 * d, my + 11 * d, mx + 19 * d, my + 11 * d, glyph);
        canvas.drawLine(mx + 9 * d, my + 17 * d, mx + 19 * d, my + 17 * d, glyph);
    }

    private void drawArrow(Canvas canvas, float cx, float cy, boolean up) {
        float d = getResources().getDisplayMetrics().density;
        Path p = new Path();
        if (up) {
            p.moveTo(cx, cy - 2.6f * d);
            p.lineTo(cx - 4.5f * d, cy + 2.4f * d);
            p.lineTo(cx + 4.5f * d, cy + 2.4f * d);
        } else {
            p.moveTo(cx, cy + 2.6f * d);
            p.lineTo(cx - 4.5f * d, cy - 2.4f * d);
            p.lineTo(cx + 4.5f * d, cy - 2.4f * d);
        }
        p.close();
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(RemoteTheme.VM_PANEL_GLYPH);
        f.setStyle(Paint.Style.FILL);
        canvas.drawPath(p, f);
    }

    private void drawClose(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        float cx = getWidth() - 12 * d;
        float cy = panelTop + 12 * d;
        Paint x = new Paint(Paint.ANTI_ALIAS_FLAG);
        x.setColor(RemoteTheme.VM_PANEL_GLYPH);
        x.setStyle(Paint.Style.STROKE);
        x.setStrokeWidth(2 * d);
        x.setStrokeCap(Paint.Cap.ROUND);
        float k = 4 * d;
        canvas.drawLine(cx - k, cy - k, cx + k, cy + k, x);
        canvas.drawLine(cx + k, cy - k, cx - k, cy + k, x);
    }

    private void drawBall(Canvas canvas) {
        float d = getResources().getDisplayMetrics().density;
        canvas.drawCircle(ballCx, ballCy, ballR, ballPaint);
        // 白色小鼠剪影：椭圆机身 + 中缝。
        RectF body = new RectF(ballCx - 4.2f * d, ballCy - 7 * d,
                ballCx + 4.2f * d, ballCy + 6.2f * d);
        Paint w = new Paint(Paint.ANTI_ALIAS_FLAG);
        w.setColor(RemoteTheme.VM_BALL_ICON);
        w.setStyle(Paint.Style.FILL);
        canvas.drawOval(body, w);
        Paint cut = new Paint(Paint.ANTI_ALIAS_FLAG);
        cut.setColor(RemoteTheme.VM_BALL_CUT);
        cut.setStyle(Paint.Style.STROKE);
        cut.setStrokeWidth(1.1f * d);
        canvas.drawLine(ballCx, body.top + 1.2f * d, ballCx, body.top + 4.2f * d, cut);
    }

    private void roundRect(Canvas canvas, RectF r, float[] radii, Paint f, Paint s) {
        path.reset();
        path.addRoundRect(r, radii, Path.Direction.CW);
        if (f != null) canvas.drawPath(path, f);
        if (s != null) canvas.drawPath(path, s);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        float x = ev.getX(), y = ev.getY();
        int action = ev.getActionMasked();
        if (!expanded) {
            if (action == MotionEvent.ACTION_DOWN) {
                if (Math.hypot(x - ballCx, y - ballCy) <= ballR + Ui.dp(getContext(), 8)) {
                    setExpanded(true);
                    performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                    return true;
                }
                return false;
            }
            return false;
        }

        if (action == MotionEvent.ACTION_DOWN) {
            lastX = x;
            lastY = y;
            wheelAcc = 0;
            moved = false;
            float d = getResources().getDisplayMetrics().density;
            float lx = x - bodyLeft, ly = y - panelTop;
            float closeX = getWidth() - 12 * d, closeY = panelTop + 12 * d;

            if (Math.hypot(x - closeX, y - closeY) <= 14 * d) {
                mode = MODE_NONE;
                return true;
            }
            if (lx >= 40 * d && lx <= 68 * d && ly >= 11 * d && ly <= 47 * d) {
                mode = MODE_SCROLL;
                return true;
            }
            if (lx >= 40 * d && lx <= 68 * d && ly >= 55 * d && ly <= 83 * d) {
                mode = MODE_MIDDLE;
                remote.mouseDown(3);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                return true;
            }
            if (ly >= 0 && ly <= topH && lx >= 0 && lx <= bodyW) {
                if (lx < bodyW / 2f) {
                    mode = MODE_LEFT;
                    remote.mouseDown(1);
                } else {
                    mode = MODE_RIGHT;
                    remote.mouseDown(2);
                }
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                return true;
            }
            if (ly >= 68 * d && ly <= bodyH && lx >= 0 && lx <= bodyW) {
                mode = MODE_PAD;
                return true;
            }
            return false;
        }

        if (mode == MODE_NONE) {
            if (action == MotionEvent.ACTION_UP
                    && Math.hypot(x - (getWidth() - 12 * getResources().getDisplayMetrics().density),
                    y - (panelTop + 12 * getResources().getDisplayMetrics().density)) <= 14 * getResources().getDisplayMetrics().density) {
                setExpanded(false);
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
            return true;
        }

        if (action == MotionEvent.ACTION_MOVE) {
            float dx = x - lastX, dy = y - lastY;
            lastX = x;
            lastY = y;
            if (Math.abs(dx) + Math.abs(dy) > Ui.dp(getContext(), 2)) moved = true;
            if (mode == MODE_LEFT || mode == MODE_PAD) {
                float span = Math.max(1f, getWidth() * 0.72f);
                remote.mouseMoveBy(dx / span, dy / span);
            } else if (mode == MODE_RIGHT) {
                // 右键不跟着滑：UU 的右键只负责按下/抬起，滑动交给左键和掌托。
            } else if (mode == MODE_SCROLL) {
                wheelAcc += dy;
                float step = Ui.dp(getContext(), 9);
                while (Math.abs(wheelAcc) >= step) {
                    int notch = wheelAcc > 0 ? 120 : -120;
                    remote.wheelBy(notch);
                    wheelAcc -= wheelAcc > 0 ? step : -step;
                }
            }
            return true;
        }

        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (mode == MODE_LEFT) remote.mouseUp(1);
            else if (mode == MODE_RIGHT) remote.mouseUp(2);
            else if (mode == MODE_MIDDLE) remote.mouseUp(3);
            if (mode == MODE_LEFT && !moved) {
                // down+up 就是一次左键单击，不需要额外 click。
            }
            mode = MODE_NONE;
            return true;
        }
        return true;
    }

    @Override
    public boolean performClick() {
        super.performClick();
        return true;
    }
}
