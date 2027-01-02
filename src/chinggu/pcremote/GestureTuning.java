package chinggu.pcremote;

import android.content.Context;
import android.view.ViewConfiguration;

/**
 * 移植自 UU 远程 4.52.0 反编译源码 touch.tuning.GestureTuning。
 * 保留 UU 的灵敏度换算、点击判定与触摸阈值定义，供远程输入适配层调用。
 */
final class GestureTuning {
    static final int CLICK_TIME_MS = 300;

    private final int touchSlop;
    private final int halfTouchSlop;

    GestureTuning(Context c) {
        ViewConfiguration vc = ViewConfiguration.get(c);
        touchSlop = vc.getScaledTouchSlop();
        halfTouchSlop = touchSlop / 2;
    }

    int touchSlop() { return touchSlop; }
    int halfTouchSlop() { return halfTouchSlop; }

    boolean isWithinClickTime(long elapsedMs) {
        return elapsedMs >= 0 && elapsedMs < CLICK_TIME_MS;
    }

    static float scaleBySensitivity(float x, int sensitivity) {
        return Math.round(x * 0.9f * sensitivity / 100f + 0.1f * x);
    }
}
