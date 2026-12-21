package com.termux.app.lemux;

import android.app.Dialog;
import android.content.Context;
import android.media.AudioManager;
import android.os.Build;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.MotionEvent;
import android.view.View;
import android.view.inputmethod.InputMethodManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.termux.R;
import com.termux.shared.data.DataUtils;
import com.termux.shared.interact.ShareUtils;
import com.termux.shared.shell.ShellUtils;
import com.termux.shared.termux.data.TermuxUrlUtils;
import com.termux.shared.termux.extrakeys.ExtraKeysConstants;
import com.termux.shared.termux.extrakeys.ExtraKeysInfo;
import com.termux.shared.termux.extrakeys.ExtraKeysView;
import com.termux.shared.termux.extrakeys.SpecialButton;
import com.termux.shared.termux.settings.properties.TermuxPropertyConstants;
import com.termux.shared.termux.terminal.TermuxTerminalViewClientBase;
import com.termux.shared.termux.terminal.io.TerminalExtraKeys;
import com.termux.terminal.KeyHandler;
import com.termux.terminal.TerminalEmulator;
import com.termux.terminal.TerminalSession;
import com.termux.terminal.TextStyle;
import com.termux.view.TerminalView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/** The terminal, as one of Lemux's own pages. The emulator, the shells and the view that paints
 *  them are Termux's; the bar, the keys, the menus and what every key does are here. */
final class TerminalScreen extends Screen {

    private final Terminals t;
    private TerminalView mTerm;
    private FrameLayout mFrame;
    private TextView mTitle, mSub;
    private LinearLayout mKeysBar;
    private ExtraKeysView mKeys;
    private boolean mShown, mCtrl, mFn, mSubPending;

    TerminalScreen(LemuxActivity a) {
        super(a);
        t = a.terminals();
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        LinearLayout right = Ui.row(a);
        View list = iconButton(a, "list", false, v -> menu());
        list.setContentDescription("Terminals and options");
        View add = iconButton(a, "plus", false, v -> t.addNew());
        add.setContentDescription("New terminal");
        right.addView(add);
        right.addView(list);
        LinearLayout bar = topBar("Terminal", "", right);
        LinearLayout titles = (LinearLayout) bar.getChildAt(1);
        mTitle = (TextView) titles.getChildAt(0);
        mSub = (TextView) titles.getChildAt(1);
        titles.setOnClickListener(v -> menu());
        col.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        mFrame = new FrameLayout(a);
        mTerm = (TerminalView) LayoutInflater.from(a).inflate(R.layout.lemux_terminal, mFrame, false);
        mTerm.setTerminalViewClient(new Keys());
        mTerm.setTextSize(t.fontPx());
        mTerm.setTypeface(t.font());
        mTerm.setKeepScreenOn(t.screenOn());
        // "More" on a selection, a mouse's right button and Ctrl+Alt+M ask for a context menu.
        mTerm.setOnCreateContextMenuListener((menu, v, info) -> textMenu());
        mFrame.addView(mTerm, new FrameLayout.LayoutParams(MATCH, MATCH));
        margins();
        col.addView(mFrame, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        mKeysBar = Ui.column(a);
        mKeysBar.setBackgroundColor(Ui.SURFACE);
        mKeysBar.setPadding(dp(4), 0, dp(4), 0);
        col.addView(mKeysBar, new LinearLayout.LayoutParams(MATCH, WRAP));
        keys();
        t.loadColours();
        return col;
    }

    @Override
    void onShow() {
        mShown = true;
        t.screen(this);
        t.loadBell();
        t.ensureOne();
        mTerm.requestFocus();
        if (!t.props.shouldSoftKeyboardBeHiddenOnStartup()) mTerm.postDelayed(mShowKeyboard, 250);
        cursor(true);
    }

    @Override
    void onHide() {
        mShown = false;
        mTerm.removeCallbacks(mShowKeyboard);
        cursor(false);
        mTerm.clearFocus();
        t.left(this);
    }

    /** The activity left the screen or came back while this page was on top. */
    void visible(boolean on) {
        if (built() && mShown) cursor(on);
    }

    private final Runnable mShowKeyboard = () -> keyboard(true);

    private void keyboard(boolean show) {
        InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm == null) return;
        if (show) { mTerm.requestFocus(); imm.showSoftInput(mTerm, 0); }
        else imm.hideSoftInputFromWindow(mTerm.getWindowToken(), 0);
    }

    // ------------------------------------------------------------------ what Terminals tells us

