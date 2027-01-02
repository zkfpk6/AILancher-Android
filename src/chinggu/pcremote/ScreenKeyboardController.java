package chinggu.pcremote;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Color;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 参考 会话键盘抽屉重写：输入法 / 快捷键 / 电脑键盘三页签。
 * 只负责输入能力与面板显隐，不再和旧 ScreenActivity 的 toolHost/keysHost 耦合。
 */
final class ScreenKeyboardController {
    interface Host {
        void kbText(String s);
        void kbTap(int vk);
        void kbKey(int vk, boolean down);
        void kbShortcut(int[] codes, String combo);
        void kbVisibility(boolean shown);
        void kbToast(String s);
    }

    static final class Shortcut {
        String combo;
        String name;
        int[] codes;
        Shortcut(String combo, String name, int... codes) {
            this.combo = combo; this.name = name; this.codes = codes;
        }
    }

    private final ScreenActivity act;
    private final Host host;
    private FrameLayout root;
    private LinearLayout sheet;
    private LinearLayout tabsRow;
    private LinearLayout body;
    private EditText keyboard;
    private boolean shown;
    private int tab = 0;
    private boolean editMode;
    private boolean suppressText;
    private final List<Shortcut> shortcuts = new ArrayList<Shortcut>();
    private final List<Integer> latchedMods = new ArrayList<Integer>();
    private boolean landscape;

    ScreenKeyboardController(ScreenActivity a, Host h) {
        act = a;
        host = h;
        landscape = a.getResources().getConfiguration().orientation
                == android.content.res.Configuration.ORIENTATION_LANDSCAPE;
        loadShortcuts();
        build();
    }

    View root() { return root; }

    boolean isShown() { return shown; }

    void setOrientation(boolean land) {
        landscape = land;
        if (sheet != null) {
            FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
            lp.height = Ui.dp(act, land ? 300 : 370);
            sheet.setLayoutParams(lp);
        }
        if (shown) render();
    }

    private void build() {
        root = new FrameLayout(act);
        root.setLayoutParams(new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        root.setVisibility(View.GONE);

        sheet = new LinearLayout(act);
        sheet.setOrientation(LinearLayout.VERTICAL);
        sheet.setBackground(Ui.round(act, RemoteTheme.参考_KEYBOARD_BG, 16, 0, 0));
        int pad = Ui.dp(act, 12);
        sheet.setPadding(pad, Ui.dp(act, 8), pad, Ui.dp(act, 12));
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, landscape ? 300 : 370),
                Gravity.BOTTOM);
        sheet.setLayoutParams(slp);
        sheet.setClickable(true);

