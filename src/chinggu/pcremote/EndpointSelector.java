package chinggu.pcremote;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * 从二维码保存的多个端点里选一个：
 * 1) 先筛出与手机当前 IPv4 网段相同（同 Wi-Fi / 同虚拟网）的端点；
 * 2) 对这些端点并行做 TCP 连接测延迟，选最低延迟；
 * 3) 同网段都连不上时再测全部端点，仍然选最低延迟。
 *
 * 每次连接和断线重连都会重新调用，地址变化后不会一直卡在旧端点。
 */
final class EndpointSelector {
    static final class Pick {
        final Target.Endpoint endpoint;
        final long latencyMs;   // -1 表示没探测通
        final boolean sameSubnet;

        Pick(Target.Endpoint endpoint, long latencyMs, boolean sameSubnet) {
            this.endpoint = endpoint;
            this.latencyMs = latencyMs;
            this.sameSubnet = sameSubnet;
        }

        String stateLabel() {
            if (latencyMs >= 0) {
                return latencyMs + " ms" + (sameSubnet ? " · 同网段" : "");
            }
            return "未探测";
        }
    }

    private static final int PROBE_TIMEOUT_MS = 700;

    /** 手动切换只在本次 App 进程内有效；不写 Prefs，重启后回到自动选择。 */
    private static volatile String manualOverride = "";
    private static volatile String currentEndpoint = "";

    private EndpointSelector() {}

    static void setManual(String endpoint) {
        manualOverride = endpoint == null ? "" : endpoint.trim();
    }

    /** 设置页「自动」：清空手动覆盖，下一次连接重新按网段 + 延迟选。 */
    static void clearManual() {
        manualOverride = "";
    }

    static String manualOverride() {
        return manualOverride == null ? "" : manualOverride;
    }

    static String currentEndpoint() {
        return currentEndpoint;
    }

    private static void markCurrent(Pick pick) {
        if (pick != null && pick.endpoint != null) currentEndpoint = pick.endpoint.label();
    }

    /** 设置页展示全部地址与延迟用；不改变手动选择。 */
    static List<Pick> probeAll(Context ctx, Target target) {
        if (target == null || target.endpoints.isEmpty()) return Collections.emptyList();
        List<long[]> nets = localNetworks(ctx);
        List<Target.Endpoint> same = new ArrayList<Target.Endpoint>();
        List<Target.Endpoint> other = new ArrayList<Target.Endpoint>();
        for (Target.Endpoint e : target.endpoints) {
            if (inSameSubnet(e.host, nets)) same.add(e);
            else other.add(e);
        }
        List<Pick> out = new ArrayList<Pick>();
        out.addAll(probe(same, true));
        out.addAll(probe(other, false));
        Collections.sort(out, new Comparator<Pick>() {
            @Override public int compare(Pick a, Pick b) {
                long x = a.latencyMs < 0 ? Long.MAX_VALUE : a.latencyMs;
                long y = b.latencyMs < 0 ? Long.MAX_VALUE : b.latencyMs;
                return Long.compare(x, y);
            }
        });
        return out;
    }

    static Pick pick(Context ctx, Target target) {
        if (target == null || target.endpoints.isEmpty()) return null;

        // 用户刚在设置页点过某个 IP：只探它一次。探测失败就清掉覆盖，回退自动选择。
        String manual = manualOverride;
        if (manual != null && !manual.isEmpty()) {
            Target.Endpoint chosen = null;
            for (Target.Endpoint e : target.endpoints) {
                if (e.label().equals(manual)) { chosen = e; break; }
            }
            if (chosen != null) {
                List<long[]> nets = localNetworks(ctx);
                List<Pick> one = probe(Collections.singletonList(chosen),
                        inSameSubnet(chosen.host, nets));
                Pick p = one.isEmpty()
                        ? new Pick(chosen, -1, inSameSubnet(chosen.host, nets))
                        : one.get(0);
                if (p.latencyMs >= 0) {
                    markCurrent(p);
                    return p;
                }
                // 手动选的地址即使暂时不可达也保持选中，页面显示“不可达 · 重试”；
                // 不能偷偷清掉覆盖退回自动，否则用户会看到“假切换”。
                markCurrent(p);
                return p;
            }
        }

        List<Pick> all = probeAll(ctx, target);
        Pick bestSame = null;
        Pick bestAny = null;
        for (Pick p : all) {
            if (p.latencyMs < 0) continue;
            if (bestAny == null) bestAny = p;
            if (p.sameSubnet) { bestSame = p; break; }
        }
        if (bestSame != null) {
            markCurrent(bestSame);
            return bestSame;
        }
        if (bestAny != null) {
            markCurrent(bestAny);
            return bestAny;
        }

        // 全部探测失败：优先同网段，否则第一个；让连接层去报真实错误。
        List<long[]> nets = localNetworks(ctx);
        Target.Endpoint fallback = target.endpoints.get(0);
        for (Target.Endpoint e : target.endpoints) {
            if (inSameSubnet(e.host, nets)) { fallback = e; break; }
        }
        Pick p = new Pick(fallback, -1, inSameSubnet(fallback.host, nets));
        markCurrent(p);
        return p;
    }

