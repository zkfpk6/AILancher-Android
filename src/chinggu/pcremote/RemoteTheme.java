package chinggu.pcremote;

/**
 * 全屏远程画布专用色板。
 *
 * <p>远程页不跟随 App 的浅色/主色主题：画布周围必须是稳定深色，避免浅色主题下
 * 白色工具条压住桌面、灰色文字看不清。页面只能引用本类，不得再引用 Ui.SURFACE_* /
 * Ui.MUTED / Ui.TEXT。</p>
 */
final class RemoteTheme {
    private RemoteTheme() {}

    static final int CANVAS = 0xFF000000;
    static final int SURFACE = 0xFF0F120F;
    static final int SURFACE_2 = 0xFF171C17;
    static final int SURFACE_3 = 0xFF202720;
    static final int BORDER = 0xFF2E362F;
    static final int TEXT = 0xFFF3F6F2;
    static final int MUTED = 0xFFA7B2A9;
    static final int FAINT = 0xFF7E8A81;
    static final int PRIMARY = 0xFF9BD5A6;
    static final int ON_PRIMARY = 0xFF0B3A19;
    static final int PRIMARY_CONTAINER = 0xFF2E6B3E;
    static final int ON_PRIMARY_CONTAINER = 0xFFD6F5DC;
    static final int WARN = 0xFFF2C46D;
    static final int DANGER = 0xFFF2B8B5;
    static final int CHROME_BG = 0xFF0F120F;
    /** 横屏右侧竖排 rail 的半透明底色：只压一档亮度，保证图标在亮窗口上也看得清。 */
    static final int RAIL_BG = 0xB30F120F;
    static final int SCRIM = 0x8C000000;
    static final int SCRIM_SOFT = 0x66000000;
    static final int WARN_SOFT = 0x33F2C46D;
    static final int WARN_BORDER = 0x66F2C46D;
    static final int TOAST_BG = 0xF0171C17;
    static final int HANDLE_BG = 0x66000000;
    static final int HANDLE_BORDER = 0x33FFFFFF;
    static final int HANDLE_PILL = 0xCCF3F6F2;
    /** 虚拟鼠标浮层：浅蓝半透明面板，和 UU 的虚拟鼠标同一观感。 */
    static final int VM_BG = 0xE8DCE8F5;
    static final int VM_BORDER = 0x663C4A66;
    static final int VM_BTN = 0xFFF7FAFF;
    static final int VM_BTN_PRESSED = 0xFFC9D8EA;
    static final int VM_TEXT = 0xFF2A3550;
    static final int VM_MUTED = 0xFF5B6A83;
    /** UU 虚拟鼠标实测色：面板 #DEEAFF、描边 #8A8D91、图标 #6B6F75、关闭键 #F1F3F7。 */
    static final int VM_PANEL_FILL = 0xFFDEEAFF;
    static final int VM_PANEL_STROKE = 0xFF8A8D91;
    static final int VM_PANEL_GLYPH = 0xFF6B6F75;
    static final int VM_PANEL_X = 0xFFF1F3F7;
    /** UU 关闭键：24dp 圆底白色 20% + 白色 X，没有灰色描边。 */
    static final int VM_CLOSE_BG = 0x33F0F2F5;
    static final int VM_CLOSE_X = 0xFFFFFFFF;
    static final int VM_INNER_WHITE = 0xFFFFFFFF;
    /** 收起态鼠标球：30dp 深色圆 + 白色小鼠剪影。 */
    static final int VM_BALL = 0xE61D1D1F;
    static final int VM_BALL_ICON = 0xFFFFFFFF;
    static final int VM_BALL_CUT = 0xFF1D1D1F;
    /** 断线横幅：不用全屏遮罩，靠这块暗红胶囊告诉用户“还在重连”。 */
    static final int CONN_BANNER_BG = 0xE6B3261E;

    /* ---- UU 远程 4.52.0 会话壳取色（反编译 values/colors.xml 原值） ---- */
    static final int UU_PANEL = 0xCC242429;
    static final int UU_CARD = 0xE5626269;
    static final int UU_CARD_PRESS = 0xF231353C;
    static final int UU_CARD_DISABLED = 0xB2626269;
    static final int UU_SUB = 0xE5707076;
    static final int UU_TOOLBAR_BG = 0xB2000000;
    static final int UU_DIVIDER = 0x4D86898E;
    static final int UU_RIPPLE = 0x4DA0A0A0;
    static final int UU_WHITE = 0xFFFFFFFF;
    static final int UU_TEXT70 = 0xB2FFFFFF;
    static final int UU_TEXT60 = 0x99FFFFFF;
    static final int UU_TEXT50 = 0x80FFFFFF;
    static final int UU_TEXT40 = 0x66FFFFFF;
    static final int UU_TEXT30 = 0x4DFFFFFF;
    static final int UU_TEXT20 = 0x33FFFFFF;
    static final int UU_BLUE = 0xFF3A7BFC;
    static final int UU_BLUE_DARK = 0xFF275BD6;
    static final int UU_TRACK_OFF = 0x99626269;
    static final int UU_TRACK_OFF_BORDER = 0xB223272D;
    static final int UU_SCRIM = 0x99000000;
    static final int UU_DANGER = 0xFFF26D6D;
    static final int UU_SHADOW = 0x66000000;
    /** UU custom_1：键盘面板实底，避免画面从输入键盘下方透出。 */
    static final int UU_KEYBOARD_BG = 0xFF111114;
    /** UU 键盘按键底色（未选中）与选中态。 */
    static final int UU_KEY = 0xFF2A2B31;
    static final int UU_KEY_PRESS = 0xFF3A3C45;
}
