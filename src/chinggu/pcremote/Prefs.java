package chinggu.pcremote;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/** 已配对电脑列表（SharedPreferences 里的 JSON 数组，最多 12 台）。 */
final class Prefs {
    static final class Host {
        String url = "";
        String name = "";
        long last = 0;
        List<String> endpoints = new ArrayList<String>();
        String lastEndpoint = "";
        long lastLatency = -1;
    }

    private static final String FILE = "pcremote";
    private static final String KEY_HOSTS = "hosts";
    private static final String KEY_URL = "last_url";
    private static final String KEY_STREAM_ADAPTIVE = "stream_adaptive";
    private static final String KEY_STREAM_HEIGHT = "stream_height";
    private static final String KEY_STREAM_FPS = "stream_fps";
    private static final String KEY_STREAM_LADDER = "stream_ladder";
    private static final String KEY_STREAM_KBPS = "stream_kbps";
    private static final String KEY_LANGUAGE = "language";
    private static final String KEY_THEME = "theme_mode";
    private static final String KEY_ACCENT = "theme_accent";
    private static final String KEY_UPDATE_PROMPTED = "update_prompted_version";
    private static final String KEY_AUTO_UPDATE = "auto_check_update";
    private static final String KEY_PC_SYNC = "pc_sync_settings";
    private static final String KEY_GITHUB_TOKEN = "github_token";
    private static final String KEY_MIRROR_ENABLED = "mirror_enabled";
    private static final String KEY_MIRRORS_JSON = "mirrors_json";
    private static final String KEY_PC_SETTINGS_JSON = "pc_settings_cache";
    private static final String KEY_PC_SETTINGS_AT = "pc_settings_at";
    private static final String KEY_UPDATE_VERSION = "update_version";
    private static final String KEY_UPDATE_URL = "update_url";
    private static final String KEY_UPDATE_AT = "update_checked_at";
    private static final String KEY_UPDATE_ERROR = "update_error";
    private static final int MAX = 12;

    private Prefs() {}

    static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /* ------------------------------------------------------------ 应用设置 / 国际化 / 更新 / 同步 PC 配置 */

    static String language(Context c) { return sp(c).getString(KEY_LANGUAGE, "zh"); }

    static void setLanguage(Context c, String lang) {
        sp(c).edit().putString(KEY_LANGUAGE, "en".equals(lang) ? "en" : "zh").apply();
        I18n.apply(c);
    }

    /** system / light / dark。 */
    static String theme(Context c) { return sp(c).getString(KEY_THEME, Theme.SYSTEM); }

    static void setTheme(Context c, String mode) {
        String v = Theme.LIGHT.equals(mode) ? Theme.LIGHT : Theme.DARK.equals(mode) ? Theme.DARK : Theme.SYSTEM;
        sp(c).edit().putString(KEY_THEME, v).apply();
    }

    /** 主色序号：0 紫 / 1 蓝 / 2 绿 / 3 橙。 */
    static int accent(Context c) {
        int v = sp(c).getInt(KEY_ACCENT, 0);
        return v < 0 || v > 3 ? 0 : v;
    }

    static void setAccent(Context c, int v) {
        sp(c).edit().putInt(KEY_ACCENT, v < 0 || v > 3 ? 0 : v).apply();
    }

    /** 已经弹过启动更新提示的版本号（同一版本只弹一次）。 */
    static String updatePrompted(Context c) { return sp(c).getString(KEY_UPDATE_PROMPTED, ""); }
    static void setUpdatePrompted(Context c, String version) {
        sp(c).edit().putString(KEY_UPDATE_PROMPTED, version == null ? "" : version).apply();
    }

    static boolean autoCheckUpdate(Context c) { return sp(c).getBoolean(KEY_AUTO_UPDATE, true); }
    static void setAutoCheckUpdate(Context c, boolean v) { sp(c).edit().putBoolean(KEY_AUTO_UPDATE, v).apply(); }

    static boolean pcSync(Context c) { return sp(c).getBoolean(KEY_PC_SYNC, false); }
    static void setPcSync(Context c, boolean v) { sp(c).edit().putBoolean(KEY_PC_SYNC, v).apply(); }

    static String githubToken(Context c) { return sp(c).getString(KEY_GITHUB_TOKEN, ""); }
    static void setGithubToken(Context c, String v) { sp(c).edit().putString(KEY_GITHUB_TOKEN, v == null ? "" : v).apply(); }

    static boolean mirrorEnabled(Context c) { return sp(c).getBoolean(KEY_MIRROR_ENABLED, false); }
    static void setMirrorEnabled(Context c, boolean v) { sp(c).edit().putBoolean(KEY_MIRROR_ENABLED, v).apply(); }

    static String mirrorsJson(Context c) { return sp(c).getString(KEY_MIRRORS_JSON, ""); }
    static void setMirrorsJson(Context c, String v) { sp(c).edit().putString(KEY_MIRRORS_JSON, v == null ? "" : v).apply(); }

