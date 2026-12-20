package com.termux.app.lemux;

import android.annotation.SuppressLint;
import android.app.Dialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;

/**
 * The native side of Lemux. TermuxActivity extends this (see patch-termux.py): Termux's terminal
 * becomes a tab behind a stack of chat screens, and the hooks below let the chat drive it.
 */
public abstract class LemuxActivity extends androidx.appcompat.app.AppCompatActivity {

    // ------------------------------------------------------------------ hooks TermuxActivity fills in

    protected abstract void ensureBootstrap(Runnable done);
    protected abstract void startBackgroundService();
    protected abstract String terminalTitle();
    protected abstract String terminalSubtitle();
    protected abstract int terminalSessionCount();
    protected abstract int terminalCurrentSession();
    protected abstract String terminalSessionLabel(int i);
    protected abstract String terminalSessionDetail(int i);
    protected abstract void switchTerminalSession(int i);
    protected abstract void closeTerminalSession(int i);
    protected abstract void renameTerminalSession(int i, String name);
    protected abstract int terminalFontDp();
    protected abstract void stepTerminalFont(boolean larger);
    protected abstract boolean terminalKeepScreenOn();
    protected abstract void setTerminalKeepScreenOn(boolean on);
    protected abstract boolean terminalExtraKeysShown();
    protected abstract void setTerminalExtraKeysShown(boolean shown);
    protected abstract void newTerminalSession();
    protected abstract void runInTerminal(String command);
    /** Focus (and so the keyboard) moves to the terminal when shown and leaves it when hidden. */
    protected abstract void onTerminalTabShown(boolean shown);

    // ------------------------------------------------------------------ state