    private static List<Pick> probe(final List<Target.Endpoint> eps, final boolean sameSubnet) {
        if (eps.isEmpty()) return Collections.emptyList();
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(eps.size(), 8));
        List<Future<Pick>> futures = new ArrayList<Future<Pick>>();
        for (final Target.Endpoint ep : eps) {
            futures.add(pool.submit(new Callable<Pick>() {
                @Override public Pick call() {
                    long t0 = System.nanoTime();
                    Socket s = new Socket();
                    try {
                        s.connect(new InetSocketAddress(ep.host, ep.port), PROBE_TIMEOUT_MS);
                        long ms = Math.max(1, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - t0));
                        return new Pick(ep, ms, sameSubnet);
                    } catch (Exception e) {
                        return new Pick(ep, -1, sameSubnet);
                    } finally {
                        try { s.close(); } catch (Exception ignored) { }
                    }
                }
            }));
        }
        pool.shutdown();
        List<Pick> out = new ArrayList<Pick>();
        for (Future<Pick> f : futures) {
            try { out.add(f.get(PROBE_TIMEOUT_MS + 400, TimeUnit.MILLISECONDS)); }
            catch (Exception ignored) { }
        }
        Collections.sort(out, new Comparator<Pick>() {
            @Override public int compare(Pick a, Pick b) {
                long x = a.latencyMs < 0 ? Long.MAX_VALUE : a.latencyMs;
                long y = b.latencyMs < 0 ? Long.MAX_VALUE : b.latencyMs;
                return Long.compare(x, y);
            }
        });
        return out;
    }

    /* ------------------------------------------------------------ 本机 IPv4 网段 */

    private static List<long[]> localNetworks(Context ctx) {
        List<long[]> out = new ArrayList<long[]>();
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                for (Network n : cm.getAllNetworks()) {
                    LinkProperties lp = cm.getLinkProperties(n);
                    if (lp == null) continue;
                    for (LinkAddress la : lp.getLinkAddresses()) {
                        addNet(out, la.getAddress(), la.getPrefixLength());
                    }
                }
            }
        } catch (Exception ignored) { }
        if (out.isEmpty()) {
            try {
                Enumeration<NetworkInterface> nis = NetworkInterface.getNetworkInterfaces();
                while (nis != null && nis.hasMoreElements()) {
                    NetworkInterface ni = nis.nextElement();
                    if (!ni.isUp()) continue;
                    for (InterfaceAddress ia : ni.getInterfaceAddresses()) {
                        addNet(out, ia.getAddress(), ia.getNetworkPrefixLength());
                    }
                }
            } catch (Exception ignored) { }
        }
        return out;
    }

    private static void addNet(List<long[]> out, InetAddress a, int prefix) {
        if (!(a instanceof Inet4Address)) return;
        if (a.isLoopbackAddress() || a.isLinkLocalAddress()) return;
        if (prefix < 0 || prefix > 32) return;
        long ip = toLong(a.getAddress());
        long mask = prefix == 0 ? 0L : (0xFFFFFFFFL << (32 - prefix)) & 0xFFFFFFFFL;
        long net = ip & mask;
        for (long[] n : out) if (n[0] == net && n[1] == mask) return;
        out.add(new long[]{net, mask});
    }

    private static boolean inSameSubnet(String host, List<long[]> nets) {
        if (nets.isEmpty()) return false;
        try {
            InetAddress a = InetAddress.getByName(host);
            if (!(a instanceof Inet4Address)) return false;
            long ip = toLong(a.getAddress());
            for (long[] n : nets) {
                if ((ip & n[1]) == n[0]) return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    private static long toLong(byte[] b) {
        if (b == null || b.length != 4) return 0;
        return ((long) (b[0] & 0xFF) << 24)
                | ((long) (b[1] & 0xFF) << 16)
                | ((long) (b[2] & 0xFF) << 8)
                | (long) (b[3] & 0xFF);
    }
}
