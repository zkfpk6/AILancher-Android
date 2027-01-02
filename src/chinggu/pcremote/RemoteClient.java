package chinggu.pcremote;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * 一条到电脑的原生连接：WebSocket → E2E 握手 → 解密屏幕帧 / 发送输入。
 * 所有网络与解码都在后台线程，回调统一投递到主线程。
 */
final class RemoteClient {
    interface Listener {
        void onConnecting(String label);
        void onReady(String hostLabel);
        void onRetry(String label);
        void onFatal(String message);
        void onStatus(String host, int width, int height, int fps, boolean adaptive);
        void onFrame(Bitmap bmp, int width, int height);
        void onStats(double fps, int rttMs, long frames);
        void onToast(String message);
    }

    private final Target target;
    private final String code;
    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());

    private final Object sendLock = new Object();
    private final java.util.concurrent.LinkedBlockingQueue<JSONObject> outbox =
            new java.util.concurrent.LinkedBlockingQueue<JSONObject>();
    private volatile Ws ws;
    private volatile E2e e2e;
    private volatile boolean ready;
    private volatile boolean stopped;
    private volatile boolean fatal;
    private volatile Thread worker;
    private volatile Thread pinger;
    private volatile boolean reconnectRequested;

    private volatile long lastPingAt;
    private volatile int rtt = -1;
    private long frames;
    private long statStart = System.currentTimeMillis();
    private long lastBinLog;
    private long lastFrameLog;
    private final SessionStreamSettings settings;
    private boolean preview;
    private int previewHeight = 360;
    private int previewFps = 30;
    private int adaptDown;
    private int adaptUp;
    private long adaptCoolUntil;
    private String hostName = "";
    private volatile String activeEndpoint = "";

    RemoteClient(Context ctx, Target target, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.target = target;
        this.code = target.code;
        this.listener = listener;
        this.settings = SessionStreamSettings.load(this.ctx);
    }

    SessionStreamSettings streamSettings() { return settings; }
    int rtt() { return rtt; }
    boolean isReady() { return ready; }
    String currentEndpoint() { return activeEndpoint; }

    /** 远程页内手动选端点：断开当前画面连接并按指定地址重连；不写 Prefs。 */
    void switchEndpoint(String endpoint) {
        EndpointSelector.setManual(endpoint);
        reconnectRequested = true;
        closeSocket();
        Thread w = worker;
        if (w != null) w.interrupt();
    }

    void start() {
        Thread sender = new Thread(new Runnable() {
            @Override public void run() { sendLoop(); }
        }, "remote-send");
        sender.setDaemon(true);
        sender.start();
        worker = new Thread(new Runnable() {
            @Override public void run() {
                loop();
            }
        }, "remote-client");
        worker.start();
    }

    private void sendLoop() {
        while (!stopped) {
            JSONObject o;
            try {
                o = outbox.take();
            } catch (InterruptedException e) {
                break;
            }
            E2e s = e2e;
            Ws w = ws;
            if (s == null || w == null || !ready) continue;
            try {
                synchronized (sendLock) {
                    byte[] sealed = s.seal(E2e.encodeJson(o));
                    w.sendBinary(sealed);
                }
            } catch (Exception e) {
                android.util.Log.w("PCRemote", "send: " + e, e);
            }
        }
    }

    void stop() {
        stopped = true;
        closeSocket();
        Thread w = worker;
        if (w != null) w.interrupt();
        stopPinger();
    }

    /* ------------------------------------------------------------ 连接循环 */

    private void loop() {
        int backoff = 800;
        while (!stopped && !fatal) {
            if (reconnectRequested) {
                reconnectRequested = false;
                backoff = 800;
            }
            EndpointSelector.Pick pick = EndpointSelector.pick(ctx, target);
            if (pick == null) {
                // 不能 break：EasyTier/直连地址会随电脑休眠、网卡切换而暂时消失，
                // 以前这里直接退出重连线程，用户看到的就是「连过一次后永远黑着」。
                postRetry("没有可用地址，正在重试…");
                try {
                    Thread.sleep(backoff);
                } catch (InterruptedException ignored) {
                    if (stopped) break;
                }
                backoff = Math.min((int) Math.round(backoff * 1.6), 5000);
                continue;
            }
            postConnecting("自动选择端点：" + pick.stateLabel());
            activeEndpoint = pick.endpoint.label();
            Ws conn = null;
            boolean hadReady = false;
            try {
                conn = Ws.connect(target, pick.endpoint, 8000);
                Prefs.noteEndpoint(ctx, target.url, pick.endpoint.label(), pick.latencyMs);
                if (stopped) { conn.close(); break; }
                if (reconnectRequested) { conn.close(); continue; }
                ws = conn;
                final E2e session = new E2e();
                e2e = session;
                ready = false;
                conn.setHandler(new Ws.Handler() {
                    @Override public void onText(String text) {
                        handleText(session, text);
                    }
                    @Override public void onBinary(byte[] data) {
                        handleBinary(session, data);
                    }
                    @Override public void onClose(String reason) {
                        // readLoop 返回后统一处理重连
                    }
                });
                conn.sendText(session.hi(code));
                startHandshakeWatchdog(conn, session);
                conn.readLoop();
            } catch (Exception e) {
                if (!stopped && !fatal) {
                    String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                    android.util.Log.w("PCRemote", "connect: " + msg, e);
                    if (msg.startsWith("电脑拒绝")) {
                        postToast(msg);
                    }
                }
            } finally {
                hadReady = ready;
                ws = null;
                e2e = null;
                ready = false;
                outbox.clear();
                stopPinger();
                if (conn != null) conn.close();
            }
            if (stopped || fatal) break;
            if (hadReady) backoff = 800;
            if (reconnectRequested) {
                reconnectRequested = false;
                backoff = 800;
                continue;
            }
            postRetry(hostName.isEmpty() ? "连接中断，重连中…" : "与 " + hostName + " 的连接中断，重连中…");
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException ignored) {
                if (stopped) break;
                backoff = 800;
                continue;
            }
            backoff = Math.min((int) Math.round(backoff * 1.6), 5000);
        }
    }

    private void startHandshakeWatchdog(final Ws conn, final E2e session) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                try { Thread.sleep(12000); } catch (InterruptedException ignored) { return; }
                if (!session.isReady() && conn == ws) {
                    postToast("握手超时：检查 Windows 端远程控制是否开启、网络是否互通");
                    conn.close();
                }
            }
        }, "hs-watchdog");
        t.setDaemon(true);
        t.start();
    }

    private void handleText(E2e session, String text) {
        JSONObject m;
        try {
            m = new JSONObject(text);
        } catch (Exception e) {
            return;
        }
        String t = m.optString("t", "");
        if (session.isReady()) return;
        try {
            if ("hi".equals(t)) {
                String ok = session.acceptHi(m, code);
                synchronized (sendLock) {
                    Ws w = ws;
                    if (w != null) w.sendText(ok);
                }
                session.markReady();
                ready = true;
                startPinger();
                // 手机侧决定画面参数：连上就把当前选择（默认自适应 720p·30）下发给电脑。
                adaptDown = 0;
                adaptUp = 0;
                adaptCoolUntil = System.currentTimeMillis() + 3000;
                sendStream();
                final String label = hostName.isEmpty() ? target.display : hostName;
                main.post(new Runnable() {
                    @Override public void run() {
                        listener.onReady(label);
                        listener.onToast("端到端加密已就绪 🔒");
                    }
                });
            } else if ("err".equals(t)) {
                session.handleErr(m, code);
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "握手失败" : e.getMessage();
            android.util.Log.w("PCRemote", "handshake: " + msg, e);
            if ("pairing-replaced".equals(msg)) {
                fatal = true;
                final String f = "配对链接已更换，请用 Windows 端当前的二维码重新配对";
                main.post(new Runnable() {
                    @Override public void run() { listener.onFatal(f); }
                });
                closeSocket();
            } else if ("auth-failed".equals(msg)) {
                fatal = true;
                final String f = "配对链接无效（或已在 Windows 端重置）";
                main.post(new Runnable() {
                    @Override public void run() { listener.onFatal(f); }
                });
                closeSocket();
            } else {
                postToast(msg);
                closeSocket();
            }
        }
    }

    private void handleBinary(E2e session, byte[] data) {
        // 诊断日志每秒最多一条：帧率 60fps 时逐帧打日志会拖慢解码线程、刷爆 logcat。
        long logNow = System.currentTimeMillis();
        if (logNow - lastBinLog >= 1000) {
            lastBinLog = logNow;
            android.util.Log.i("AILB", "bin=" + (data == null ? -1 : data.length));
        }
        if (!session.isReady()) return;
        byte[] plain;
        try {
            plain = session.open(data);
        } catch (Exception e) {
            android.util.Log.w("AILB", "open: " + e);
            return;
        }
        if (plain == null) {
            android.util.Log.i("AILB", "replay");
            return;
        }
        E2e.Inner inner;
        try {
            inner = E2e.decodeInner(plain);
        } catch (Exception e) {
            android.util.Log.w("AILB", "inner: " + e);
            return;
        }
        JSONObject f = inner.json;
        String t = f.optString("t", "");
        if ("addrs".equals(t)) {
            JSONArray arr = f.optJSONArray("e");
            if (arr == null) return;
            List<String> eps = new ArrayList<String>();
            for (int i = 0; i < arr.length(); i++) {
                String ep = arr.optString(i, "");
                if (!ep.isEmpty()) eps.add(ep);
            }
            int port = f.optInt("port", target.endpoints.isEmpty() ? 51820 : target.endpoints.get(0).port);
            target.updateEndpoints(eps, port);
            Prefs.updateEndpoints(ctx, target.url, eps, port);
            return;
        }
        if ("screen".equals(t)) {
            byte[] jpeg = inner.payload;
            if (jpeg == null || jpeg.length == 0) {
                Object b = f.opt("b");
                if (b instanceof byte[]) jpeg = (byte[]) b;
            }
            final int w = f.optInt("w", 0);
            final int h = f.optInt("h", 0);
            if (jpeg == null || w <= 0 || h <= 0) return;
            Bitmap bmp = null;
            try {
                bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.length);
            } catch (Exception ignored) { }
            if (bmp == null) return;
            if (logNow - lastFrameLog >= 1000) {
                lastFrameLog = logNow;
                android.util.Log.i("AILF", "jpeg=" + jpeg.length + " bmp=" + bmp.getWidth() + "x" + bmp.getHeight()
                        + " px=" + Integer.toHexString(bmp.getPixel(bmp.getWidth() / 2, bmp.getHeight() / 2))
                        + "," + Integer.toHexString(bmp.getPixel(bmp.getWidth() / 4, bmp.getHeight() / 4))
                        + " w=" + w + " h=" + h);
            }
            final Bitmap frame = bmp;
            frames++;
            long now = System.currentTimeMillis();
            if (now - statStart >= 1000) {
                final double fps = frames * 1000.0 / (now - statStart);
                final long total = frames;
                frames = 0;
                statStart = now;
                final int r = rtt;
                maybeAdapt(fps, r);
                main.post(new Runnable() {
                    @Override public void run() { listener.onStats(fps, r, total); }
                });
            }
            main.post(new Runnable() {
                @Override public void run() { listener.onFrame(frame, w, h); }
            });
        } else if ("status".equals(t)) {
            String host = f.optString("host", "");
            if (!host.isEmpty()) hostName = host;
            final String hostFinal = hostName;
            final int w = f.optInt("width", 0);
            final int h = f.optInt("height", 0);
            final int fps = f.optInt("fps", 0);
            final boolean adaptive = f.optBoolean("adaptive", settings.adaptive);
            main.post(new Runnable() {
                @Override public void run() { listener.onStatus(hostFinal, w, h, fps, adaptive); }
            });
        } else if ("pong".equals(t)) {
            long sent = lastPingAt;
            if (sent > 0) rtt = (int) Math.max(1, System.currentTimeMillis() - sent);
        }
    }

    private void startPinger() {
        stopPinger();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (!stopped && ready) {
                    // 先测一次再睡：否则首屏 5 秒内延迟一直显示「—」。
                    lastPingAt = System.currentTimeMillis();
                    JSONObject o = new JSONObject();
                    try {
                        o.put("t", "ping");
                        o.put("ts", System.currentTimeMillis());
                        sendJson(o);
                    } catch (Exception ignored) { }
                    try {
                        Thread.sleep(5000);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            }
        }, "remote-ping");
        t.setDaemon(true);
        pinger = t;
        t.start();
    }

    private void stopPinger() {
        Thread p = pinger;
        pinger = null;
        if (p != null) p.interrupt();
    }

    private void closeSocket() {
        Ws w = ws;
        if (w != null) w.close();
    }

    /* ------------------------------------------------------------ 发送输入 */

    private void sendJson(JSONObject o) {
        if (!ready) return;
        outbox.offer(o);
    }

    void pointer(float x, float y, int button, boolean down) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "pointer");
            o.put("x", clamp(x));
            o.put("y", clamp(y));
            if (down) {
                o.put("b", button);
                o.put("down", true);
            }
            sendJson(o);
        } catch (Exception ignored) { }
    }

    void pointerMove(float x, float y) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "pointer");
            o.put("x", clamp(x));
            o.put("y", clamp(y));
            sendJson(o);
        } catch (Exception ignored) { }
    }

    void pointerUp(float x, float y, int button) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "pointer");
            o.put("x", clamp(x));
            o.put("y", clamp(y));
            o.put("b", button);
            o.put("down", false);
            sendJson(o);
        } catch (Exception ignored) { }
    }

    void wheel(int dy) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "wheel");
            o.put("dy", dy);
            sendJson(o);
        } catch (Exception ignored) { }
    }

    void key(int code, int mods, boolean down) {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "key");
            o.put("code", code);
            o.put("mods", mods);
            o.put("down", down);
            sendJson(o);
        } catch (Exception ignored) { }
    }

    void tapKey(int code, int mods) {
        key(code, mods, true);
        key(code, mods, false);
    }

    void text(String s) {
        if (s == null || s.isEmpty()) return;
        try {
            JSONObject o = new JSONObject();
            o.put("t", "text");
            o.put("s", s);
            sendJson(o);
        } catch (Exception ignored) { }
    }

    /** 手机侧修改画面参数（自适应 / 固定分辨率 / 帧率 / 目标码率）：立即保存并下发给电脑。 */
    void setStream(boolean adaptive, int height, int fps, int kbps) {
        preview = false;
        settings.adaptive = adaptive;
        settings.height = SessionStreamSettings.normalizeHeight(height);
        settings.fps = SessionStreamSettings.normalizeFps(fps);
        settings.kbps = Math.max(0, kbps);
        if (adaptive) settings.ladderIndex = SessionStreamSettings.nearestLadder(settings.height, settings.fps);
        settings.save(ctx);
        adaptDown = 0;
        adaptUp = 0;
        adaptCoolUntil = System.currentTimeMillis() + 2500;
        sendStream();
    }

    void setStream(boolean adaptive, int height, int fps) {
        setStream(adaptive, height, fps, settings.kbps);
    }

    /** 只用于遥控页的低清预览：固定 360p / 30fps，不写入全局画面设置，不影响全屏画质。 */
    void previewMode(int height, int fps) {
        preview = true;
        previewHeight = 360;
        previewFps = 30;
        settings.adaptive = false;
        settings.height = 360;
        settings.fps = 30;
        if (ready) sendStream();
    }

    /** 连接后再次下发预览参数（仅用于兼容旧服务端只接受首帧 stream 的情况）。 */
    void previewStream(int height, int fps) {
        preview = true;
        settings.adaptive = false;
        settings.height = 360;
        settings.fps = 30;
        sendStream();
    }

    private void sendStream() {
        try {
            JSONObject o = new JSONObject();
            o.put("t", "stream");
            o.put("adaptive", preview ? false : settings.adaptive);
            o.put("height", preview ? previewHeight : ScreenActivity.resolveHeight(settings.kbps, settings.height));
            o.put("fps", preview ? previewFps : settings.fps);
            o.put("kbps", preview ? 0 : settings.kbps);
            o.put("preview", preview);
            android.util.Log.d("PCRemote", "stream preview=" + preview + " h=" + (preview ? previewHeight : settings.height) + " fps=" + (preview ? previewFps : settings.fps));
            sendJson(o);
        } catch (Exception ignored) { }
    }

    /**
     * 自适应（手机侧决策）：根据实测接收帧率和 ping RTT 在阶梯里缓慢升降档；
     * 切换后冷却 4 秒并立即把新的 height/fps 下发给电脑。
     */
    private void maybeAdapt(double actualFps, int rttMs) {
        if (!settings.adaptive || !ready) return;
        long now = System.currentTimeMillis();
        if (now < adaptCoolUntil) return;
        double ratio = actualFps / Math.max(1, settings.fps);
        // 只有“网络侧证据”才降档：RTT 明显变差，或帧率腰斩且延迟已经偏高。
        // 本机抓屏能力不足（例如软件 GDI 只有 ~12fps）不能当成网络差，否则会一路降到 360p15。
        boolean bad = (rttMs > 0 && rttMs > 180) || (ratio < 0.45 && rttMs >= 60);
        boolean good = rttMs > 0 && rttMs <= 90 && ratio >= 0.85;
        if (bad) {
            adaptDown++;
            adaptUp = 0;
        } else if (good) {
            adaptUp++;
            adaptDown = 0;
        } else {
            adaptDown = 0;
            adaptUp = 0;
        }
        int next = settings.ladderIndex;
        final int floor = 2; // 全屏自适应不落到 360p15/360p30，最低 540p30
        if (adaptDown >= 2 && settings.ladderIndex > floor) {
            next = settings.ladderIndex - 1;
        } else if (adaptUp >= 5 && settings.ladderIndex < SessionStreamSettings.LADDER.length - 1) {
            next = settings.ladderIndex + 1;
        }
        if (next != settings.ladderIndex) {
            settings.ladderIndex = next;
            settings.applyLadder();
            settings.save(ctx);
            adaptDown = 0;
            adaptUp = 0;
            adaptCoolUntil = now + 4000;
            sendStream();
        }
    }

    private static float clamp(float v) {
        return Math.max(0f, Math.min(1f, v));
    }

    /* ------------------------------------------------------------ 主线程投递 */

    private void postConnecting(final String label) {
        main.post(new Runnable() {
            @Override public void run() { listener.onConnecting(label); }
        });
    }

    private void postRetry(final String label) {
        main.post(new Runnable() {
            @Override public void run() { listener.onRetry(label); }
        });
    }

    private void postToast(final String msg) {
        main.post(new Runnable() {
            @Override public void run() { listener.onToast(msg); }
        });
    }
}
