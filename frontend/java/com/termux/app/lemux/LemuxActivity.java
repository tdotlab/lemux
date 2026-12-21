package com.termux.app.lemux;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.FrameLayout;
import android.widget.Toast;

import com.termux.shared.android.PermissionUtils;

import java.util.ArrayList;

/**
 * The app's one activity (TermuxActivity is the launcher's name for it): a stack of screens, with
 * the terminal as one of them. The shells and the notification live in TermuxService.
 */
public abstract class LemuxActivity extends androidx.appcompat.app.AppCompatActivity implements Setup.Listener {

    final Handler mMain = new Handler(Looper.getMainLooper());
    SharedPreferences mPrefs;
    private Terminals mTerminals;
    private FrameLayout mScreens;
    private final ArrayList<Screen> mStack = new ArrayList<>();
    private boolean mStarted, mInFront;
    /** What another app or the icon's long-press menu asked for, until there is a chat to show it. */
    private Intent mAsked;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Crash.install(this);
        mPrefs = getSharedPreferences("lemux", MODE_PRIVATE);
        Ui.init(this);
        getWindow().setStatusBarColor(Ui.BG);
        getWindow().setNavigationBarColor(Ui.BG);
        getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        mScreens = new FrameLayout(this);
        mScreens.setBackgroundColor(Ui.BG);
        mScreens.setFitsSystemWindows(true);
        setContentView(mScreens);
        mTerminals = new Terminals(this);
        Background.appOpen(true);
        connectService();
        if (savedInstanceState == null) mAsked = getIntent();
        String crash = Crash.last(this);
        if (crash != null) setRoot(new CrashScreen(this, crash));
        else begin();
    }

    // ------------------------------------------------------------------ starting up

    /** Tests run without the service. */
    protected void connectService() { mTerminals.connect(); }

    Terminals terminals() { return mTerminals; }

    /** First launch: set up, then carry on. Any other launch: straight on. */
    void begin() {
        if (Setup.ready()) { started(true); return; }
        Setup.listen(this);
        setRoot(new WelcomeScreen(this, WelcomeScreen.SETUP));
        if (!Setup.running()) Setup.start(this);
    }

    @Override
    public void setup() {
        if (Setup.step() != Setup.Step.DONE || isFinishing() || isDestroyed()) return;
        Setup.unlisten(this);
        started(false);
    }

    private void started(boolean heal) {
        mStarted = true;
        Lemux.ensureHome();
        work(() -> {
            if (heal) Prefix.heal(this);
            Lemux.healInstalled(this);
        });
        // The terminal may be open over the setup page; leave it, setup's own page moves on below it.
        if (onTerminal()) return;
        route();
    }

    /** Where the app belongs now: setting up, picking a provider, or home. */
    void route() {
        if (!Setup.ready()) { begin(); return; }
        if (!Agents.configured(this)) { setRoot(new WelcomeScreen(this, WelcomeScreen.PROVIDER)); return; }
        goHome();
    }

    void goHome() {
        String homeId = Agents.homeAgent(this);
        setRoot(new ChatScreen(this, homeId, Agents.mainChat(this, homeId), null));
        Gateway.get().ensure(this, false);
        deliver();
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        mAsked = intent;
        if (mStarted && !mStack.isEmpty() && mStack.get(0) instanceof ChatScreen) deliver();
    }

    /** The Terminal shortcut, or text and files from Android's share sheet. */
    private void deliver() {
        Intent i = mAsked;
        mAsked = null;
        String action = i == null ? null : i.getAction();
        if (action == null) return;
        if (action.endsWith(".TERMINAL")) { openTerminal(null); return; }
        if (!action.equals(Intent.ACTION_SEND) && !action.equals(Intent.ACTION_SEND_MULTIPLE)) return;
        while (mStack.size() > 1) pop();
        Composer c = composer();
        if (c == null) return;
        ArrayList<Uri> files = new ArrayList<>();
        if (action.equals(Intent.ACTION_SEND)) {
            Uri u = i.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) files.add(u);
        } else {
            ArrayList<Uri> us = i.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (us != null) files.addAll(us);
        }
        for (int n = files.size() - 1; n >= 0; n--) if (!"content".equals(files.get(n).getScheme())) files.remove(n);
        CharSequence text = i.getCharSequenceExtra(Intent.EXTRA_TEXT);
        if (text != null && text.length() > 0) c.insert(text.toString());
        c.attach(files);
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
    }

    boolean started() { return mStarted; }

    String versionName() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onStart() {
        super.onStart();
        mInFront = true;
        mTerminals.onStart();
        if (top() instanceof TerminalScreen) ((TerminalScreen) top()).visible(true);
    }

    @Override
    protected void onStop() {
        if (top() instanceof TerminalScreen) ((TerminalScreen) top()).visible(false);
        mTerminals.onStop();
        mInFront = false;
        super.onStop();
    }

    boolean inFront() { return mInFront; }

    private int dp(float v) { return Ui.dp(this, v); }

    @Override
    protected void onResume() {
        super.onResume();
        connectService();
        if (mStarted && Lemux.installed() && Gateway.get().state() != Gateway.State.STARTING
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
        Setup.unlisten(this);
        for (Screen s : new ArrayList<>(mStack)) { s.onHide(); s.onDestroy(); }
        mStack.clear();
        mMain.removeCallbacksAndMessages(null);
        mTerminals.onDestroy();
        Background.appOpen(false);
        super.onDestroy();
    }

    @SuppressLint("MissingSuperCall") // back() ends in moveTaskToBack, not finish
    @Override
    public void onBackPressed() {
        Composer c = composer();
        if (c != null && c.mDictation.listening()) { c.mDictation.stopDictation(true); return; }
        back();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) { mTerminals.storage(true); return; }
        if (requestCode != Dictation.REQ_MIC) return;
        Composer c = composer();
        if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            if (c != null) c.startDictation();
        } else {
            toast("Dictation needs the microphone permission");
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == PermissionUtils.REQUEST_GRANT_STORAGE_PERMISSION) { mTerminals.storage(true); return; }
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
        s.onShow();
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
        t.onShow();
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

    // ------------------------------------------------------------------ the terminal

    protected boolean onTerminal() { return top() instanceof TerminalScreen; }

    /** Opens the terminal, optionally with a new one running {@code command}. */
    void openTerminal(String command) {
        if (!Setup.systemReady()) { toast("The terminal opens once setup is done"); return; }
        boolean open = false;
        for (Screen s : mStack) open |= s instanceof TerminalScreen;
        if (open) while (!onTerminal()) pop();
        else push(new TerminalScreen(this));
        if (command != null && !command.isEmpty()) mTerminals.run(command);
    }

    void openAppSettings() {
        if (!(top() instanceof SettingsScreen)) push(new SettingsScreen(this));
    }

    // ------------------------------------------------------------------ small things

    void toast(String s) {
        if (s == null || s.isEmpty()) return;
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show();
    }

    void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        View v = getCurrentFocus();
        if (v == null) v = mScreens;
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