    final Handler mMain = new Handler(Looper.getMainLooper());
    SharedPreferences mPrefs;
    private View mTerminalArea;
    private View mShell;
    private LinearLayout mTermColumn;
    private FrameLayout mScreens;
    private TextView mTermTitle, mTermSub;
    private final ArrayList<Screen> mStack = new ArrayList<>();
    private boolean mOnTerminal;
    private boolean mStarted;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Crash.install(this);
        mPrefs = getSharedPreferences("lemux", MODE_PRIVATE);
        Ui.init(this);
        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(Ui.BG);
            getWindow().setNavigationBarColor(Ui.BG);
        }
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    }

    /** Called by the subclass once its layout is set: wraps the terminal area in the Lemux shell. */
    protected final void installChat(View terminalArea) {
        ViewGroup root = (ViewGroup) terminalArea.getParent();
        int index = root.indexOfChild(terminalArea);
        root.removeView(terminalArea);
        mTerminalArea = terminalArea;
        mShell = buildShell(terminalArea);
        ViewGroup.LayoutParams lp = root instanceof LinearLayout
            ? new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
            : new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        root.addView(mShell, index, lp);
        setRoot(new WelcomeScreen(this, WelcomeScreen.PREPARING));
        showTab(false);
        ensureBootstrap(this::afterBootstrap);
    }

    private View buildShell(View terminalArea) {
        FrameLayout shell = new FrameLayout(this);
        shell.setBackgroundColor(Ui.BG);

        mTermColumn = Ui.column(this);
        mTermColumn.setBackgroundColor(Ui.BG);
        LinearLayout bar = Ui.row(this);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setMinimumHeight(dp(56));
        LinearLayout backChat = Ui.row(this);
        backChat.setPadding(dp(10), 0, dp(14), 0);
        backChat.setBackground(Ui.ripple(this, Ui.SURFACE, 18, Ui.BORDER));
        backChat.addView(Screen.icon(this, "back", Ui.TEXT, 18));
        TextView backLabel = Ui.semi(this, 14, Ui.TEXT, "Chat");
        backChat.addView(backLabel);
        Ui.margins(backLabel, dp(4), 0, 0, 0);
        backChat.setContentDescription("Back to chats");
        backChat.setOnClickListener(v -> showTab(false));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(36));
        blp.rightMargin = dp(8);
        bar.addView(backChat, blp);
        LinearLayout titles = Ui.column(this);
        titles.setPadding(dp(4), 0, dp(4), 0);
        mTermTitle = Ui.semi(this, 16, Ui.TEXT, "Terminal");
        mTermTitle.setSingleLine(true);
        mTermSub = Ui.text(this, 12, Ui.MUTED, "");
        mTermSub.setSingleLine(true);
        mTermSub.setEllipsize(android.text.TextUtils.TruncateAt.END);
        titles.addView(mTermTitle);
        titles.addView(mTermSub);
        titles.setOnClickListener(v -> openAppDrawer());
        bar.addView(titles, Ui.weight());
        bar.addView(Screen.iconButton(this, "list", false, v -> openAppDrawer()));
        bar.addView(Screen.iconButton(this, "plus", false, v -> newTerminalSession()));
        mTermColumn.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        mTermColumn.addView(terminalArea, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        shell.addView(mTermColumn, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        mScreens = new FrameLayout(this);
        mScreens.setBackgroundColor(Ui.BG);
        mScreens.setClickable(true);
        shell.addView(mScreens, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        return shell;
    }

    private int dp(float v) { return Ui.dp(this, v); }

    // ------------------------------------------------------------------ starting up

    private void afterBootstrap() {
        Lemux.ensureHome();
        try { startBackgroundService(); } catch (Exception ignored) {}
        mStarted = true;
        if (Lemux.installed()) work(() -> Lemux.healInstalled(this));
        String crash = Crash.last(this);
        if (crash != null) { setRoot(new CrashScreen(this, crash)); return; }
        route();
    }

    /** Where the app belongs now: installing Hermes, picking a provider, or home. */
    void route() {
        if (!Lemux.installed()) { setRoot(new WelcomeScreen(this, WelcomeScreen.INSTALL)); return; }
        if (!Agents.configured(this)) { setRoot(new WelcomeScreen(this, WelcomeScreen.PROVIDER)); return; }
        goHome();
    }

    void goHome() {
        String homeId = Agents.homeAgent(this);
        setRoot(new ChatScreen(this, homeId, Agents.mainChat(this, homeId), null));
        Gateway.get().ensure(this, false);
    }

    /** Switches to the requested agent/session cleanly without stacking duplicate ChatScreens. */
    void openChat(String agentId, String session) {
        String targetAgent = agentId == null ? Agents.homeAgent(this) : agentId;
        String targetSession = session == null ? Agents.mainChat(this, targetAgent) : session;
        if (!mStack.isEmpty() && mStack.get(0) instanceof ChatScreen) {
            while (mStack.size() > 1) pop();
            ((ChatScreen) mStack.get(0)).switchAgent(targetAgent, targetSession);
        } else {
            setRoot(new ChatScreen(this, targetAgent, targetSession, null));
        }
        showTab(false);
    }

    boolean started() { return mStarted; }

    String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        if (mStarted && !mOnTerminal && Lemux.installed() && Gateway.get().state() != Gateway.State.STARTING
            && Agents.configured(this)) Gateway.get().ensure(this, false);
    }

    @Override
    protected void onPause() {
        Composer c = composer();
        if (c != null) c.mDictation.stopDictation(true);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        Composer c = composer();
        if (c != null) c.mDictation.stopDictation(false);
        for (Screen s : new ArrayList<>(mStack)) s.onDestroy();
        mStack.clear();
        mMain.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @SuppressLint("MissingSuperCall") // back() ends in moveTaskToBack, not finish
    @Override
    public void onBackPressed() {
        Composer c = composer();
        if (c != null && c.mDictation.listening()) { c.mDictation.stopDictation(true); return; }
        if (mOnTerminal) { showTab(false); return; }
        back();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != Dictation.REQ_MIC) return;
        Composer c = composer();
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (c != null) c.startDictation();
        } else {
            toast("Dictation needs the microphone permission");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        Screen t = top();
        if (t != null && t.onActivityResult(requestCode, resultCode, data)) return;
        Composer c = composer();
        if (c != null) c.onActivityResult(requestCode, resultCode, data);
    }

    private Composer composer() {
        Screen s = top();
        return s == null ? null : s.composer();
    }

    // ------------------------------------------------------------------ screens

    Screen top() { return mStack.isEmpty() ? null : mStack.get(mStack.size() - 1); }

    void push(Screen s) {
        hideKeyboard();
        final Screen under = top();
        if (under != null) under.onHide();
        mStack.add(s);
        View v = s.view();
        if (v.getParent() != null) ((ViewGroup) v.getParent()).removeView(v);
        if (v.getBackground() == null) v.setBackgroundColor(Ui.BG);
        v.setVisibility(View.VISIBLE);
        mScreens.addView(v, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (under != null && BotView.motion(this)) {
            v.setAlpha(1f);
            v.setTranslationX(dp(24));
            v.animate().translationX(0f).setDuration(160)
                .withEndAction(() -> { if (top() != under && under.built()) under.view().setVisibility(View.GONE); })
                .start();
        } else if (under != null) {
            under.view().setVisibility(View.GONE);
        }
        if (!mOnTerminal) s.onShow();
    }

    void pop() {
        if (mStack.size() <= 1) return;
        hideKeyboard();
        Screen s = mStack.remove(mStack.size() - 1);
        s.onHide();
        s.onDestroy();
        mScreens.removeView(s.view());
        Screen t = top();
        t.view().setVisibility(View.VISIBLE);
        t.view().setAlpha(1f);
        if (!mOnTerminal) t.onShow();
    }

    /** Pops down to the screen below {@code keep}'s first match, then pushes nothing. */
    void popTo(Class<? extends Screen> kind) {
        while (mStack.size() > 1 && !kind.isInstance(top())) pop();
    }

    void setRoot(Screen s) {
        for (Screen old : new ArrayList<>(mStack)) { old.onHide(); old.onDestroy(); }
        mStack.clear();
        mScreens.removeAllViews();
        push(s);
    }

    /** The back arrow in a top bar, and the system back once nothing else wants it. */
    void back() {
        Screen t = top();
        if (t != null && t.onBack()) return;
        if (mStack.size() > 1) pop();
        else moveTaskToBack(true);
    }

    // ------------------------------------------------------------------ the terminal tab

    protected boolean onTerminal() { return mOnTerminal; }

    protected final void showChatTab() { if (mOnTerminal) showTab(false); }

    protected final void openAppSettings() {
        showTab(false);
        if (!(top() instanceof SettingsScreen)) push(new SettingsScreen(this));
    }

    void showTab(boolean terminal) {
        if (mScreens == null) return;
        boolean changed = terminal != mOnTerminal;
        mOnTerminal = terminal;
        if (terminal) {
            Composer c = composer();
            if (c != null) { c.mDictation.stopDictation(true); c.mInput.clearFocus(); }
            mScreens.setVisibility(View.GONE);
            ((ViewGroup) mTerminalArea).setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            mTerminalArea.setVisibility(View.VISIBLE);
            mTermColumn.setVisibility(View.VISIBLE);
            refreshHeader();
            Screen t = top();
            if (changed && t != null) t.onHide();
        } else {
            // INVISIBLE, not GONE: the terminal keeps its size, so a session can start behind the
            // chat. Blocking focus keeps Termux's own focus requests (and keyboard) off it.
            ((ViewGroup) mTerminalArea).setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            mTerminalArea.setVisibility(View.INVISIBLE);
            mScreens.setVisibility(View.VISIBLE);
            Screen t = top();
            if (changed && t != null) t.onShow();
        }
        onTerminalTabShown(terminal);
        if (!terminal && changed) hideKeyboard();
    }

    /** Opens the terminal, optionally in a new session running {@code command}. */
    void openTerminal(String command) {
        if (command != null && !command.isEmpty()) runInTerminal(command);
        showTab(true);
    }

    /** The subclass calls this when sessions or their titles change. */
    protected final void refreshTerminalHeader() {
        if (mOnTerminal) refreshHeader();
    }

    private void refreshHeader() {
        if (mTermTitle == null) return;
        mTermTitle.setText(terminalTitle());
        mTermSub.setText(terminalSubtitle());
    }

    /** Termux's own drawer is never shown; anything that opens it lands here. */
    protected final void openAppDrawer() {
        LinearLayout body = Sheets.sheetBody(this, "Terminal", null);
        final Dialog[] d = new Dialog[1];
        int n = terminalSessionCount(), cur = terminalCurrentSession();
        if (n > 0) {
            Sheets.sheetSection(body, "Sessions");
            for (int i = 0; i < n; i++) {
                final int idx = i;
                Sheets.sheetRow(body, terminalSessionLabel(i), terminalSessionDetail(i), i == cur, false, v -> {
                    d[0].dismiss();
                    switchTerminalSession(idx);
                    refreshHeader();
                });
            }
        }
        Sheets.sheetSection(body, "Actions");
        Sheets.sheetRow(body, "New session", null, false, false, v -> { d[0].dismiss(); newTerminalSession(); });
        if (n > 0 && cur >= 0) {
            final int c = cur;
            Sheets.sheetRow(body, "Rename this session", null, false, false, v -> {
                d[0].dismiss();
                final EditText f = Sheets.field(this, "Name", false);
                f.setText(terminalSessionLabel(c));
                f.selectAll();
                Sheets.panel(this, "Rename session", null, f, "Rename", () -> {
                    renameTerminalSession(c, f.getText().toString().trim());
                    refreshHeader();
                }, null, null).show();
            });
            Sheets.sheetRow(body, "Close this session", null, false, true, v -> { d[0].dismiss(); closeTerminalSession(c); });
        }
        final boolean keys = terminalExtraKeysShown();
        Sheets.sheetRow(body, "Extra keys", keys ? "Shown" : "Hidden", false, false, v -> {
            d[0].dismiss();
            setTerminalExtraKeysShown(!keys);
        });
        Sheets.sheetRow(body, "Text size (" + terminalFontDp() + ")", "Tap to open display settings", false, false, v -> {
            d[0].dismiss();
            openAppSettings();
        });
        Sheets.sheetRow(body, "Back to chats", null, false, false, v -> { d[0].dismiss(); showTab(false); });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    // ------------------------------------------------------------------ small things

    void toast(String s) {
        if (s == null || s.isEmpty()) return;
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View v = getCurrentFocus();
        if (v == null) v = mShell;
        if (imm != null && v != null) imm.hideSoftInputFromWindow(v.getWindowToken(), 0);
    }

    /** Runs work off the main thread. */
    void work(Runnable r) {
        new Thread(() -> {
            try { r.run(); }
            catch (Throwable e) {
                // A bug in background work shouldn't kill the app; say so and keep the trace.
                android.util.Log.e("Lemux", "background work failed", e);
                ui(() -> toast("Lemux hit a bug: " + e));
            }
        }, "lemux-work").start();
    }

    /** Runs on the main thread if the activity is still alive. */
    void ui(Runnable r) {
        mMain.post(() -> { if (!isFinishing() && !isDestroyed()) r.run(); });
    }
}
