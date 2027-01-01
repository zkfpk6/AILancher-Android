package chinggu.pcremote;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 主题与配色。深色/浅色 × 4 套主色，写入 {@link Ui} 的可变色板字段。
 *
 * <p>这里是全应用唯一的颜色出口。页面不得再写 0x 颜色，也不得用「看起来差不多」的
 * 临时色去补某个页面的对比度；缺语义色时先在本类补 token，再改页面。</p>
 *
 * <p>所有 Activity 在构造任何控件前都必须先跑一次 {@link I18n#apply}(它会顺带调用本类)，
 * 否则会拿到上一次（或默认深色）的色值。</p>
 */
final class Theme {
    static final String SYSTEM = "system";
    static final String LIGHT = "light";
    static final String DARK = "dark";

    /** 主色名称（界面上的四个色点用它做无障碍描述）。 */
    static final String[] ACCENT_ZH = {"紫", "蓝", "绿", "橙"};

    /** 主题签名变化计数：界面在 onResume 时对比自己的记录，不一致就重建，避免半旧半新。 */
    private static int generation;
    private static int lastAccent = -1;
    private static boolean lastDark = true;
    private static final java.util.WeakHashMap<android.app.Activity, Integer> SEEN =
            new java.util.WeakHashMap<android.app.Activity, Integer>();

    private Theme() {}

    /**
     * 必须在 Activity 的 {@code super.onCreate} 之前调用：选深/浅两套 windowBackground。
     * 否则浅色主题下系统启动窗口仍用清单里的深色底，切主题会先闪一帧黑。
     */
    static void applyWindow(android.app.Activity a) {
        if (a == null) return;
        a.setTheme(isDark(a) ? R.style.AppTheme_Dark : R.style.AppTheme_Light);
    }

    /**
     * 每个 Activity 在 onCreate / onResume 里（I18n.apply 之后）调用：
     * 首次只记录当前主题代数；之后发现代数变了就重建自己。
     */
    static void sync(android.app.Activity a) {
        if (a == null || a.isFinishing()) return;
        systemBars(a);
        Integer seen = SEEN.get(a);
        if (seen == null) { SEEN.put(a, generation); return; }
        if (seen != generation) {
            SEEN.put(a, generation);
            a.recreate();
        }
    }

    /** 就地换肤后调用：把当前代数记到该 Activity 名下，避免 onResume 又重建一次。 */
    static void adopt(android.app.Activity a) {
        if (a == null) return;
        SEEN.put(a, generation);
    }

    /** 浅色主题下把状态栏/导航栏图标改成深色，否则白字压在浅底上看不清。 */
    @SuppressWarnings("deprecation")
    static void systemBars(android.app.Activity a) {
        android.view.View v = a.getWindow().getDecorView();
        int flags = v.getSystemUiVisibility();
        int light = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
                | android.view.View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        v.setSystemUiVisibility(Ui.dark ? (flags & ~light) : (flags | light));
    }

    static void apply(Context c) {
        String mode = Prefs.theme(c);
        boolean dark = DARK.equals(mode)
                || (SYSTEM.equals(mode) && isSystemDark(c));
        int accent = Prefs.accent(c);
        if (dark != lastDark || accent != lastAccent) {
            lastDark = dark;
            lastAccent = accent;
            generation++;
        }
        Ui.dark = dark;
        Ui.RIPPLE_TINT = dark ? 0x38FFFFFF : 0x1F000000;

        if (dark) {
            // 深色石墨绿灰：中性色统一由这里给出，主色只换 accent 一组。
            Ui.BG = 0xFF0E1110;
            Ui.SURFACE = 0xFF171B18;
            Ui.SURFACE_1 = 0xFF1C211D;
            Ui.SURFACE_2 = 0xFF232A25;
            Ui.SURFACE_3 = 0xFF2C342E;
            Ui.SURFACE_4 = 0xFF364039;
            Ui.DIVIDER = 0xFF3A443D;
            Ui.CARD_BORDER = 0xFF3A443D;
            Ui.CONTROL_BORDER = 0xFF5D6A60;
            Ui.STROKE = Ui.DIVIDER;
            Ui.OUTLINE = Ui.CONTROL_BORDER;
            Ui.OUTLINE_VAR = Ui.DIVIDER;
            Ui.TEXT = 0xFFE8EFE9;
            Ui.MUTED = 0xFFC3CCC4;
            Ui.FAINT = 0xFF93A098;
            Ui.DISABLED_TEXT = 0xFF6B756D;
            Ui.SURFACE_VARIANT = Ui.SURFACE_3;
            Ui.SECONDARY = 0xFFC3CCC4;
            Ui.DANGER = 0xFFF2B8B5;
            Ui.ERROR_CONTAINER = 0xFF8C1D18;
            Ui.ON_ERROR_CONTAINER = 0xFFFFDAD6;
            Ui.OK = 0xFF8CD8A3;
            Ui.WARN = 0xFFF2C46D;
            Ui.SLOW = 0xFFF0A65C;
            Ui.BLUE = 0xFFA8C7FA;
            Ui.OK_SOFT = Ui.tint(Ui.OK, 0x22);
            Ui.WARN_SOFT = Ui.tint(Ui.WARN, 0x22);
            Ui.DANGER_SOFT = Ui.tint(Ui.DANGER, 0x33);
            Ui.INFO_SOFT = Ui.tint(Ui.BLUE, 0x33);
            Ui.ON_BLUE = 0xFF0A315F;
            Ui.MONO_COLOR = 0xFFD5CBE5;
        } else {
            // 浅色四套主色分别带一点自己的底色，但中性色不再残留紫灰。
            switch (accent) {
                case 1: // 蓝
                    Ui.BG = 0xFFF4F6FA;
                    Ui.SURFACE = 0xFFFFFFFF;
                    Ui.SURFACE_1 = 0xFFFFFFFF;
                    Ui.SURFACE_2 = 0xFFEAF0F8;
                    Ui.SURFACE_3 = 0xFFE1E9F4;
                    Ui.SURFACE_4 = 0xFFD8E1EE;
                    Ui.DIVIDER = 0xFFC0CBD9;
                    Ui.CARD_BORDER = 0xFFBAC6D4;
                    Ui.CONTROL_BORDER = 0xFF6B7787;
                    Ui.TEXT = 0xFF121820;
                    Ui.MUTED = 0xFF46505D;
                    Ui.FAINT = 0xFF626F7C;
                    Ui.DISABLED_TEXT = 0xFF95A0AB;
                    Ui.MONO_COLOR = 0xFF37414D;
                    break;
                case 2: // 绿
                    Ui.BG = 0xFFF4F7F4;
                    Ui.SURFACE = 0xFFFFFFFF;
                    Ui.SURFACE_1 = 0xFFFFFFFF;
                    Ui.SURFACE_2 = 0xFFEDF3EE;
                    Ui.SURFACE_3 = 0xFFE4ECE6;
                    Ui.SURFACE_4 = 0xFFDCE6DF;
                    Ui.DIVIDER = 0xFFC2CEC5;
                    Ui.CARD_BORDER = 0xFFBCC8BF;
                    Ui.CONTROL_BORDER = 0xFF6E7A71;
                    Ui.TEXT = 0xFF131A15;
                    Ui.MUTED = 0xFF46524A;
                    Ui.FAINT = 0xFF647166;
                    Ui.DISABLED_TEXT = 0xFF98A39A;
                    Ui.MONO_COLOR = 0xFF37413A;
                    break;
                case 3: // 橙
                    Ui.BG = 0xFFFBF7F1;
                    Ui.SURFACE = 0xFFFFFFFF;
                    Ui.SURFACE_1 = 0xFFFFFFFF;
                    Ui.SURFACE_2 = 0xFFF6EFE5;
                    Ui.SURFACE_3 = 0xFFEFE6D9;
                    Ui.SURFACE_4 = 0xFFE7DDCE;
                    Ui.DIVIDER = 0xFFD2C5B2;
                    Ui.CARD_BORDER = 0xFFCCC0AD;
                    Ui.CONTROL_BORDER = 0xFF7A6C5A;
                    Ui.TEXT = 0xFF1C1710;
                    Ui.MUTED = 0xFF554A3D;
                    Ui.FAINT = 0xFF746657;
                    Ui.DISABLED_TEXT = 0xFFA89B8A;
                    Ui.MONO_COLOR = 0xFF443D33;
                    break;
                default: // 紫
                    Ui.BG = 0xFFF7F4FA;
                    Ui.SURFACE = 0xFFFFFFFF;
                    Ui.SURFACE_1 = 0xFFFFFFFF;
                    Ui.SURFACE_2 = 0xFFF1EBF7;
                    Ui.SURFACE_3 = 0xFFEAE2F1;
                    Ui.SURFACE_4 = 0xFFE2D8EA;
                    Ui.DIVIDER = 0xFFC9BED4;
                    Ui.CARD_BORDER = 0xFFC4B9CF;
                    Ui.CONTROL_BORDER = 0xFF74677F;
                    Ui.TEXT = 0xFF19131F;
                    Ui.MUTED = 0xFF4D4357;
                    Ui.FAINT = 0xFF6C6076;
                    Ui.DISABLED_TEXT = 0xFFA096AB;
                    Ui.MONO_COLOR = 0xFF3B3244;
                    break;
            }
            Ui.STROKE = Ui.DIVIDER;
            Ui.OUTLINE = Ui.CONTROL_BORDER;
            Ui.OUTLINE_VAR = Ui.DIVIDER;
            Ui.SURFACE_VARIANT = Ui.SURFACE_3;
            Ui.SECONDARY = Ui.MUTED;
            Ui.DANGER = 0xFFB3261E;
            Ui.ERROR_CONTAINER = 0xFFF9DEDC;
            Ui.ON_ERROR_CONTAINER = 0xFF410E0B;
            Ui.OK = 0xFF1E6B33;
            Ui.WARN = 0xFF8A5A00;
            Ui.SLOW = 0xFF8A4B00;
            Ui.BLUE = 0xFF0B5FA5;
            Ui.OK_SOFT = Ui.tint(Ui.OK, 0x1F);
            Ui.WARN_SOFT = Ui.tint(Ui.WARN, 0x1F);
            Ui.DANGER_SOFT = Ui.tint(Ui.DANGER, 0x1F);
            Ui.INFO_SOFT = Ui.tint(Ui.BLUE, 0x1F);
            Ui.ON_BLUE = 0xFFFFFFFF;
        }

        // 主色（深/浅各一套：primary, onPrimary, container, onContainer, pressed）
        int p, onP, pc, onPc, pressed;
        if (dark) {
            switch (accent) {
                case 1:  p = 0xFFA8C7FA; onP = 0xFF0A315F; pc = 0xFF004A77; onPc = 0xFFD1E4FF; pressed = 0xFF8FAEE0; break;
                case 2:  p = 0xFF9BD5A6; onP = 0xFF0B3A19; pc = 0xFF2E6B3E; onPc = 0xFFD6F5DC; pressed = 0xFF82BC8D; break;
                case 3:  p = 0xFFF2C46D; onP = 0xFF3A2A00; pc = 0xFF6E5210; onPc = 0xFFFFE7A8; pressed = 0xFFD8AC57; break;
                default: p = 0xFFD0BCFF; onP = 0xFF381E72; pc = 0xFF4F378B; onPc = 0xFFEADDFF; pressed = 0xFFBBA4F5; break;
            }
        } else {
            switch (accent) {
                case 1:  p = 0xFF0B57D0; onP = 0xFFFFFFFF; pc = 0xFFD3E3FD; onPc = 0xFF041E49; pressed = 0xFF0842A0; break;
                case 2:  p = 0xFF2E6B3E; onP = 0xFFFFFFFF; pc = 0xFFC7EFCB; onPc = 0xFF0B3A19; pressed = 0xFF23552F; break;
                case 3:  p = 0xFF8A5A00; onP = 0xFFFFFFFF; pc = 0xFFFFDEA6; onPc = 0xFF2A1800; pressed = 0xFF6E4800; break;
                default: p = 0xFF6750A4; onP = 0xFFFFFFFF; pc = 0xFFEADDFF; onPc = 0xFF21005D; pressed = 0xFF7F67BE; break;
            }
        }
        Ui.PRIMARY = p;
        Ui.ACCENT = p;
        Ui.ON_PRIMARY = onP;
        Ui.ON_ACCENT = onP;
        Ui.PRIMARY_CONTAINER = pc;
        Ui.ON_PRIMARY_CONTAINER = onPc;
        Ui.ACCENT_PRESSED = pressed;
        Ui.SECONDARY_CONTAINER = pc;
        Ui.ON_SECONDARY_CONTAINER = onPc;
    }

    static boolean isSystemDark(Context c) {
        int mode = c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    /** 当前实际生效的是否深色（用于设置页回显）。 */
    static boolean isDark(Context c) {
        String mode = Prefs.theme(c);
        return DARK.equals(mode) || (SYSTEM.equals(mode) && isSystemDark(c));
    }

    static String modeLabel(Context c, String mode) {
        if (LIGHT.equals(mode)) return I18n.t(c, "浅色");
        if (DARK.equals(mode)) return I18n.t(c, "深色");
        return I18n.t(c, "跟随系统");
    }

    /** 设置页四个主色点的唯一来源，避免页面写死紫/蓝/绿/橙。 */
    static int[] accentSwatches(boolean dark) {
        return dark
                ? new int[]{0xFFD0BCFF, 0xFFA8C7FA, 0xFF9BD5A6, 0xFFF2C46D}
                : new int[]{0xFF6750A4, 0xFF0B57D0, 0xFF2E6B3E, 0xFF8A5A00};
    }
}