    static String pcSettingsCache(Context c) { return sp(c).getString(KEY_PC_SETTINGS_JSON, ""); }
    static long pcSettingsAt(Context c) { return sp(c).getLong(KEY_PC_SETTINGS_AT, 0); }

    /** 缓存从Windows读取的 token / 镜像站配置，并写入本地常用项便于更新检查使用。 */
    static void cachePcSettings(Context c, JSONObject data) {
        if (data == null) return;
        sp(c).edit()
                .putString(KEY_PC_SETTINGS_JSON, data.toString())
                .putLong(KEY_PC_SETTINGS_AT, System.currentTimeMillis())
                .apply();
        if (pcSync(c)) {
            SharedPreferences.Editor e = sp(c).edit();
            e.putString(KEY_GITHUB_TOKEN, data.optString("githubToken", ""));
            e.putBoolean(KEY_MIRROR_ENABLED, data.optBoolean("githubMirrorEnabled", false));
            JSONArray mirrors = data.optJSONArray("mirrors");
            if (mirrors != null) e.putString(KEY_MIRRORS_JSON, mirrors.toString());
            e.apply();
        }
    }

    static String updateVersion(Context c) { return sp(c).getString(KEY_UPDATE_VERSION, ""); }
    static String updateUrl(Context c) { return sp(c).getString(KEY_UPDATE_URL, ""); }
    static long updateCheckedAt(Context c) { return sp(c).getLong(KEY_UPDATE_AT, 0); }
    static String updateError(Context c) { return sp(c).getString(KEY_UPDATE_ERROR, ""); }

    static void saveUpdateCheck(Context c, String version, String url, String error) {
        sp(c).edit()
                .putString(KEY_UPDATE_VERSION, version == null ? "" : version)
                .putString(KEY_UPDATE_URL, url == null ? "" : url)
                .putString(KEY_UPDATE_ERROR, error == null ? "" : error)
                .putLong(KEY_UPDATE_AT, System.currentTimeMillis())
                .apply();
    }

    /* ------------------------------------------------------------ 手机侧画面参数（默认自适应 720p·30） */

    static boolean streamAdaptive(Context c) {
        return sp(c).getBoolean(KEY_STREAM_ADAPTIVE, false);
    }

    static int streamHeight(Context c) {
        return sp(c).getInt(KEY_STREAM_HEIGHT, 720);
    }

    static int streamFps(Context c) {
        return sp(c).getInt(KEY_STREAM_FPS, 30);
    }

    static int streamLadder(Context c) {
        return sp(c).getInt(KEY_STREAM_LADDER, 3);
    }

    static int streamKbps(Context c) {
        return sp(c).getInt(KEY_STREAM_KBPS, 0);
    }

    static void saveStream(Context c, boolean adaptive, int height, int fps, int ladder, int kbps) {
        sp(c).edit()
                .putBoolean(KEY_STREAM_ADAPTIVE, adaptive)
                .putInt(KEY_STREAM_HEIGHT, height)
                .putInt(KEY_STREAM_FPS, fps)
                .putInt(KEY_STREAM_LADDER, ladder)
                .putInt(KEY_STREAM_KBPS, kbps)
                .apply();
    }

