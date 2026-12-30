package chinggu.pcremote;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.Charset;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.Arrays;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * 极简 WebSocket 客户端（RFC 6455），只做这个产品需要的部分：
 * 文本/二进制帧、分片、ping/pong、close；客户端发出的帧一律掩码。
 * wss 用自签名也放行的 TrustManager —— 内容本身还有配对码派生的端到端加密兜底。
 */
final class Ws {
    interface Handler {
        void onText(String text);
        void onBinary(byte[] data);
        void onClose(String reason);
    }

    private static final Charset UTF8 = Charset.forName("UTF-8");
    private static final SecureRandom RNG = new SecureRandom();
    private static final int MAX_FRAME = 32 * 1024 * 1024;

    private final Socket sock;
    private final InputStream in;
    private final OutputStream out;
    private final Object writeLock = new Object();
    private volatile boolean closed;
    private Handler handler;

    private Ws(Socket sock) throws IOException {
        this.sock = sock;
        this.in = sock.getInputStream();
        this.out = sock.getOutputStream();
    }

    void setHandler(Handler h) { this.handler = h; }

    static Ws connect(Target t, Target.Endpoint endpoint, int timeoutMs) throws IOException {
        if (endpoint == null || endpoint.host == null || endpoint.host.isEmpty()) {
            throw new IOException("地址无效");
        }
        String host = endpoint.host;
        int port = endpoint.port;
        String path = "/ws";

        Socket socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), timeoutMs);
        socket.setTcpNoDelay(true);
        socket.setSoTimeout(10000);

        Ws ws = new Ws(socket);
        ws.handshake(host, port, path);
        socket.setSoTimeout(0);
        return ws;
    }

    private void handshake(String host, int port, String path) throws IOException {
        byte[] keyBytes = new byte[16];
        RNG.nextBytes(keyBytes);
        String key = E2e.b64u(keyBytes);
        boolean defPort = port == 80 || port == 443;
        String hostHeader = defPort ? host : host + ":" + port;
        String req = "GET " + path + " HTTP/1.1\r\n"
                + "Host: " + hostHeader + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + key + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + "Origin: http://" + hostHeader + "\r\n"
                + "User-Agent: PCRemoteNative/2.0\r\n"
                + "\r\n";
        out.write(req.getBytes(UTF8));
        out.flush();

        ByteArrayOutputStream head = new ByteArrayOutputStream();
        int state = 0;
        while (state < 4) {
            int b = in.read();
            if (b < 0) throw new IOException("握手时连接被关闭");
            head.write(b);
            if (head.size() > 32768) throw new IOException("响应头过大");
            if ((state == 0 || state == 2) && b == '\r') state++;
            else if ((state == 1 || state == 3) && b == '\n') state++;
            else state = 0;
        }
        String text = new String(head.toByteArray(), UTF8);
        String first = text.substring(0, Math.max(0, text.indexOf("\r\n")));
        if (!first.contains(" 101")) {
            throw new IOException("电脑拒绝 WebSocket：" + first);
        }
    }

    /* ------------------------------------------------------------ 发送 */

    void sendText(String text) throws IOException {
        sendFrame(0x1, text.getBytes(UTF8));
    }

    void sendBinary(byte[] data) throws IOException {
        sendFrame(0x2, data);
    }

    void sendFrame(int opcode, byte[] payload) throws IOException {
        synchronized (writeLock) {
            if (closed) throw new IOException("连接已关闭");
            int len = payload.length;
            ByteArrayOutputStream h = new ByteArrayOutputStream(len + 14);
            h.write(0x80 | (opcode & 0x0F));
            if (len < 126) {
                h.write(0x80 | len);
            } else if (len <= 0xFFFF) {
                h.write(0x80 | 126);
                h.write((len >>> 8) & 0xFF);
                h.write(len & 0xFF);
            } else {
                h.write(0x80 | 127);
                long l = len;
                for (int i = 7; i >= 0; i--) h.write((int) ((l >>> (8 * i)) & 0xFF));
            }
            byte[] mask = new byte[4];
            RNG.nextBytes(mask);
            h.write(mask, 0, 4);
            byte[] head = h.toByteArray();
            byte[] frame = new byte[head.length + len];
            System.arraycopy(head, 0, frame, 0, head.length);
            for (int i = 0; i < len; i++) {
                frame[head.length + i] = (byte) (payload[i] ^ mask[i & 3]);
            }
            out.write(frame);
            out.flush();
        }
    }

    private void sendPong(byte[] payload) {
        try {
            sendFrame(0xA, payload);
        } catch (IOException ignored) { }
    }

    /* ------------------------------------------------------------ 接收 */

    interface FrameSink {
        void frame(int opcode, byte[] payload);
    }

    /** 阻塞读取，直到连接关闭。 */
    void readLoop() {
        String reason = "连接已断开";
        try {
            ByteArrayOutputStream frag = null;
            int fragOp = 0;
            while (!closed) {
                int b0 = in.read();
                if (b0 < 0) { reason = "对方关闭了连接"; break; }
                int b1 = in.read();
                if (b1 < 0) { reason = "对方关闭了连接"; break; }
                boolean fin = (b0 & 0x80) != 0;
                int opcode = b0 & 0x0F;
                boolean masked = (b1 & 0x80) != 0;
                long len = b1 & 0x7F;
                if (len == 126) {
                    len = ((long) readByte() << 8) | readByte();
                } else if (len == 127) {
                    len = 0;
                    for (int i = 0; i < 8; i++) len = (len << 8) | readByte();
                }
                if (len < 0 || len > MAX_FRAME) throw new IOException("帧过大");
                byte[] mask = null;
                if (masked) {
                    mask = new byte[4];
                    readFully(mask, 0, 4);
                }
                byte[] payload = new byte[(int) len];
                readFully(payload, 0, (int) len);
                if (masked) {
                    for (int i = 0; i < payload.length; i++) payload[i] ^= mask[i & 3];
                }

                if (opcode == 0x8) {
                    reason = "对方关闭了连接";
                    break;
                } else if (opcode == 0x9) {
                    sendPong(payload);
                } else if (opcode == 0xA) {
                    // pong：忽略
                } else if (opcode == 0x1 || opcode == 0x2) {
                    if (fin) {
                        dispatch(opcode, payload);
                    } else {
                        frag = new ByteArrayOutputStream();
                        frag.write(payload);
                        fragOp = opcode;
                    }
                } else if (opcode == 0x0 && frag != null) {
                    frag.write(payload);
                    if (fin) {
                        dispatch(fragOp, frag.toByteArray());
                        frag = null;
                    }
                }
            }
        } catch (IOException e) {
            if (!closed) reason = e.getMessage() == null ? "网络错误" : e.getMessage();
        } catch (Exception e) {
            if (!closed) reason = "协议错误：" + e.getMessage();
        } finally {
            close();
            Handler h = handler;
            if (h != null) h.onClose(reason);
        }
    }

    private void dispatch(int opcode, byte[] payload) {
        Handler h = handler;
        if (h == null) return;
        if (opcode == 0x1) h.onText(new String(payload, UTF8));
        else h.onBinary(payload);
    }

    private int readByte() throws IOException {
        int b = in.read();
        if (b < 0) throw new IOException("连接被关闭");
        return b;
    }

    private void readFully(byte[] buf, int off, int len) throws IOException {
        int got = 0;
        while (got < len) {
            int n = in.read(buf, off + got, len - got);
            if (n < 0) throw new IOException("连接被关闭");
            got += n;
        }
    }

    void close() {
        if (closed) return;
        closed = true;
        // 主线程（Activity.onDestroy 等）不能做 socket 写，StrictMode 会直接抛 NetworkOnMainThreadException
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            try {
                out.write(new byte[]{(byte) 0x88, (byte) 0x80, 0, 0, 0, 0});
                out.flush();
            } catch (Throwable ignored) { }
        }
        try { sock.close(); } catch (Throwable ignored) { }
    }

    boolean isClosed() { return closed; }

    /* ------------------------------------------------------------ TLS */

    private static Socket insecureTlsSocket() throws IOException {
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, new TrustManager[]{new X509TrustManager() {
                @Override public void checkClientTrusted(X509Certificate[] chain, String authType) { }
                @Override public void checkServerTrusted(X509Certificate[] chain, String authType) { }
                @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }}, new SecureRandom());
            return ctx.getSocketFactory().createSocket();
        } catch (Exception e) {
            throw new IOException("TLS 初始化失败：" + e.getMessage());
        }
    }

    static String describe(byte[] b) {
        return Arrays.toString(Arrays.copyOf(b, Math.min(8, b.length)));
    }
}