    /** The current terminal, its name or the list changed. */
    void refresh() {
        TerminalSession s = t.current();
        if (s != null && mTerm.attachSession(s)) mTerm.setTypeface(t.font());
        colours();
        t.started();
        titles();
    }

    private void titles() {
        int i = t.currentIndex(), n = t.count();
        if (i < 0) {
            mTitle.setText("Terminal");
            mSub.setText("Starting");
            return;
        }
        mTitle.setText(t.name(i));
        String d = t.detail(i);
        String where = n > 1 ? (i + 1) + " of " + n : "";
        mSub.setText(where.isEmpty() ? d : d.isEmpty() ? where : where + "  ·  " + d);
    }

    void text() {
        mTerm.onScreenUpdated();
        // cd sends no signal of its own; look at the folder again once the output settles.
        if (mSubPending) return;
        mSubPending = true;
        mTerm.postDelayed(() -> { mSubPending = false; if (mShown) titles(); }, 600);
    }

    void cursor(boolean on) {
        if (on && mTerm.setTerminalCursorBlinkerRate(t.props.getTerminalCursorBlinkRate())) mTerm.setTerminalCursorBlinkerState(true, true);
        else mTerm.setTerminalCursorBlinkerState(false, true);
    }

    void size() { mTerm.setTextSize(t.fontPx()); }
    void awake() { mTerm.setKeepScreenOn(t.screenOn()); }

    void restyle() {
        mTerm.setTypeface(t.font());
        margins();
        keys();
        colours();
        mTerm.onScreenUpdated();
    }

    /** The last terminal closed. */
    void leave() {
        if (a.top() == this) a.pop();
    }