        tabsRow = new LinearLayout(act);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_VERTICAL);
        sheet.addView(tabsRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 36)));

        body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        sheet.addView(body, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        root.addView(sheet);
        keyboard = buildKeyboard();
    }

    void show() {
        if (shown) return;
        shown = true;
        editMode = false;
        latchedMods.clear();
        render();
        host.kbVisibility(true);
        root.setVisibility(View.VISIBLE);
        sheet.setTranslationY(Ui.dp(act, 40));
        sheet.setAlpha(0f);
        sheet.animate().translationY(0).alpha(1f).setDuration(160).start();
        if (tab == 0) showIme();
    }

    void hideNow() {
        if (!shown) return;
        shown = false;
        hideIme();
        root.setVisibility(View.GONE);
        host.kbVisibility(false);
    }

    void hide() {
        if (!shown) return;
        shown = false;
        hideIme();
        host.kbVisibility(false);
        sheet.animate().translationY(Ui.dp(act, 40)).alpha(0f).setDuration(140)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (!shown) root.setVisibility(View.GONE);
                    }
                }).start();
    }

    private void showIme() {
        if (keyboard == null) return;
        keyboard.requestFocus();
        final InputMethodManager im = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im == null) return;
        im.showSoftInput(keyboard, InputMethodManager.SHOW_IMPLICIT);
        keyboard.postDelayed(new Runnable() {
            @Override public void run() {
                if (shown && tab == 0) im.showSoftInput(keyboard, InputMethodManager.SHOW_FORCED);
            }
        }, 120);
    }

    private void hideIme() {
        if (keyboard == null) return;
        InputMethodManager im = (InputMethodManager) act.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (im != null) im.hideSoftInputFromWindow(keyboard.getWindowToken(), 0);
    }

    /* ------------------------------------------------------------ 三个页签 */

    private void render() {
        if (body == null) return;
        body.removeAllViews();
        tabsRow.removeAllViews();
        FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) sheet.getLayoutParams();
        klp.height = Ui.dp(act, landscape ? 300 : 370);
        sheet.setLayoutParams(klp);
        String[] tabs = {"输入法", "快捷键", "电脑键盘"};
        for (int i = 0; i < tabs.length; i++) {
            final int idx = i;
            boolean sel = tab == i;
            TextView tv = Ui.centered(act, tabs[i], 11.5f,
                    sel ? RemoteTheme.参考_WHITE : RemoteTheme.参考_TEXT70, sel);
            tv.setBackground(Ui.round(act, sel ? RemoteTheme.参考_BLUE : RemoteTheme.参考_KEY, 8, 0, 0));
            tv.setClickable(true);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (tab == idx) return;
                    tab = idx;
                    if (tab != 0) hideIme();
                    render();
                    if (tab == 0) showIme();
                }
            });
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    Ui.dp(act, tabs[i].length() > 3 ? 96 : 80), Ui.dp(act, 32));
            tlp.rightMargin = Ui.dp(act, 8);
            tabsRow.addView(tv, tlp);
        }
        if (tab == 0) {
            if (keyboard.getParent() instanceof ViewGroup) {
                ((ViewGroup) keyboard.getParent()).removeView(keyboard);
            }
            body.addView(keyboard, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 48)));
            body.addView(hint("点输入框拉起系统输入法，输入内容实时发送到 Windows；支持回车换行。"));
        } else if (tab == 1) {
            renderShortcuts();
        } else {
            renderPcKeyboard();
        }
    }

    private TextView hint(String zh) {
        TextView tv = Ui.text(act, I18n.t(act, zh), 11.5f, RemoteTheme.参考_TEXT50, false);
        tv.setLineSpacing(Ui.dp(act, 2), 1f);
        tv.setPadding(0, Ui.dp(act, 10), 0, 0);
        return tv;
    }

    private void renderShortcuts() {
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Ui.dp(act, 8), 0, 0);
        head.addView(Ui.text(act, editMode ? "长按拖动快捷键可移动位置哦" : "点按快捷键直接发送到 Windows",
                        11f, RemoteTheme.参考_TEXT50, false),
                new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView action = Ui.text(act, editMode ? "完成" : "编辑", 12f, RemoteTheme.参考_BLUE, true);
        action.setPadding(Ui.dp(act, 10), Ui.dp(act, 4), Ui.dp(act, 4), Ui.dp(act, 4));
        action.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editMode = !editMode;
                if (!editMode) saveShortcuts();
                render();
            }
        });
        head.addView(action);
        body.addView(head);
        if (editMode) {
            TextView add = Ui.text(act, "＋ 添加", 12f, RemoteTheme.参考_BLUE, true);
            add.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 8));
            add.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { addShortcutDialog(); }
            });
            body.addView(add);
        }
        LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < shortcuts.size(); i += 3) {
            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setPadding(0, Ui.dp(act, 8), 0, 0);
            for (int j = 0; j < 3; j++) {
                final int idx = i + j;
                if (idx >= shortcuts.size()) {
                    row.addView(new View(act), new LinearLayout.LayoutParams(0, 1, 1f));
                    continue;
                }
                Shortcut sc = shortcuts.get(idx);
                LinearLayout tile = new LinearLayout(act);
                tile.setOrientation(LinearLayout.VERTICAL);
                tile.setGravity(Gravity.CENTER);
                tile.setBackground(Ui.round(act, RemoteTheme.参考_KEY, 10, 0, 0));
                tile.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 6));
                tile.addView(Ui.centered(act, sc.combo, 11.5f, RemoteTheme.参考_WHITE, true));
                TextView n = Ui.centered(act, sc.name, 10f, RemoteTheme.参考_TEXT60, false);
                n.setPadding(0, Ui.dp(act, 4), 0, 0);
                tile.addView(n);
                if (editMode) tile.setAlpha(0.7f);
                tile.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (editMode) {
                            shortcuts.remove(idx);
                            render();
                        } else {
                            sendShortcut(shortcuts.get(idx));
                        }
                    }
                });
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(act, 58), 1f);
                lp.rightMargin = j == 2 ? 0 : Ui.dp(act, 8);
                row.addView(tile, lp);
            }
            grid.addView(row);
        }
        body.addView(grid);
    }

    private void renderPcKeyboard() {
        body.addView(hint("组合键模式：先点亮 Ctrl / Shift / Alt / Win，再按字符键发送组合；再点一次取消。"));
        final String[][] rows = {
                {"Esc", "1", "2", "3", "4", "5", "6", "7", "8", "9", "0", "Back"},
                {"Tab", "Q", "W", "E", "R", "T", "Y", "U", "I", "O", "P", "Enter"},
                {"Shift", "A", "S", "D", "F", "G", "H", "J", "K", "L", ";", "'"},
                {"Ctrl", "Z", "X", "C", "V", "B", "N", "M", ",", ".", "/", "Space"}
        };
        LinearLayout mods = new LinearLayout(act);
        mods.setOrientation(LinearLayout.HORIZONTAL);
        String[] modNames = {"Ctrl", "Shift", "Alt", "Win"};
        final int[] modCodes = {17, 16, 18, 91};
        for (int i = 0; i < modNames.length; i++) {
            final int code = modCodes[i];
            boolean on = latchedMods.contains(code);
            TextView tv = Ui.centered(act, modNames[i], 11.5f,
                    on ? RemoteTheme.参考_WHITE : RemoteTheme.参考_TEXT70, on);
            tv.setBackground(Ui.round(act, on ? RemoteTheme.参考_BLUE : RemoteTheme.参考_KEY, 8, 0, 0));
            tv.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (latchedMods.contains(code)) latchedMods.remove(Integer.valueOf(code));
                    else latchedMods.add(Integer.valueOf(code));
                    render();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(act, 34), 1f);
            lp.rightMargin = i == modNames.length - 1 ? 0 : Ui.dp(act, 6);
            mods.addView(tv, lp);
        }
        body.addView(mods, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(act, 34)));

        for (final String[] row : rows) {
            LinearLayout r = new LinearLayout(act);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setPadding(0, Ui.dp(act, 5), 0, 0);
            for (int i = 0; i < row.length; i++) {
                final String label = row[i];
                TextView k = Ui.centered(act, label, label.length() > 1 ? 9.5f : 10.5f,
                        RemoteTheme.参考_WHITE, false);
                k.setSingleLine(true);
                k.setBackground(Ui.round(act, RemoteTheme.参考_KEY, 6, 0, 0));
                k.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) { tapPcKey(label); }
                });
                float weight = label.equals("Space") ? 2.4f
                        : (label.equals("Back") || label.equals("Enter") || label.equals("Shift")
                        || label.equals("Ctrl")) ? 1.25f : 1f;
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(act, 40), weight);
                lp.rightMargin = i == row.length - 1 ? 0 : Ui.dp(act, 3);
                r.addView(k, lp);
            }
            body.addView(r);
        }
    }

    private void tapPcKey(String label) {
        int code = pcKeyCode(label);
        if (code == 0) return;
        int[] mods = new int[latchedMods.size()];
        for (int i = 0; i < mods.length; i++) mods[i] = latchedMods.get(i);
        for (int m : mods) host.kbKey(m, true);
        host.kbTap(code);
        for (int i = mods.length - 1; i >= 0; i--) host.kbKey(mods[i], false);
        boolean had = !latchedMods.isEmpty();
        latchedMods.clear();
        if (had) render();
    }

    private int pcKeyCode(String label) {
        if (label.length() == 1) {
            char c = Character.toUpperCase(label.charAt(0));
            if (c >= 'A' && c <= 'Z') return c;
            if (c >= '0' && c <= '9') return c;
            if (label.equals(",")) return 188;
            if (label.equals(".")) return 190;
            if (label.equals("/")) return 191;
            if (label.equals(";")) return 186;
            if (label.equals("'")) return 222;
        }
        if (label.equals("Esc")) return 27;
        if (label.equals("Tab")) return 9;
        if (label.equals("Enter")) return 13;
        if (label.equals("Back")) return 8;
        if (label.equals("Space")) return 32;
        if (label.equals("Shift")) return 16;
        if (label.equals("Ctrl")) return 17;
        if (label.equals("Alt")) return 18;
        if (label.equals("Win")) return 91;
        return 0;
    }

    private void sendShortcut(Shortcut s) {
        if (s.codes.length == 0) return;
        host.kbShortcut(s.codes, s.combo);
    }

    /* ------------------------------------------------------------ 输入连接（沿用实测稳定实现） */

    private EditText buildKeyboard() {
        EditText e = new EditText(act) {
            @Override public InputConnection onCreateInputConnection(EditorInfo outAttrs) {
                InputConnection base = super.onCreateInputConnection(outAttrs);
                if (base == null) return null;
                return new InputConnectionWrapper(base, true) {
                    @Override public boolean commitText(CharSequence text, int newCursorPosition) {
                        sendCommittedText(text);
                        return true;
                    }
                    @Override public boolean setComposingText(CharSequence text, int newCursorPosition) {
                        return true;
                    }
                    @Override public boolean deleteSurroundingText(int beforeLength, int afterLength) {
                        for (int i = 0; i < Math.max(beforeLength, afterLength); i++) host.kbTap(8);
                        return true;
                    }
                    @Override public boolean sendKeyEvent(KeyEvent event) {
                        if (event != null && event.getAction() == KeyEvent.ACTION_DOWN) {
                            if (handleSpecialKey(event.getKeyCode())) return true;
                        }
                        return super.sendKeyEvent(event);
                    }
                };
            }
        };
        e.setBackground(Ui.round(act, RemoteTheme.参考_KEY, 10, 0, 0));
        e.setHint("点这里输入文字，实时发送到 Windows");
        e.setHintTextColor(RemoteTheme.参考_TEXT50);
        e.setTextColor(RemoteTheme.参考_WHITE);
        e.setTextSize(13);
        e.setCursorVisible(true);
        e.setPadding(Ui.dp(act, 12), 0, Ui.dp(act, 12), 0);
        e.setFocusable(true);
        e.setFocusableInTouchMode(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_ACTION_NONE);
        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {
                if (suppressText) return;
                if (before > 0) {
                    for (int i = 0; i < before; i++) host.kbTap(8);
                }
                if (count > 0) sendCommittedText(s.subSequence(start, start + count));
            }
            @Override public void afterTextChanged(Editable s) { }
        });
        e.setOnKeyListener(new View.OnKeyListener() {
            @Override public boolean onKey(View v, int keyCode, KeyEvent event) {
                if (event != null && event.getAction() == KeyEvent.ACTION_DOWN) {
                    return handleSpecialKey(keyCode);
                }
                return true;
            }
        });
        return e;
    }

    private void sendCommittedText(CharSequence text) {
        if (text == null) return;
        String s = text.toString();
        if (s.isEmpty()) return;
        int start = 0;
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '\n') {
                if (i > start) host.kbText(s.substring(start, i));
                host.kbTap(13);
                start = i + 1;
            }
        }
        if (start < s.length()) host.kbText(s.substring(start));
    }

    private boolean handleSpecialKey(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_DEL: host.kbTap(8); return true;
            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER: host.kbTap(13); return true;
            case KeyEvent.KEYCODE_ESCAPE: host.kbTap(27); return true;
            case KeyEvent.KEYCODE_TAB: host.kbTap(9); return true;
            case KeyEvent.KEYCODE_DPAD_LEFT: host.kbTap(37); return true;
            case KeyEvent.KEYCODE_DPAD_UP: host.kbTap(38); return true;
            case KeyEvent.KEYCODE_DPAD_RIGHT: host.kbTap(39); return true;
            case KeyEvent.KEYCODE_DPAD_DOWN: host.kbTap(40); return true;
            default: return false;
        }
    }

    /* ------------------------------------------------------------ 快捷键持久化 */

    private void loadShortcuts() {
        shortcuts.clear();
        String raw = act.getSharedPreferences("ail_remote", Context.MODE_PRIVATE).getString("list", "");
        if (raw != null && !raw.isEmpty()) {
            String[] items = raw.split("\\|");
            for (String it : items) {
                String[] p = it.split("~");
                if (p.length < 3) continue;
                String[] cs = p[2].split(",");
                int[] codes = new int[cs.length];
                try {
                    for (int i = 0; i < cs.length; i++) codes[i] = Integer.parseInt(cs[i]);
                } catch (Exception e) { continue; }
                shortcuts.add(new Shortcut(p[0], p[1], codes));
            }
        }
        if (shortcuts.isEmpty()) {
            shortcuts.add(new Shortcut("Ctrl+C", "复制", 17, 67));
            shortcuts.add(new Shortcut("Ctrl+V", "粘贴", 17, 86));
            shortcuts.add(new Shortcut("Alt+Tab", "切换应用", 18, 9));
            shortcuts.add(new Shortcut("Ctrl+A", "全选", 17, 65));
            shortcuts.add(new Shortcut("Ctrl+Z", "撤销", 17, 90));
            shortcuts.add(new Shortcut("Ctrl+X", "剪切", 17, 88));
            shortcuts.add(new Shortcut("Ctrl+S", "保存", 17, 83));
            shortcuts.add(new Shortcut("Win+D", "桌面", 91, 68));
            shortcuts.add(new Shortcut("Win+Tab", "所有窗口", 91, 9));
            shortcuts.add(new Shortcut("Alt+F4", "关闭窗口", 18, 115));
            shortcuts.add(new Shortcut("Win+L", "锁屏", 91, 76));
            shortcuts.add(new Shortcut("Tab", "Tab", 9));
        }
    }

    private void saveShortcuts() {
        StringBuilder sb = new StringBuilder();
        for (Shortcut s : shortcuts) {
            if (sb.length() > 0) sb.append('|');
            sb.append(s.combo).append('~').append(s.name).append('~');
            for (int i = 0; i < s.codes.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(s.codes[i]);
            }
        }
        act.getSharedPreferences("ail_remote", Context.MODE_PRIVATE)
                .edit().putString("list", sb.toString()).apply();
    }

    private void addShortcutDialog() {
        final EditText name = new EditText(act);
        name.setHint("名称（最多 5 个字）");
        name.setTextSize(13);
        final EditText combo = new EditText(act);
        combo.setHint("按键组合，如 Ctrl+Alt+D");
        combo.setTextSize(13);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 16);
        box.setPadding(p, p / 2, p, 0);
        box.addView(combo);
        box.addView(name);
        new AlertDialog.Builder(act)
                .setTitle("添加快捷键")
                .setView(box)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        String c = combo.getText().toString().trim();
                        String n = name.getText().toString().trim();
                        int[] codes = parseCombo(c);
                        if (codes.length == 0) { host.kbToast("按键组合无法识别"); return; }
                        if (n.isEmpty()) n = c;
                        shortcuts.add(new Shortcut(c, n, codes));
                        saveShortcuts();
                        render();
                    }
                }).show();
    }

    private int[] parseCombo(String text) {
        if (text == null || text.isEmpty()) return new int[0];
        String[] parts = text.split("\\+");
        List<Integer> out = new ArrayList<Integer>();
        for (String raw : parts) {
            String s = raw.trim();
            if (s.isEmpty()) continue;
            String up = s.toUpperCase();
            int code = 0;
            if (up.equals("CTRL")) code = 17;
            else if (up.equals("SHIFT")) code = 16;
            else if (up.equals("ALT")) code = 18;
            else if (up.equals("WIN")) code = 91;
            else if (up.equals("ESC")) code = 27;
            else if (up.equals("TAB")) code = 9;
            else if (up.equals("ENTER")) code = 13;
            else if (up.equals("SPACE")) code = 32;
            else if (up.startsWith("F") && up.length() <= 3) {
                try { int n = Integer.parseInt(up.substring(1)); if (n >= 1 && n <= 12) code = 111 + n; }
                catch (Exception ignored) { }
            } else if (s.length() == 1) {
                char c = Character.toUpperCase(s.charAt(0));
                if ((c >= 'A' && c <= 'Z') || (c >= '0' && c <= '9')) code = c;
            }
            if (code != 0) out.add(Integer.valueOf(code));
        }
        int[] arr = new int[out.size()];
        for (int i = 0; i < arr.length; i++) arr[i] = out.get(i);
        return arr;
    }
}
