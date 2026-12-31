package chinggu.pcremote;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * AILancher 手机控制台（F-26）的连接层。
 *
 * 和 RemoteClient 共用 Ws/E2e：WebSocket → E2E 握手 → 加密的 JSON 请求/响应。
 * 它不抓屏幕帧，只发 `ctl`（snapshot / service / logs / release-mem / kill）。
 */
final class ControlClient {
    interface Listener {
        void onState(String state, String detail);
        void onReady(String host);
        void onSnapshot(JSONObject snapshot);
        void onAddrs();
        void onFatal(String message);
        void onToast(String message);
    }

    interface Callback {
        void onResult(boolean ok, JSONObject data, String error);
    }

    private static final class Pending {
        Callback cb;
        long at;
        Pending(Callback cb) { this.cb = cb; this.at = System.currentTimeMillis(); }
    }

    private final Target target;
    private final String code;
    private final Context ctx;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Object sendLock = new Object();
    private final LinkedBlockingQueue<JSONObject> outbox = new LinkedBlockingQueue<JSONObject>();
    private final Map<Integer, Pending> pending = new HashMap<Integer, Pending>();

    private volatile Ws ws;
    private volatile E2e e2e;
    private volatile boolean ready;
    private volatile boolean stopped;
    private volatile boolean fatal;
    private volatile Thread worker;
    private volatile Thread pinger;
    private volatile boolean reconnectRequested;
    private volatile int nextId = 1;
    private volatile long lastPingAt;
    private volatile String hostName = "";
    private volatile int rtt = -1;
    private volatile String endpointLabel = "";
    private volatile long endpointLatency = -1;

    ControlClient(Context ctx, Target target, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.target = target;
        this.code = target.code;
        this.listener = listener;
    }

    boolean isReady() { return ready; }
    int rtt() { return rtt; }
    String hostName() { return hostName; }
    String currentEndpoint() { return endpointLabel; }
    long endpointLatency() { return endpointLatency; }

