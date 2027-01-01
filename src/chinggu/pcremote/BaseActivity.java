package chinggu.pcremote;

import android.app.Activity;
import android.os.Bundle;

/**
 * 所有普通页面的基类：在 Activity 创建窗口之前先按当前深/浅色选中对应主题。
 *
 * <p>只改 {@code getWindow().setBackgroundDrawable(...)} 不够：系统在 Activity 创建前
 * 会先用清单里的主题画启动窗口，深色主题的 windowBackground 会在切到浅色时闪一帧黑。
 * 因此必须在 {@code super.onCreate} 之前 {@code setTheme}，并使用带正确 windowBackground
 * 的 Light/Dark 主题；启动窗口本身则由 windowDisablePreview 关掉。</p>
 *
 * <p>扫码页固定黑底（相机预览），继续直接继承 Activity，不走这里。</p>
 */
public abstract class BaseActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        Theme.applyWindow(this);
        super.onCreate(b);
        Insets.enable(this);
    }
}
