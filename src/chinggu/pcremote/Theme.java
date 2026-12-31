package chinggu.pcremote;

import android.content.Context;
import android.content.res.Configuration;

/**
 * 主题与配色。深色/浅色 × 4 套主色，写入 {@link Ui} 的可变色板字段。
 * 所有 Activity 在构造任何控件前都必须先跑一次 {@link I18n#apply}(它会顺带调用本类)，
 * 否则会拿到上一次（或默认深色）的色值。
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
        // 中性色（深浅两套）
        if (dark) {
            Ui.BG = 0xFF101116;
            Ui.SURFACE = 0xFF181920;
            Ui.SURFACE_1 = 0xFF1C1D24;
            Ui.SURFACE_2 = 0xFF24252D;
            Ui.SURFACE_3 = 0xFF2E3039;
            Ui.SURFACE_4 = 0xFF383A44;
            Ui.STROKE = 0xFF35363F;
            Ui.OUTLINE = 0xFF8E909A;
            Ui.OUTLINE_VAR = 0xFF45464F;
            Ui.TEXT = 0xFFE7E1E9;
            Ui.MUTED = 0xFFC6C3CD;
            Ui.FAINT = 0xFF918F99;
            Ui.SURFACE_VARIANT = 0xFF49454F;
            Ui.SECONDARY = 0xFFCCC2DC;
            Ui.DANGER = 0xFFF2B8B5;
            Ui.ERROR_CONTAINER = 0xFF8C1D18;
            Ui.ON_ERROR_CONTAINER = 0xFFFFDAD6;
            Ui.OK = 0xFF8CD8A3;
            Ui.WARN = 0xFFF2C46D;
            Ui.BLUE = 0xFFA8C7FA;
            Ui.ON_BLUE = 0xFF0A315F;
            Ui.MONO_COLOR = 0xFFD5CBE5;
        } else {
            // 浅色中性色随主色微调，避免蓝/绿/橙主题下面板还带一层紫灰
            switch (accent) {
                case 1:
                    Ui.BG = 0xFFF7F9FC; Ui.SURFACE_2 = 0xFFEDF2F8; Ui.SURFACE_3 = 0xFFE4EAF2;
                    Ui.SURFACE_4 = 0xFFDBE1EA; Ui.STROKE = 0xFFDFE4EB; Ui.MONO_COLOR = 0xFF37414D; break;
                case 2:
                    Ui.BG = 0xFFF6FAF6; Ui.SURFACE_2 = 0xFFEDF5EE; Ui.SURFACE_3 = 0xFFE4EDE6;
                    Ui.SURFACE_4 = 0xFFDBE5DD; Ui.STROKE = 0xFFDEE7DF; Ui.MONO_COLOR = 0xFF37413A; break;
                case 3:
                    Ui.BG = 0xFFFCF9F4; Ui.SURFACE_2 = 0xFFF6F1E9; Ui.SURFACE_3 = 0xFFEEE8DE;
                    Ui.SURFACE_4 = 0xFFE5DFD3; Ui.STROKE = 0xFFE7E1D6; Ui.MONO_COLOR = 0xFF443D33; break;
                default:
                    Ui.BG = 0xFFF7F4FB; Ui.SURFACE_2 = 0xFFF1ECF8; Ui.SURFACE_3 = 0xFFE8E2F0;
                    Ui.SURFACE_4 = 0xFFDFD9E9; Ui.STROKE = 0xFFE4DEEA; Ui.MONO_COLOR = 0xFF3B3244; break;
            }
            Ui.SURFACE = 0xFFFFFFFF;
            Ui.SURFACE_1 = 0xFFFFFFFF;
            Ui.OUTLINE = 0xFF79747E;
            Ui.OUTLINE_VAR = 0xFFCAC4D0;
            Ui.TEXT = 0xFF1C1B1F;
            Ui.MUTED = 0xFF49454F;
            Ui.FAINT = 0xFF6F6B77;
            Ui.SURFACE_VARIANT = 0xFFE7E0EC;
            Ui.SECONDARY = 0xFF625B71;
            Ui.DANGER = 0xFFB3261E;
            Ui.ERROR_CONTAINER = 0xFFF9DEDC;
            Ui.ON_ERROR_CONTAINER = 0xFF410E0B;
            Ui.OK = 0xFF1E6B33;
            Ui.WARN = 0xFF8A5A00;
            Ui.BLUE = 0xFF0B5FA5;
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
}