    private void margins() {
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) mTerm.getLayoutParams();
        int h = dp(Math.max(8, t.props.getTerminalMarginHorizontal())), v = dp(t.props.getTerminalMarginVertical());
        lp.setMargins(h, v, h, v);
        mTerm.setLayoutParams(lp);
    }

    /** Programs can change the background; carry it to the edges. */
    private void colours() {
        TerminalSession s = t.current();
        int bg = s == null || s.getEmulator() == null ? Ui.BG : s.getEmulator().mColors.mCurrentColors[TextStyle.COLOR_INDEX_BACKGROUND];
        mFrame.setBackgroundColor(bg);
    }

    // ------------------------------------------------------------------ the row of keys

    void keys() {
        mKeysBar.removeAllViews();
        mKeys = null;
        mKeysBar.setVisibility(t.keysShown() ? View.VISIBLE : View.GONE);
        if (!t.keysShown()) return;
        ExtraKeysInfo info = keysInfo();
        if (info == null) return;
        mKeys = new ExtraKeysView(a, null);
        mKeys.setExtraKeysViewClient(new Extra());
        mKeys.setButtonColors(Ui.TEXT2, 0xFFFFFFFF, 0, Ui.DASH);
        mKeys.setButtonTextAllCaps(t.props.shouldExtraKeysTextBeAllCaps());
        int row = Math.round(dp(36) * t.props.getTerminalToolbarHeightScaleFactor());
        mKeys.reload(info, row);
        for (int i = 0; i < mKeys.getChildCount(); i++) {
            View k = mKeys.getChildAt(i);
            if (!(k instanceof Button)) continue;
            ((Button) k).setTypeface(Ui.MEDIUM);
            ((Button) k).setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            ((Button) k).setLetterSpacing(0f);
            if ("\u21B9".contentEquals(((Button) k).getText())) ((Button) k).setText("TAB"); // too small to read as an arrow
        }
        mKeysBar.addView(mKeys, new LinearLayout.LayoutParams(MATCH, row * info.getMatrix().length));
    }

    /** The extra-keys line of ~/.termux/termux.properties, or ours when it is missing or broken. */
    private ExtraKeysInfo keysInfo() {
        try {
            String keys = (String) t.props.getInternalPropertyValue(TermuxPropertyConstants.KEY_EXTRA_KEYS, true);
            String style = (String) t.props.getInternalPropertyValue(TermuxPropertyConstants.KEY_EXTRA_KEYS_STYLE, true);
            return new ExtraKeysInfo(keys, style, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
        } catch (Exception e) {
            a.toast("The extra-keys line in termux.properties can't be read");
            try {
                return new ExtraKeysInfo(TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS,
                    TermuxPropertyConstants.DEFAULT_IVALUE_EXTRA_KEYS_STYLE, ExtraKeysConstants.CONTROL_CHARS_ALIASES);
            } catch (Exception e2) { return null; }
        }
    }

    private final class Extra extends TerminalExtraKeys {
        Extra() { super(mTerm); }

        @Override
        public void onTerminalExtraKeyButtonClick(View v, String key, boolean ctrl, boolean alt, boolean shift, boolean fn) {
            if (t.current() == null) return;
            switch (key) {
                case "KEYBOARD": toggleKeyboard(); break;
                case "DRAWER": menu(); break;
                case "PASTE": t.onPasteTextFromClipboard(null); break;
                case "SCROLL": if (mTerm.mEmulator != null) mTerm.mEmulator.toggleAutoScrollDisabled(); break;
                default: super.onTerminalExtraKeyButtonClick(v, key, ctrl, alt, shift, fn);
            }
        }
    }

    private void toggleKeyboard() {
        InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) { mTerm.requestFocus(); imm.toggleSoftInput(InputMethodManager.SHOW_FORCED, 0); }
    }

    // ------------------------------------------------------------------ menus

    private void menu() {
        LinearLayout body = Sheets.sheetBody(a, "Terminal", null);
        final Dialog[] d = new Dialog[1];
        final int n = t.count(), cur = t.currentIndex();
        for (int i = 0; i < n; i++) {
            final int at = i;
            Sheets.sheetRow(body, t.name(i), t.detail(i), i == cur, false, v -> { d[0].dismiss(); t.select(at); });
        }
        if (n > 0) body.addView(Sheets.divider(a));
        Sheets.sheetRow(body, "New terminal", null, false, false, v -> { d[0].dismiss(); t.addNew(); });
        if (cur >= 0) {
            Sheets.sheetRow(body, "Rename", null, false, false, v -> { d[0].dismiss(); rename(cur); });
            Sheets.sheetRow(body, "Close " + t.name(cur).toLowerCase(java.util.Locale.US), null, false, true, v -> { d[0].dismiss(); close(cur); });
            Sheets.sheetRow(body, "Text and links", "Share, find links, clear up", false, false, v -> { d[0].dismiss(); textMenu(); });
        }
        Sheets.sheetRow(body, "Terminal settings", "Keys, text size, screen", false, false, v -> { d[0].dismiss(); a.openAppSettings(); });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void rename(final int i) {
        final EditText f = Sheets.field(a, "Name", false);
        f.setText(t.name(i));
        f.selectAll();
        Sheets.panel(a, "Rename terminal", null, f, "Rename", () -> t.rename(i, f.getText().toString().trim()), null, null).show();
    }

    private void close(final int i) {
        TerminalSession s = t.at(i);
        if (s == null) return;
        if (!s.isRunning()) { t.remove(s); return; }
        Sheets.panel(a, "Close " + t.name(i).toLowerCase(java.util.Locale.US) + "?", "Anything still running in it stops.", null,
            "Close", () -> t.close(i), null, null).show();
    }

    private void textMenu() {
        final TerminalSession s = t.current();
        if (s == null) return;
        final String picked = mTerm.getStoredSelectedText();
        LinearLayout body = Sheets.sheetBody(a, "Text and links", null);
        final Dialog[] d = new Dialog[1];
        if (picked != null && !picked.isEmpty())
            Sheets.sheetRow(body, "Share selected text", null, false, false, v -> { d[0].dismiss(); ShareUtils.shareText(a, "Terminal text", picked, null); });
        Sheets.sheetRow(body, "Find links", "Open or copy an address shown here", false, false, v -> { d[0].dismiss(); links(s); });
        Sheets.sheetRow(body, "Share everything in this terminal", null, false, false, v -> { d[0].dismiss(); shareAll(s); });
        Sheets.sheetRow(body, "Paste", null, false, false, v -> { d[0].dismiss(); t.onPasteTextFromClipboard(s); });
        if (mTerm.isAutoFillEnabled()) {
            Sheets.sheetRow(body, "Fill in a username", "From your password manager", false, false, v -> { d[0].dismiss(); mTerm.requestAutoFillUsername(); });
            Sheets.sheetRow(body, "Fill in a password", "From your password manager", false, false, v -> { d[0].dismiss(); mTerm.requestAutoFillPassword(); });
        }
        Sheets.sheetRow(body, "Reset", "When the text has gone odd", false, false, v -> {
            d[0].dismiss();
            s.reset();
            cursor(true);
        });
        d[0] = Sheets.sheet(body);
        d[0].setOnDismissListener(x -> mTerm.onContextMenuClosed(null));
        d[0].show();
    }

    private void shareAll(TerminalSession s) {
        String text = ShellUtils.getTerminalSessionTranscriptText(s, false, true);
        if (text == null) return;
        // Android refuses to pass much more than this between apps.
        text = DataUtils.getTruncatedCommandOutput(text, DataUtils.TRANSACTION_SIZE_LIMIT_IN_BYTES, false, true, false).trim();
        ShareUtils.shareText(a, "Terminal text", text, null);
    }

    private void links(TerminalSession s) {
        List<CharSequence> urls = new ArrayList<>(TermuxUrlUtils.extractUrls(ShellUtils.getTerminalSessionTranscriptText(s, true, true)));
        if (urls.isEmpty()) { a.toast("No links in this terminal"); return; }
        Collections.reverse(urls); // latest first
        LinearLayout body = Sheets.sheetBody(a, "Links", "Tap to open, hold to copy.");
        LinearLayout list = Ui.column(a);
        final Dialog[] d = new Dialog[1];
        for (CharSequence u : urls) {
            final String url = u.toString();
            Sheets.sheetRow(list, url, null, false, false, v -> { d[0].dismiss(); ShareUtils.openUrl(a, url); });
            list.getChildAt(list.getChildCount() - 1).setOnLongClickListener(v -> {
                d[0].dismiss();
                ShareUtils.copyTextToClipboard(a, url);
                a.toast("Copied");
                return true;
            });
        }
        MaxHeightScroll scroll = new MaxHeightScroll(a, dp(420));
        scroll.addView(list, new FrameLayout.LayoutParams(MATCH, WRAP));
        body.addView(scroll, new LinearLayout.LayoutParams(MATCH, WRAP));
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    // ------------------------------------------------------------------ keys and touches

    private final class Keys extends TermuxTerminalViewClientBase {

        @Override
        public float onScale(float scale) {
            if (scale >= 0.9f && scale <= 1.1f) return scale;
            t.stepFont(scale > 1f);
            return 1f;
        }

        @Override
        public void onSingleTapUp(MotionEvent e) {
            TerminalSession s = t.current();
            TerminalEmulator term = s == null ? null : s.getEmulator();
            if (term == null) return;
            if (t.props.shouldOpenTerminalTranscriptURLOnClick()) {
                int[] at = mTerm.getColumnAndRow(e, true);
                java.util.Iterator<CharSequence> it = TermuxUrlUtils.extractUrls(term.getScreen().getWordAtLocation(at[0], at[1])).iterator();
                if (it.hasNext()) { ShareUtils.openUrl(a, it.next().toString()); return; }
            }
            if (!term.isMouseTrackingActive() && !e.isFromSource(InputDevice.SOURCE_MOUSE)) keyboard(true);
        }

        @Override public boolean shouldBackButtonBeMappedToEscape() { return t.props.isBackKeyTheEscapeKey(); }
        @Override public boolean shouldEnforceCharBasedInput() { return t.props.isEnforcingCharBasedInput(); }
        @Override public boolean shouldUseCtrlSpaceWorkaround() { return t.props.isUsingCtrlSpaceWorkaround(); }
        @Override public boolean isTerminalViewSelected() { return true; }
        @Override public void onEmulatorSet() { colours(); cursor(mShown); t.started(); }

        @Override
        public boolean onKeyDown(int code, KeyEvent e, TerminalSession s) {
            if (volume(code, e, true)) return true;
            if (code == KeyEvent.KEYCODE_ENTER && !s.isRunning()) { t.remove(s); return true; }
            if (t.props.areHardwareKeyboardShortcutsDisabled() || !e.isCtrlPressed() || !e.isAltPressed()) return false;
            int c = e.getUnicodeChar(0);
            if (code == KeyEvent.KEYCODE_DPAD_DOWN || c == 'n') t.step(1);
            else if (code == KeyEvent.KEYCODE_DPAD_UP || c == 'p') t.step(-1);
            else if (code == KeyEvent.KEYCODE_DPAD_RIGHT) menu();
            else if (code == KeyEvent.KEYCODE_DPAD_LEFT) a.back();
            else if (c == 'k') toggleKeyboard();
            else if (c == 'm') textMenu();
            else if (c == 'r') rename(t.currentIndex());
            else if (c == 'c') t.addNew();
            else if (c == 'u') links(s);
            else if (c == 'v') t.onPasteTextFromClipboard(s);
            else if (c == '+' || e.getUnicodeChar(KeyEvent.META_SHIFT_ON) == '+') t.stepFont(true);
            else if (c == '-') t.stepFont(false);
            else if (c >= '1' && c <= '9') t.select(c - '1');
            return true;
        }

        @Override public boolean onKeyUp(int code, KeyEvent e) { return volume(code, e, false); }

        /** Volume down held is Ctrl, volume up held is Fn, unless a real keyboard sent it. */
        private boolean volume(int code, KeyEvent e, boolean down) {
            if (t.props.areVirtualVolumeKeysDisabled()) return false;
            InputDevice from = e.getDevice();
            if (from != null && from.getKeyboardType() == InputDevice.KEYBOARD_TYPE_ALPHABETIC) return false;
            if (code == KeyEvent.KEYCODE_VOLUME_DOWN) { mCtrl = down; return true; }
            if (code == KeyEvent.KEYCODE_VOLUME_UP) { mFn = down; return true; }
            return false;
        }

        private boolean sticky(SpecialButton b) {
            Boolean on = mKeys == null ? null : mKeys.readSpecialButton(b, true);
            return on != null && on;
        }

        @Override public boolean readControlKey() { return sticky(SpecialButton.CTRL) || mCtrl; }
        @Override public boolean readAltKey() { return sticky(SpecialButton.ALT); }
        @Override public boolean readShiftKey() { return sticky(SpecialButton.SHIFT); }
        @Override public boolean readFnKey() { return sticky(SpecialButton.FN); }

        @Override
        public boolean onCodePoint(int point, boolean ctrl, TerminalSession s) {
            if (mFn) { fn(point, s); return true; }
            if (!ctrl) return false;
            if (point == 'j' && !s.isRunning()) { t.remove(s); return true; }
            return shortcut(Character.toLowerCase(point));
        }

        /** Ctrl shortcuts for terminals, if ~/.termux/termux.properties sets any. */
        private boolean shortcut(int point) {
            for (Map.Entry<String, Integer> e : TermuxPropertyConstants.MAP_SESSION_SHORTCUTS.entrySet()) {
                Object want = t.props.getInternalPropertyValue(e.getKey(), true);
                if (!(want instanceof Integer) || (Integer) want != point) continue;
                switch (e.getValue()) {
                    case TermuxPropertyConstants.ACTION_SHORTCUT_CREATE_SESSION: t.addNew(); return true;
                    case TermuxPropertyConstants.ACTION_SHORTCUT_NEXT_SESSION: t.step(1); return true;
                    case TermuxPropertyConstants.ACTION_SHORTCUT_PREVIOUS_SESSION: t.step(-1); return true;
                    case TermuxPropertyConstants.ACTION_SHORTCUT_RENAME_SESSION: rename(t.currentIndex()); return true;
                    default: return false;
                }
            }
            return false;
        }

        /** Volume up plus a letter: the keys a phone keyboard doesn't have. */
        private void fn(int point, TerminalSession s) {
            int key = -1, out = -1;
            boolean alt = false;
            int c = Character.toLowerCase(point);
            switch (c) {
                case 'w': key = KeyEvent.KEYCODE_DPAD_UP; break;
                case 'a': key = KeyEvent.KEYCODE_DPAD_LEFT; break;
                case 's': key = KeyEvent.KEYCODE_DPAD_DOWN; break;
                case 'd': key = KeyEvent.KEYCODE_DPAD_RIGHT; break;
                case 'p': key = KeyEvent.KEYCODE_PAGE_UP; break;
                case 'n': key = KeyEvent.KEYCODE_PAGE_DOWN; break;
                case 't': key = KeyEvent.KEYCODE_TAB; break;
                case 'i': key = KeyEvent.KEYCODE_INSERT; break;
                case 'h': out = '~'; break;
                case 'u': out = '_'; break;
                case 'l': out = '|'; break;
                case 'e': out = 27; break;
                case '.': out = 28; break;
                case 'b': case 'f': case 'x': out = c; alt = true; break;
                case '0': key = KeyEvent.KEYCODE_F10; break;
                case 'v': {
                    AudioManager audio = (AudioManager) a.getSystemService(Context.AUDIO_SERVICE);
                    if (audio != null) audio.adjustSuggestedStreamVolume(AudioManager.ADJUST_SAME, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI);
                    break;
                }
                case 'q': case 'k':
                    t.showKeys(!t.keysShown());
                    mFn = false; // the key-up can be lost while the bar moves
                    break;
                default:
                    if (c >= '1' && c <= '9') key = c - '1' + KeyEvent.KEYCODE_F1;
            }
            TerminalEmulator term = s.getEmulator();
            if (key != -1 && term != null)
                s.write(KeyHandler.getCode(key, 0, term.isCursorKeysApplicationMode(), term.isKeypadApplicationMode()));
            else if (out != -1) s.writeCodePoint(alt, out);
        }
    }
}
