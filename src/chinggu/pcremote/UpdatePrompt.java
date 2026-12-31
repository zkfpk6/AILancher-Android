package chinggu.pcremote;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

/**
 * 应用启动时的自身版本检查：静默查询，发现新版本弹一次窗。
 * 入口放在 {@link MainActivity}（配对门也会检查），不在进入控制台后才检查。
 */
final class UpdatePrompt {
    private static boolean checking;

    private UpdatePrompt() {}

    static void maybe(final Activity a) {
        if (a == null || checking || !Prefs.autoCheckUpdate(a)) return;
        checking = true;
        UpdateChecker.check(a, false, new UpdateChecker.Callback() {
            @Override public void onDone(boolean available, final String version, final String url, String error) {
                checking = false;
                if (a.isFinishing() || !available || version == null || version.isEmpty()) return;
                if (UpdateChecker.compare(version, UpdateChecker.currentVersion(a)) <= 0) return;
                if (version.equals(Prefs.updatePrompted(a))) return;
                Prefs.setUpdatePrompted(a, version);
                Ui.dialog(a,
                        I18n.t(a, "发现新版本") + " " + version,
                        I18n.t(a, "当前版本") + " " + UpdateChecker.currentVersion(a),
                        I18n.t(a, "去更新"), I18n.t(a, "稍后"),
                        new Runnable() {
                            @Override public void run() {
                                try {
                                    String u = url == null || url.isEmpty()
                                            ? "https://github.com/zkfpk6/AILancher-Android/releases" : url;
                                    a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                                } catch (Exception ignored) { }
                            }
                        }).show();
            }
        });
    }
}