    static List<Host> hosts(Context c) {
        List<Host> out = new ArrayList<>();
        String raw = sp(c).getString(KEY_HOSTS, "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                Host h = new Host();
                h.url = o.optString("url", "");
                h.name = o.optString("name", "");
                h.last = o.optLong("last", 0);
                h.lastEndpoint = o.optString("lastEndpoint", "");
                h.lastLatency = o.optLong("lastLatency", -1);
                JSONArray eps = o.optJSONArray("endpoints");
                if (eps != null) {
                    for (int j = 0; j < eps.length(); j++) {
                        String ep = eps.optString(j, "");
                        if (!ep.isEmpty()) h.endpoints.add(ep);
                    }
                }
                if (!h.url.isEmpty() && !hasDuplicate(out, h)) out.add(h);
            }
        } catch (Exception ignored) { }
        return out;
    }

    /**
     * 读盘时兜底去重：同一访问密钥，或同一个 IP:port，只保留最近使用的那条。
     * 早期版本把「扫码配对」和「手填 IP」当成两台设备，会留下同名重复条目。
     */
    private static boolean hasDuplicate(List<Host> list, Host h) {
        Target t = Target.parse(h.url);
        for (Host o : list) {
            if (o.url.equals(h.url)) return true;
            Target p = Target.parse(o.url);
            if (t != null && p != null && t.code != null && !t.code.isEmpty()
                    && t.code.equals(p.code)) return true;
            if (sameEndpoint(p, t)) return true;
        }
        return false;
    }

    private static boolean sameEndpoint(Target a, Target b) {
        if (a == null || b == null || a.endpoints.isEmpty() || b.endpoints.isEmpty()) return false;
        Target.Endpoint x = a.endpoints.get(0), y = b.endpoints.get(0);
        return x.host.equalsIgnoreCase(y.host) && x.port == y.port;
    }

    /** 连接成功（或发起连接）时记录/更新一台设备；同一访问密钥视为同一台设备。 */
    static void remember(Context c, Target t, String name) {
        List<Host> list = hosts(c);
        Host found = null;
        for (Host h : list) {
            if (sameHost(h, t)) { found = h; break; }
        }
        if (found == null) {
            found = new Host();
            found.url = t.url;
            list.add(0, found);
        } else {
            list.remove(found);
            found.url = t.url;
            list.add(0, found);
        }
        found.last = System.currentTimeMillis();
        found.name = (name == null || name.isEmpty()) ? found.name : name;
        if (found.name == null || found.name.isEmpty()) found.name = t.display;
        if (!t.endpoints.isEmpty()) {
            List<String> eps = new ArrayList<String>();
            for (Target.Endpoint e : t.endpoints) eps.add(e.label());
            found.endpoints = eps;
        }
        while (list.size() > MAX) list.remove(list.size() - 1);
        save(c, list);
        sp(c).edit().putString(KEY_URL, t.url).apply();
    }

    /** 链接里的访问密钥 k 是电脑身份；没有 k 的旧链接才退回按完整 URL 识别。 */
    private static boolean sameHost(Host h, Target t) {
        if (h.url.equals(t.url)) return true;
        if (t.code != null && !t.code.isEmpty()) {
            Target old = Target.parse(h.url);
            if (old != null && t.code.equals(old.code)) return true;
        }
        return sameEndpoint(Target.parse(h.url), t);
    }

    /** 按 URL 或访问密钥找同一台设备；地址同步重写 Host.url 后旧 URL 仍能命中。 */
    private static Host findHost(List<Host> list, String url) {
        Target t = Target.parse(url);
        for (Host h : list) {
            if (h.url.equals(url)) return h;
            Target old = Target.parse(h.url);
            if (t != null && t.code != null && !t.code.isEmpty()
                    && old != null && t.code.equals(old.code)) return h;
            if (sameEndpoint(old, t)) return h;
        }
        return null;
    }

    private static int indexOfHost(List<Host> list, String url) {
        Host h = findHost(list, url);
        return h == null ? -1 : list.indexOf(h);
    }

    /**
     * PC 连接成功/地址变化时静默同步过来的最新端点。
     * 同步时同时把 Host.url 重写成包含新端点的短链接，避免 App 重启后退回旧地址。
     */
    static void updateEndpoints(Context c, String url, List<String> endpoints, int port) {
        if (endpoints == null || endpoints.isEmpty()) return;
        List<Host> list = hosts(c);
        Host found = findHost(list, url);
        if (found == null) return;
        boolean changed = false;
        String nextUrl = Target.linkWithEndpoints(found.url, endpoints, port);
        if (nextUrl != null && !nextUrl.equals(found.url)) {
            found.url = nextUrl;
            changed = true;
        }
        if (!found.endpoints.equals(endpoints)) {
            found.endpoints = new ArrayList<String>(endpoints);
            changed = true;
        }
        if (found.lastEndpoint.isEmpty() || !endpoints.contains(found.lastEndpoint)) {
            found.lastEndpoint = endpoints.get(0);
            changed = true;
        }
        if (changed) save(c, list);
        String last = sp(c).getString(KEY_URL, "");
        if (changed && (last.equals(url) || last.equals(nextUrl))) {
            sp(c).edit().putString(KEY_URL, found.url).apply();
        }
    }

    /** 记录本次自动选中的端点和延迟，设备列表/远程页可以据此展示。 */
    static void noteEndpoint(Context c, String url, String endpoint, long latencyMs) {
        List<Host> list = hosts(c);
        Host h = findHost(list, url);
        if (h == null) return;
        h.lastEndpoint = endpoint == null ? "" : endpoint;
        h.lastLatency = latencyMs;
        h.last = System.currentTimeMillis();
        save(c, list);
    }

    static void rename(Context c, String url, String name) {
        String clean = Target.sanitizeHost(name);
        if (clean.isEmpty()) return;
        List<Host> list = hosts(c);
        Host h = findHost(list, url);
        if (h != null) { h.name = clean; save(c, list); }
    }

    static void remove(Context c, String url) {
        List<Host> list = hosts(c);
        int idx = indexOfHost(list, url);
        if (idx >= 0) { list.remove(idx); save(c, list); }
    }

    static String lastUrl(Context c) {
        return sp(c).getString(KEY_URL, "");
    }

    private static void save(Context c, List<Host> list) {
        JSONArray arr = new JSONArray();
        for (Host h : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("url", h.url);
                o.put("name", h.name);
                o.put("last", h.last);
                o.put("lastEndpoint", h.lastEndpoint);
                o.put("lastLatency", h.lastLatency);
                JSONArray eps = new JSONArray();
                for (String ep : h.endpoints) eps.put(ep);
                o.put("endpoints", eps);
                arr.put(o);
            } catch (Exception ignored) { }
        }
        sp(c).edit().putString(KEY_HOSTS, arr.toString()).apply();
    }
}