    /** 设置页手动选端点：立即断开当前连接，下一次循环强制用这个地址重连；不写 Prefs。 */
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
        }, "ctl-send");
        sender.setDaemon(true);
        sender.start();
        worker = new Thread(new Runnable() {
            @Override public void run() { loop(); }
        }, "ctl-client");
        worker.start();
    }

    void stop() {
        stopped = true;
        closeSocket();
        Thread w = worker;
        if (w != null) w.interrupt();
        stopPinger();
        synchronized (pending) { pending.clear(); }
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
                postState("offline", "没有可用地址");
                break;
            }
            endpointLabel = pick.endpoint.label();
            endpointLatency = pick.latencyMs;
            postState("connecting", "自动选择端点：" + pick.stateLabel());
            Ws conn = null;
            boolean hadReady = false;
            try {
                conn = Ws.connect(target, pick.endpoint, 8000);
                endpointLabel = pick.endpoint.label();
                endpointLatency = pick.latencyMs;
                Prefs.noteEndpoint(ctx, target.url, pick.endpoint.label(), pick.latencyMs);
                if (stopped) { conn.close(); break; }
                if (reconnectRequested) { conn.close(); continue; }
                ws = conn;
                final E2e session = new E2e();
                e2e = session;
                ready = false;
                conn.setHandler(new Ws.Handler() {
                    @Override public void onText(String text) { handleText(session, text); }
                    @Override public void onBinary(byte[] data) { handleBinary(session, data); }
                    @Override public void onClose(String reason) { }
                });
                conn.sendText(session.hi(code));
                startHandshakeWatchdog(conn, session);
                conn.readLoop();
            } catch (Exception e) {
                if (!stopped && !fatal) {
                    String msg = e.getMessage() == null ? e.toString() : e.getMessage();
                    android.util.Log.w("PCRemote", "ctl connect: " + msg, e);
                    if (msg.startsWith("电脑拒绝")) postToast(msg);
                }
            } finally {
                hadReady = ready;
                ws = null;
                e2e = null;
                ready = false;
                outbox.clear();
                failAll("连接已断开");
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
            postState("offline", hostName.isEmpty() ? "连接中断，重连中…" : "与 " + hostName + " 的连接中断，重连中…");
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException ignored) {
                if (stopped) break;
                // 手动切换端点会 interrupt；不退出循环，立刻重连。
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
        }, "ctl-hs");
        t.setDaemon(true);
        t.start();
    }

    private void handleText(E2e session, String text) {
        JSONObject m;
        try { m = new JSONObject(text); } catch (Exception e) { return; }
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
                main.post(new Runnable() {
                    @Override public void run() {
                        listener.onReady(hostName.isEmpty() ? target.display : hostName);
                        listener.onState("ready", "端到端加密已就绪");
                    }
                });
                snapshot();
            } else if ("err".equals(t)) {
                session.handleErr(m, code);
            }
        } catch (Exception e) {
            String msg = e.getMessage() == null ? "握手失败" : e.getMessage();
            if ("pairing-replaced".equals(msg)) fatal("配对链接已更换，请用 Windows 端当前的二维码重新配对");
            else if ("auth-failed".equals(msg)) fatal("配对链接无效（或已在 Windows 端重置）");
            else {
                postToast(msg);
                closeSocket();
            }
        }
    }

    private void handleBinary(E2e session, byte[] data) {
        if (!session.isReady()) return;
        byte[] plain;
        try { plain = session.open(data); } catch (Exception e) { return; }
        if (plain == null) return;
        E2e.Inner inner;
        try { inner = E2e.decodeInner(plain); } catch (Exception e) { return; }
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
            boolean changed = target.updateEndpoints(eps, port);
            Prefs.updateEndpoints(ctx, target.url, eps, port);
            if (changed) {
                main.post(new Runnable() {
                    @Override public void run() {
                        if (!stopped && !fatal) listener.onAddrs();
                    }
                });
            }
            return;
        }
        if ("ctl".equals(t)) {
            int id = f.optInt("id", -1);
            boolean ok = f.optBoolean("ok", false);
            JSONObject dataObj = f.optJSONObject("data");
            if (dataObj != null) stripNulls(dataObj);
            String error = f.optString("error", "");
            Pending p;
            synchronized (pending) { p = pending.remove(id); }
            if (p != null && p.cb != null) {
                final Callback cb = p.cb;
                final boolean okf = ok;
                final JSONObject df = dataObj;
                final String ef = error;
                main.post(new Runnable() {
                    @Override public void run() {
                        cb.onResult(okf, df, ef);
                    }
                });
            }
            if (ok && dataObj != null && "snapshot".equals(dataObj.optString("t", ""))) {
                final JSONObject snap = dataObj;
                main.post(new Runnable() {
                    @Override public void run() { listener.onSnapshot(snap); }
                });
            }
        } else if ("status".equals(t)) {
            String h = f.optString("host", "");
            if (!h.isEmpty()) hostName = h;
        } else if ("pong".equals(t)) {
            long sent = lastPingAt;
            if (sent > 0) rtt = (int) Math.max(1, System.currentTimeMillis() - sent);
        }
    }

    /* ------------------------------------------------------------ 请求 */

    /** 去掉 JSON null（PC 端 Option::None 序列化为 null；Android optString 会得到 "null"）。 */
    static void stripNulls(Object node) {
        if (node instanceof JSONObject) {
            JSONObject o = (JSONObject) node;
            java.util.List<String> drop = new java.util.ArrayList<String>();
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = o.opt(k);
                if (v == null || v == JSONObject.NULL) drop.add(k);
                else if (v instanceof JSONObject || v instanceof JSONArray) stripNulls(v);
            }
            for (String k : drop) o.remove(k);
        } else if (node instanceof JSONArray) {
            JSONArray a = (JSONArray) node;
            for (int i = 0; i < a.length(); i++) {
                Object v = a.opt(i);
                if (v instanceof JSONObject || v instanceof JSONArray) stripNulls(v);
            }
        }
    }

    void snapshot() {
        snapshot(80);
    }

    /** 只请求前 `procs` 条进程，0 表示不带进程列表；用于压低空闲时的 ctl 流量。 */
    void snapshot(int procs) {
        try {
            JSONObject o = new JSONObject();
            o.put("procs", Math.max(0, Math.min(200, procs)));
            request("snapshot", o, null);
        } catch (Exception e) {
            request("snapshot", null, null);
        }
    }

    /** `cmd` 是 ctl 子命令；`extra` 里的字段会原样并入请求。 */
    void request(String cmd, JSONObject extra, Callback cb) {
        request(cmd, extra, cb, 10000);
    }

    void request(String cmd, JSONObject extra, Callback cb, long timeoutMs) {
        if (!ready) {
            if (cb != null) cb.onResult(false, null, "尚未连接 Windows");
            return;
        }
        try {
            final int id = nextId++;
            JSONObject o = new JSONObject();
            o.put("t", "ctl");
            o.put("cmd", cmd);
            o.put("id", id);
            if (extra != null) {
                Iterator<String> it = extra.keys();
                while (it.hasNext()) {
                    String k = it.next();
                    o.put(k, extra.opt(k));
                }
            }
            synchronized (pending) { pending.put(id, new Pending(cb)); }
            outbox.offer(o);
            if (cb != null) {
                main.postDelayed(new Runnable() {
                    @Override public void run() {
                        Pending p;
                        synchronized (pending) { p = pending.remove(id); }
                        if (p != null && p.cb != null) p.cb.onResult(false, null, "请求超时");
                    }
                }, timeoutMs);
            }
        } catch (Exception e) {
            if (cb != null) cb.onResult(false, null, e.getMessage() == null ? "请求失败" : e.getMessage());
        }
    }

    void service(String id, String action, Callback cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("id2", id);
            o.put("action", action);
            request("service", o, cb);
        } catch (Exception e) {
            if (cb != null) cb.onResult(false, null, e.getMessage());
        }
    }

    void logs(String id, int from, Callback cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("id2", id);
            o.put("from", from);
            request("logs", o, cb);
        } catch (Exception e) {
            if (cb != null) cb.onResult(false, null, e.getMessage());
        }
    }

    void releaseMemory(String mode, Callback cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("mode", mode);
            request("release-mem", o, cb);
        } catch (Exception e) {
            if (cb != null) cb.onResult(false, null, e.getMessage());
        }
    }

    void kill(int pid, Callback cb) {
        try {
            JSONObject o = new JSONObject();
            o.put("pid", pid);
            request("kill", o, cb);
        } catch (Exception e) {
            if (cb != null) cb.onResult(false, null, e.getMessage());
        }
    }

    /* ------------------------------------------------------------ 发送/心跳 */

    private void sendLoop() {
        while (!stopped) {
            JSONObject o;
            try { o = outbox.take(); } catch (InterruptedException e) { break; }
            E2e s = e2e;
            Ws w = ws;
            if (s == null || w == null || !ready) continue;
            try {
                synchronized (sendLock) {
                    w.sendBinary(s.seal(E2e.encodeJson(o)));
                }
            } catch (Exception e) {
                android.util.Log.w("PCRemote", "ctl send: " + e, e);
            }
        }
    }

    private void startPinger() {
        stopPinger();
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                while (!stopped && ready) {
                    try { Thread.sleep(5000); } catch (InterruptedException ignored) { break; }
                    if (!ready) break;
                    lastPingAt = System.currentTimeMillis();
                    try {
                        JSONObject o = new JSONObject();
                        o.put("t", "ping");
                        o.put("ts", System.currentTimeMillis());
                        E2e s = e2e;
                        Ws w = ws;
                        if (s != null && w != null) {
                            synchronized (sendLock) { w.sendBinary(s.seal(E2e.encodeJson(o))); }
                        }
                    } catch (Exception ignored) { }
                }
            }
        }, "ctl-ping");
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

    private void failAll(String reason) {
        Map<Integer, Pending> copy;
        synchronized (pending) {
            copy = new HashMap<Integer, Pending>(pending);
            pending.clear();
        }
        for (Pending p : copy.values()) {
            if (p.cb != null) {
                final Callback cb = p.cb;
                final String r = reason;
                main.post(new Runnable() {
                    @Override public void run() { cb.onResult(false, null, r); }
                });
            }
        }
    }

    private void postState(final String state, final String detail) {
        main.post(new Runnable() {
            @Override public void run() { listener.onState(state, detail); }
        });
    }

    private void postToast(final String msg) {
        main.post(new Runnable() {
            @Override public void run() { listener.onToast(msg); }
        });
    }

    private void fatal(final String msg) {
        fatal = true;
        main.post(new Runnable() {
            @Override public void run() { listener.onFatal(msg); }
        });
        closeSocket();
    }
}
