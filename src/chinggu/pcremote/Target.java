package chinggu.pcremote;

import android.net.Uri;
import android.util.Base64;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * 一台设备的连接目标。
 *
 * 正式链接（AILancher 自有短协议，二维码/PC 页面直接展示）：
 *   ailauncher://p/<base64url>
 * 包体：[version][key:16][IPv4 × N]，version 2 时在 key 前多 2 字节端口。
 * 3 个默认端口地址正好 54 字符，链接里不出现 IP 明文。
 *
 * 旧版 `ailauncher://pair?k=...&p=...&e=...` 仍可解析；http(s) 链接仅作单端点兼容。
 */
final class Target {
    static final class Endpoint {
        final String host;
        final int port;

        Endpoint(String host, int port) {
            this.host = host == null ? "" : host.trim();
            this.port = port <= 0 || port > 65535 ? 51820 : port;
        }

        String label() {
            return host + ":" + port;
        }

        boolean sameAs(Endpoint other) {
            return other != null && host.equalsIgnoreCase(other.host) && port == other.port;
        }

        @Override public String toString() { return label(); }
    }

    final String url;          // 当前链接（持久化/展示用；设备身份看 code）
    final String code;         // 链接内访问密钥，也是手机侧「同一台设备」的身份键
    final List<Endpoint> endpoints;
    final String display;      // 列表里显示的名字

    private Target(String url, String code, List<Endpoint> endpoints) {
        this.url = url;
        this.code = code == null ? "" : code;
        this.endpoints = endpoints == null ? new ArrayList<Endpoint>() : endpoints;
        // 设备列表默认显示产品/设备名，不显示 IP；收到 PC 的 status.host 后会更新为电脑名。
        this.display = "Windows";
    }

