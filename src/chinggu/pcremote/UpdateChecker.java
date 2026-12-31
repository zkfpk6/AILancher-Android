package chinggu.pcremote;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;

/** Android自动检查更新：查询 AILancher-Android 最新 Release，支持 GitHub Token 与镜像站前缀。 */
final class UpdateChecker {
    interface Callback {
        void onDone(boolean available, String version, String url, String error);
    }

    private static final String API = "https://api.github.com/repos/zkfpk6/AILancher-Android/releases/latest";

    private UpdateChecker() {}

    static String currentVersion(Context c) {
        try {
            PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return pi.versionName == null ? "0.0.0" : pi.versionName;
        } catch (Exception e) {
            return "0.0.0";
        }
    }

    static boolean hasUpdate(Context c) {
        String latest = Prefs.updateVersion(c);
        return !latest.isEmpty() && compare(latest, currentVersion(c)) > 0;
    }

    static int compare(String a, String b) {
        String[] x = clean(a).split("\\.");
        String[] y = clean(b).split("\\.");
        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int xv = i < x.length ? parse(x[i]) : 0;
            int yv = i < y.length ? parse(y[i]) : 0;
            if (xv != yv) return xv < yv ? -1 : 1;
        }
        return 0;
    }

    private static String clean(String v) {
        if (v == null) return "0";
        v = v.trim();
        if (v.startsWith("v") || v.startsWith("V")) v = v.substring(1);
        int dash = v.indexOf('-');
        if (dash > 0) v = v.substring(0, dash);
        return v.isEmpty() ? "0" : v;
    }

    private static int parse(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }

    static void check(final Context ctx, final boolean force, final Callback cb) {
        final Context c = ctx.getApplicationContext();
        long at = Prefs.updateCheckedAt(c);
        if (!force && at > 0 && System.currentTimeMillis() - at < 24L * 3600 * 1000) {
            if (cb != null) cb.onDone(hasUpdate(c), Prefs.updateVersion(c), Prefs.updateUrl(c), Prefs.updateError(c));
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                final Handler main = new Handler(Looper.getMainLooper());
                boolean available = false;
                String version = "";
                String url = "https://github.com/zkfpk6/AILancher-Android/releases";
                String error = null;
                try {
                    String api = API;
                    if (Prefs.mirrorEnabled(c)) {
                        String prefix = firstMirrorPrefix(Prefs.mirrorsJson(c));
                        if (!prefix.isEmpty()) {
                            if (!prefix.endsWith("/")) prefix += "/";
                            api = prefix + API;
                        }
                    }
                    HttpURLConnection conn = (HttpURLConnection) new URL(api).openConnection();
                    conn.setConnectTimeout(8000);
                    conn.setReadTimeout(10000);
                    conn.setRequestProperty("Accept", "application/vnd.github+json");
                    conn.setRequestProperty("User-Agent", "AILancher-Android");
                    String token = Prefs.githubToken(c);
                    if (token != null && !token.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token);
                    int code = conn.getResponseCode();
                    InputStream in = code >= 200 && code < 300 ? conn.getInputStream() : conn.getErrorStream();
                    StringBuilder sb = new StringBuilder();
                    if (in != null) {
                        BufferedReader br = new BufferedReader(new InputStreamReader(in, "UTF-8"));
                        String line;
                        while ((line = br.readLine()) != null) sb.append(line);
                        br.close();
                    }
                    if (code < 200 || code >= 300) throw new IllegalStateException("HTTP " + code);
                    JSONObject o = new JSONObject(sb.toString());
                    String tag = o.optString("tag_name", o.optString("name", ""));
                    if (!tag.isEmpty()) version = tag.startsWith("v") || tag.startsWith("V") ? tag.substring(1) : tag;
                    if (o.optString("html_url", "").length() > 0) url = o.optString("html_url");
                    JSONArray assets = o.optJSONArray("assets");
                    if (assets != null) {
                        for (int i = 0; i < assets.length(); i++) {
                            JSONObject a = assets.optJSONObject(i);
                            if (a == null) continue;
                            String n = a.optString("name", "");
                            if (n.endsWith(".apk")) {
                                String bu = a.optString("browser_download_url", "");
                                if (!bu.isEmpty()) url = bu;
                                break;
                            }
                        }
                    }
                    available = !version.isEmpty() && compare(version, currentVersion(c)) > 0;
                } catch (Exception e) {
                    error = e.getMessage() == null ? e.toString() : e.getMessage();
                    // 保留上一次“发现新版本”的结果，避免离线时误清
                    if (Prefs.updateVersion(c).isEmpty()) version = "";
                }
                if (error == null) Prefs.saveUpdateCheck(c, available ? version : "", available ? url : "", "");
                else {
                    Prefs.saveUpdateCheck(c, Prefs.updateVersion(c), Prefs.updateUrl(c), error);
                }
                final boolean av = available || (error != null && hasUpdate(c));
                final String fv = available ? version : Prefs.updateVersion(c);
                final String fu = available ? url : Prefs.updateUrl(c);
                final String fe = error;
                main.post(new Runnable() {
                    @Override public void run() {
                        if (cb != null) cb.onDone(av, fv, fu, fe);
                    }
                });
            }
        }, "update-check");
        t.setDaemon(true);
        t.start();
    }

    private static String firstMirrorPrefix(String mirrorsJson) {
        if (mirrorsJson == null || mirrorsJson.isEmpty()) return "";
        try {
            JSONArray arr = new JSONArray(mirrorsJson);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                boolean enabled = o.optBoolean("enabled", true);
                String p = o.optString("prefix", o.optString("url", ""));
                if (enabled && !p.isEmpty()) return p;
            }
            if (arr.length() > 0) {
                JSONObject o = arr.optJSONObject(0);
                if (o != null) return o.optString("prefix", o.optString("url", ""));
            }
        } catch (Exception ignored) { }
        return "";
    }
}
