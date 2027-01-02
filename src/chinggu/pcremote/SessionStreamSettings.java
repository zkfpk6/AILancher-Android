package chinggu.pcremote;

import android.content.Context;

/**
 * 远程画面参数（手机侧自主配置，PC 只按这里下发的参数抓屏推流）。
 *
 * 可选帧率：15 / 30 / 45 / 60 / 90 / 120 / 144 fps；预设画质：自动 / 省流 3M / 高清 8M / 超清 14M / 原画 30M；
 * 自定义码率 500 kbps–30 Mbps（步进 500）；实际编码高度由码率换算 resolveHeight。
 * 自适应阶梯：由手机根据实测帧率和延迟在阶梯里升降档（默认关闭，用户在会话「显示」页开启）。
 * 所有远程画面参数只在全屏会话的「操作 → 显示」页调整，设置页不提供远程桌面设置。
 */
final class SessionStreamSettings {
    static final int[] FPS_OPTIONS = {15, 30, 45, 60, 90, 120, 144};
    static final int[] HEIGHT_OPTIONS = {360, 540, 720, 1080};
    static final int DEFAULT_HEIGHT = 720;
    static final int DEFAULT_FPS = 30;

    /** 自适应阶梯：按像素吞吐从小到大排列（分辨率×帧率）。 */
    static final int[][] LADDER = {
            {360, 15},
            {360, 30},
            {540, 30},
            {720, 30},
            {720, 45},
            {720, 60},
            {1080, 30},
            {1080, 45},
            {1080, 60},
    };
    static final int DEFAULT_LADDER = 3; // 720p · 30fps

    boolean adaptive;
    int height;
    int fps;
    int ladderIndex;
    /** 目标码率上限（kbps）；0 = 不由手机侧限制，按分辨率给固定 JPEG 质量。 */
    int kbps;

    private SessionStreamSettings() {}

    static SessionStreamSettings load(Context c) {
        SessionStreamSettings s = new SessionStreamSettings();
        s.adaptive = Prefs.streamAdaptive(c);
        s.height = normalizeHeight(Prefs.streamHeight(c));
        s.fps = normalizeFps(Prefs.streamFps(c));
        s.ladderIndex = Prefs.streamLadder(c);
        s.kbps = Prefs.streamKbps(c);
        if (s.ladderIndex < 0 || s.ladderIndex >= LADDER.length) {
            s.ladderIndex = nearestLadder(s.height, s.fps);
        }
        if (s.adaptive) {
            s.height = LADDER[s.ladderIndex][0];
            s.fps = LADDER[s.ladderIndex][1];
        }
        return s;
    }

    void save(Context c) {
        Prefs.saveStream(c, adaptive, height, fps, ladderIndex, kbps);
    }

    void applyLadder() {
        ladderIndex = Math.max(0, Math.min(LADDER.length - 1, ladderIndex));
        height = LADDER[ladderIndex][0];
        fps = LADDER[ladderIndex][1];
    }

    static int nearestLadder(int height, int fps) {
        double target = Math.max(1, height) * Math.max(1, fps);
        int best = DEFAULT_LADDER;
        double bestDiff = Double.MAX_VALUE;
        for (int i = 0; i < LADDER.length; i++) {
            double v = LADDER[i][0] * (double) LADDER[i][1];
            double diff = Math.abs(Math.log(target / v));
            if (diff < bestDiff) {
                bestDiff = diff;
                best = i;
            }
        }
        return best;
    }

    static int normalizeHeight(int h) {
        int best = DEFAULT_HEIGHT;
        int diff = Integer.MAX_VALUE;
        for (int x : HEIGHT_OPTIONS) {
            int d = Math.abs(x - h);
            if (d < diff) { diff = d; best = x; }
        }
        return best;
    }

    static int normalizeFps(int f) {
        int best = DEFAULT_FPS;
        int diff = Integer.MAX_VALUE;
        for (int x : FPS_OPTIONS) {
            int d = Math.abs(x - f);
            if (d < diff) { diff = d; best = x; }
        }
        return best;
    }

    static int widthFor(int height) {
        return height * 16 / 9;
    }

    /** 底部按键条上的短标签：自适应只写“自适应/Adaptive”，固定写“720p·30”。 */
    String badge(Context c) {
        if (adaptive) return I18n.t(c, "自适应");
        return ScreenActivity.resolveHeight(kbps, height) + "p·" + fps;
    }

    /** 对话框/详情里的完整描述。 */
    String summary(Context c) {
        String mode = I18n.t(c, adaptive ? "自适应" : "固定");
        int realH = ScreenActivity.resolveHeight(kbps, height);
        return mode + " · " + realH + "p · " + fps + " fps" + (kbps > 0 ? " · " + (kbps / 1000.0) + "Mbps" : "")
                + "（" + widthFor(realH) + "×" + realH + "）";
    }
}