    static Target parse(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        String lower = s.toLowerCase(Locale.ROOT);

        // 正式：AILancher 自有协议
        if (lower.startsWith("ailauncher://")) {
            return parseAilauncher(s);
        }

        // 兼容旧版 http(s) URL：单端点，没有中继路径
        if (lower.startsWith("wss://")) s = "https://" + s.substring(6);
        else if (lower.startsWith("ws://")) s = "http://" + s.substring(5);
        else if (!lower.contains("://")) s = "http://" + s;
        try {
            Uri u = Uri.parse(s);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (!scheme.equals("http") && !scheme.equals("https")) return null;
            String host = u.getHost();
            if (host == null || host.isEmpty()) return null;
            int port = u.getPort();
            if (port <= 0 || port > 65535) port = scheme.equals("https") ? 443 : 80;

            String fragment = u.getFragment() == null ? "" : u.getFragment();
            String code = "";
            if (!fragment.isEmpty()) {
                if (fragment.contains("=")) {
                    try {
                        String c = Uri.parse("x://x/?" + fragment).getQueryParameter("code");
                        if (c == null) c = Uri.parse("x://x/?" + fragment).getQueryParameter("t");
                        if (c != null) code = c;
                    } catch (Exception ignored) { }
                } else {
                    code = fragment;
                }
            }
            if (code.isEmpty()) {
                String c = u.getQueryParameter("k");
                if (c == null) c = u.getQueryParameter("code");
                if (c == null) c = u.getQueryParameter("t");
                if (c != null) code = c;
            }
            List<Endpoint> eps = new ArrayList<Endpoint>();
            eps.add(new Endpoint(host, port));
            return new Target(s, code, eps);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 只接受 Windows 端生成的配对链接：必须是 ailauncher 协议，且携带可解码的 16/32 字节访问密钥。
     * 普通网址、缺密钥的链接一律拒绝，避免扫码/粘贴把任意内容当成设备添加。
     */
    /**
     * 扫码/粘贴只接受当前正式配对链接：{@code ailauncher://p/<base64url>}，且包体必须是
     * 16 字节密钥 + 至少一个 IPv4 端点。普通网址、空码、截断码、旧版 pair 链接一律拒绝。
     */
    static boolean isPairing(String raw) {
        return pairingError(raw) == null;
    }

    /** 返回不适合作为配对码的具体原因；合法时返回 null。 */
    static String pairingError(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "内容为空";
        String s = raw.trim();
        try {
            Uri u = Uri.parse(s);
            String scheme = u.getScheme() == null ? "" : u.getScheme().toLowerCase(Locale.ROOT);
            if (!"ailauncher".equals(scheme)) return "不是 AILancher 配对码";
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            if (!"p".equals(host)) return "旧版或不受支持的配对码";
            if (u.getQuery() != null || u.getFragment() != null) return "配对码包含多余内容";
            String path = u.getPath() == null ? "" : u.getPath();
            String payload = path.startsWith("/") ? path.substring(1) : path;
            if (payload.isEmpty()) return "配对码为空";
            if (!payload.matches("[A-Za-z0-9_-]+")) return "配对码格式损坏";
            Target t = parsePacked(s);
            if (t == null) return "配对码已截断或版本不受支持";
            byte[] key = decodeCode(t.code);
            if (key == null || key.length != 16) return "配对密钥长度不正确";
            if (t.endpoints.isEmpty()) return "配对码没有可用地址";
            return null;
        } catch (Exception e) {
            return "配对码无法解析";
        }
    }

    /** 电脑名只接受真实主机名，过滤产品名/安装包名等占位值。 */
    static String sanitizeHost(String raw) {
        String h = raw == null ? "" : raw.trim();
        if (h.isEmpty()) return "";
        String low = h.toLowerCase(Locale.ROOT);
        // 旧服务端/包装器可能把产品名连同版本写进 host，例如 “AILanucher 2.5.0”、
        // “AILancher-PC”；这些都当占位名，不显示。
        for (String bad : new String[]{"ailancher", "ailauncher", "ailanucher", "windows-pc", "windows", "localhost", "android"}) {
            if (low.equals(bad)) return "";
            if (low.startsWith(bad) && low.length() > bad.length()) {
                char c = low.charAt(bad.length());
                if (c == ' ' || c == '-' || c == '_' || c == '.' || c == '/' || c == '(') return "";
            }
        }
        return h;
    }

    private static Target parseAilauncher(String s) {
        try {
            Uri u = Uri.parse(s);
            String hostPart = u.getHost() == null ? "" : u.getHost().toLowerCase(Locale.ROOT);
            // ailauncher://pair?... 是正式格式；也接受 ailauncher://open?url=... 继续拆一层。
            if ("open".equals(hostPart)) {
                String nested = u.getQueryParameter("url");
                if (nested != null && !nested.trim().isEmpty()) return parse(nested);
                return null;
            }
            if ("p".equals(hostPart)) {
                return parsePacked(s);
            }
            String code = u.getQueryParameter("k");
            if (code == null) code = u.getQueryParameter("c");
            if (code == null) code = u.getQueryParameter("code");
            if (code == null) code = "";

            int port = 51820;
            try {
                String ps = u.getQueryParameter("p");
                if (ps != null && !ps.trim().isEmpty()) port = Integer.parseInt(ps.trim());
            } catch (Exception ignored) { }
            if (port <= 0 || port > 65535) port = 51820;

            List<Endpoint> eps = new ArrayList<Endpoint>();
            String e = u.getQueryParameter("e");
            if (e != null) {
                for (String part : e.split(",")) {
                    Endpoint ep = endpoint(part, port);
                    if (ep != null && !contains(eps, ep)) eps.add(ep);
                }
            }
            // 兼容 ailauncher://10.0.0.2:51820?... 这种把主机放在 authority 的写法
            if (eps.isEmpty() && u.getHost() != null && u.getHost().matches("[0-9a-fA-F:.]+")) {
                Endpoint ep = endpoint(u.getHost() + (u.getPort() > 0 ? ":" + u.getPort() : ""), port);
                if (ep != null) eps.add(ep);
            }
            if (eps.isEmpty()) return null;
            return new Target(s, code, eps);
        } catch (Exception e) {
            return null;
        }
    }

    /** 解析紧凑链接：ailauncher://p/<base64url>。 */
    private static Target parsePacked(String s) {
        try {
            Uri u = Uri.parse(s);
            String path = u.getPath();
            if (path == null) return null;
            String payload = path.startsWith("/") ? path.substring(1) : path;
            if (payload.isEmpty()) return null;
            byte[] body = Base64.decode(payload,
                    Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            if (body.length < 17) return null;
            int version = body[0] & 0xFF;
            int off;
            int port = 51820;
            if (version == 1) {
                off = 1;
            } else if (version == 2) {
                if (body.length < 19) return null;
                port = ((body[1] & 0xFF) << 8) | (body[2] & 0xFF);
                if (port <= 0) return null;
                off = 3;
            } else {
                return null;
            }
            if (body.length - off < 16) return null;
            byte[] key = Arrays.copyOfRange(body, off, off + 16);
            off += 16;
            if (body.length - off < 4 || (body.length - off) % 4 != 0) return null;
            String code = Base64.encodeToString(key,
                    Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            List<Endpoint> eps = new ArrayList<Endpoint>();
            while (off + 3 < body.length) {
                String host = (body[off] & 0xFF) + "." + (body[off + 1] & 0xFF) + "."
                        + (body[off + 2] & 0xFF) + "." + (body[off + 3] & 0xFF);
                off += 4;
                Endpoint ep = new Endpoint(host, port);
                if (!contains(eps, ep)) eps.add(ep);
            }
            if (eps.isEmpty()) return null;
            return new Target(s, code, eps);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 把当前端点重新编码进链接。PC 静默同步地址后，Prefs 用这个结果重写 Host.url，
     * 保证手机重启后仍按最新端点连接，而不是退回第一次扫码时的旧地址。
     */
    static String linkWithEndpoints(String raw, List<String> endpoints, int port) {
        Target t = parse(raw);
        if (t == null || endpoints == null || endpoints.isEmpty()) return raw;
        List<String> hosts = new ArrayList<String>();
        for (String ep : endpoints) {
            Endpoint e = endpoint(ep, port);
            if (e != null && !e.host.isEmpty() && !hosts.contains(e.host)) hosts.add(e.host);
        }
        if (hosts.isEmpty()) return raw;
        byte[] key = decodeCode(t.code);
        if (key != null && key.length == 16) {
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            if (port == 51820) {
                body.write(1);
            } else {
                body.write(2);
                body.write((port >> 8) & 0xFF);
                body.write(port & 0xFF);
            }
            body.write(key, 0, key.length);
            for (String host : hosts) {
                int[] q = ipv4(host);
                if (q == null) continue;
                body.write(q[0]);
                body.write(q[1]);
                body.write(q[2]);
                body.write(q[3]);
            }
            int header = 1 + (port == 51820 ? 0 : 2);
            if (body.size() > header + 16) {
                return "ailauncher://p/" + Base64.encodeToString(body.toByteArray(),
                        Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
            }
        }
        // 极旧配置仍是 32 字节 code：退回旧 pair 链接，至少保证持久化不丢端点。
        StringBuilder old = new StringBuilder("ailauncher://pair?k=")
                .append(Uri.encode(t.code))
                .append("&p=").append(port)
                .append("&e=");
        for (int i = 0; i < hosts.size(); i++) {
            if (i > 0) old.append(',');
            old.append(hosts.get(i));
        }
        return old.toString();
    }

    private static byte[] decodeCode(String code) {
        if (code == null || code.isEmpty()) return null;
        try {
            return Base64.decode(code, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        } catch (Exception e) {
            return null;
        }
    }

    private static int[] ipv4(String host) {
        try {
            String[] p = host.split("\\.");
            if (p.length != 4) return null;
            int[] q = new int[4];
            for (int i = 0; i < 4; i++) {
                q[i] = Integer.parseInt(p[i]);
                if (q[i] < 0 || q[i] > 255) return null;
            }
            return q;
        } catch (Exception e) {
            return null;
        }
    }

    /** 手动填地址 + 可选访问密钥（兼容旧入口；不要求用户理解配对码）。 */
    static Target of(String address, String code) {
        String a = address == null ? "" : address.trim();
        if (a.isEmpty()) return null;
        if (a.toLowerCase(Locale.ROOT).startsWith("ailauncher://")) return parse(a);
        String c = code == null ? "" : code.trim();
        if (c.startsWith("#")) c = c.substring(1);
        if (!a.contains("#") && !c.isEmpty()) a = a + "#" + Uri.encode(c);
        return parse(a);
    }

    /** 端点数量摘要，随 PC 静默同步实时变化；不显示 IP，设备名在 Prefs.name。 */
    String addressSummary() {
        if (endpoints.isEmpty()) return "暂无地址";
        if (endpoints.size() == 1) return "1 个地址";
        return endpoints.size() + " 个地址";
    }

    /** 设备列表面向用户的 endpoint 标签。 */
    String primaryHost() {
        return endpoints.isEmpty() ? "" : endpoints.get(0).host;
    }

    /** PC 静默同步地址后，替换当前目标保存的端点；地址真正变化时返回 true。 */
    boolean updateEndpoints(List<String> rawEndpoints, int defaultPort) {
        if (rawEndpoints == null || rawEndpoints.isEmpty()) return false;
        List<Endpoint> next = new ArrayList<Endpoint>();
        for (String raw : rawEndpoints) {
            Endpoint ep = endpoint(raw, defaultPort);
            if (ep != null && !contains(next, ep)) next.add(ep);
        }
        if (next.isEmpty()) return false;
        boolean changed = !sameEndpoints(next);
        endpoints.clear();
        endpoints.addAll(next);
        return changed;
    }

    private boolean sameEndpoints(List<Endpoint> next) {
        if (next.size() != endpoints.size()) return false;
        for (int i = 0; i < next.size(); i++) {
            if (!next.get(i).sameAs(endpoints.get(i))) return false;
        }
        return true;
    }

    @Override
    public String toString() {
        return url;
    }

    private static Endpoint endpoint(String raw, int defaultPort) {
        if (raw == null) return null;
        String s = raw.trim();
        if (s.isEmpty()) return null;
        // [IPv6]:port 暂不展开，只支持 IPv4 / 主机名；AILancher 当前二维码只写 IPv4。
        if (s.startsWith("[") && s.contains("]")) {
            int end = s.indexOf(']');
            String host = s.substring(1, end);
            int port = defaultPort;
            if (end + 1 < s.length() && s.charAt(end + 1) == ':') {
                try { port = Integer.parseInt(s.substring(end + 2)); } catch (Exception ignored) { }
            }
            return new Endpoint(host, port);
        }
        int colon = s.lastIndexOf(':');
        if (colon > 0 && s.indexOf(':') == colon) {
            String host = s.substring(0, colon);
            int port = defaultPort;
            try { port = Integer.parseInt(s.substring(colon + 1)); } catch (Exception ignored) { }
            return new Endpoint(host, port);
        }
        return new Endpoint(s, defaultPort);
    }

    private static boolean contains(List<Endpoint> list, Endpoint e) {
        for (Endpoint x : list) if (x.sameAs(e)) return true;
        return false;
    }
}
