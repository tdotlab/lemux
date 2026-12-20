#!/usr/bin/env python3
"""Make TermuxActivity the one Lemux activity: the chat and the terminal as two tabs.

TermuxActivity becomes a subclass of lemux/LemuxActivity. Its own layout (the terminal and
extra keys) is moved into the chat's tab stack by installChat(), and the hooks the chat needs are
added at the end of the class. Termux's session drawer is never shown: the app's sessions sheet
lists them instead. A few files elsewhere get the terminal's look: colours, default font size, no
session-switch toasts. Run on the termux-app checkout (argument: its root), before the rename.
Every anchor is asserted: an upstream change fails the build instead of half-patching.
"""
import sys

root = sys.argv[1]
src = ""


def sub(old, new, count=1):
    global src
    n = src.count(old)
    assert n == count, f"patch-termux: expected {count} of {old[:60]!r}, found {n}"
    src = src.replace(old, new)


def patch_file(rel, edits):
    global src
    path = f"{root}/{rel}"
    src = open(path, encoding="utf-8").read()
    for old, new in edits:
        sub(old, new)
    open(path, "w", encoding="utf-8", newline=chr(10)).write(src)


# The terminal's colours: the app's background and text instead of pure black and white
# (foreground, background, cursor). A colors.properties file still overrides them.
patch_file("terminal-emulator/src/main/java/com/termux/terminal/TerminalColorScheme.java", [
    ("        0xffffffff, 0xff000000, 0xffffffff};", "        0xfff4f4f5, 0xff0b0b0c, 0xfff4f4f5};"),
])

# Default font 9dp instead of 12dp: about 66 columns on a 360dp phone instead of 49.
# Pinch-zoom still changes it and is remembered.
patch_file("termux-shared/src/main/java/com/termux/shared/termux/settings/preferences/TermuxAppSharedPreferences.java", [
    ("int defaultFontSize = Math.round(12 * dipInPixels);", "int defaultFontSize = Math.round(9 * dipInPixels);"),
])

# The header already names the session; no toast on every switch.
patch_file("app/src/main/java/com/termux/app/terminal/TermuxTerminalSessionActivityClient.java", [
    ("        if (!mActivity.getProperties().areTerminalSessionChangeToastsDisabled()) {",
     "        if (false) { // Lemux: the header shows the session"),
])

# Extra keys: one slim row instead of two. HOME, END, PGUP and PGDN move to swipe-up popups on
# the arrows, | and ~ on - and /. An extra-keys line in termux.properties still overrides.
patch_file("termux-shared/src/main/java/com/termux/shared/termux/settings/properties/TermuxPropertyConstants.java", [
    ("""    public static final String DEFAULT_IVALUE_EXTRA_KEYS = "[['ESC','/',{key: '-', popup: '|'},'HOME','UP','END','PGUP'], ['TAB','CTRL','ALT','LEFT','DOWN','RIGHT','PGDN']]"; // Double row""",
     """    public static final String DEFAULT_IVALUE_EXTRA_KEYS = "[['ESC','TAB','CTRL','ALT',{key: '-', popup: '|'},{key: '/', popup: '~'},{key: 'LEFT', popup: 'HOME'},{key: 'DOWN', popup: 'PGDN'},{key: 'UP', popup: 'PGUP'},{key: 'RIGHT', popup: 'END'}]]"; // Lemux: single row"""),
])

# A row is 34dp instead of 37.5dp.
patch_file("app/src/main/res/layout/activity_termux.xml", [
    ("""            android:id="@+id/terminal_toolbar_view_pager"
            android:visibility="gone"
            android:layout_width="match_parent"
            android:layout_height="37.5dp\"""",
     """            android:id="@+id/terminal_toolbar_view_pager"
            android:visibility="gone"
            android:layout_width="match_parent"
            android:layout_height="34dp\""""),
])

# The bar no longer swipes over to Termux's text-input page: the keys are its only page.
patch_file("app/src/main/java/com/termux/app/terminal/io/TerminalToolbarViewPager.java", [
    ("""        public int getCount() {
            return 2;""",
     """        public int getCount() {
            return 1; // Lemux: no swipe to the text-input page"""),
])

# Key labels at 12sp instead of the button style's 14sp.
patch_file("termux-shared/src/main/java/com/termux/shared/termux/extrakeys/ExtraKeysView.java", [
    ("""                button.setAllCaps(mButtonTextAllCaps);
                button.setPadding(0, 0, 0, 0);""",
     """                button.setAllCaps(mButtonTextAllCaps);
                button.setPadding(0, 0, 0, 0);
                button.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 12);"""),
])

path = f"{root}/app/src/main/java/com/termux/app/TermuxActivity.java"
src = open(path, encoding="utf-8").read()


# 1. The chat activity is the base class.
sub("public final class TermuxActivity extends AppCompatActivity implements ServiceConnection {",
    "public final class TermuxActivity extends com.termux.app.lemux.LemuxActivity implements ServiceConnection {")

# 2. Wrap the terminal in the chat's shell before anything looks up its views.
sub("""            mIsInvalidState = true;
            return;
        }

        setMargins();
""", """            mIsInvalidState = true;
            return;
        }

        installChat(findViewById(R.id.activity_termux_root_relative_layout));

        setMargins();
""")

# 2b. The terminal's look, once its views exist.
sub("""        setToggleKeyboardView();

        registerForContextMenu(mTerminalView);
""", """        setToggleKeyboardView();

        lmxStyleTerminal();

        registerForContextMenu(mTerminalView);
""")

# 2c. Extra keys in the app's colours (Termux re-creates the view; this runs before each reload).
sub("""    public void setExtraKeysView(ExtraKeysView extraKeysView) {
        mExtraKeysView = extraKeysView;
""", """    public void setExtraKeysView(ExtraKeysView extraKeysView) {
        mExtraKeysView = extraKeysView;
        if (extraKeysView != null) extraKeysView.setButtonColors(0xFFF4F4F5, 0xFFFFFFFF, 0x00000000, 0xFF2A2A2E);
""")

# 2d. A little more room at the sides than Termux's 3dp, unless termux.properties asks for more.
sub("int marginHorizontal = mProperties.getTerminalMarginHorizontal();",
    "int marginHorizontal = Math.max(6, mProperties.getTerminalMarginHorizontal());")

# 2e. Started from the background (launched over a locked screen, say), Android refuses
# startService and Termux gives up on the whole activity. The chat lives here too, so stay valid
# and bind in onResume, once the app is in front.
sub("""            Logger.showToast(this,
                getString(e.getMessage() != null && e.getMessage().contains("app is in background") ?
                    R.string.error_termux_service_start_failed_bg : R.string.error_termux_service_start_failed_general),
                true);
            mIsInvalidState = true;
            return;
        }
""", """            mLmxServicePending = true;
        }
""")
sub("""        Logger.logVerbose(LOG_TAG, "onResume");

        if (mIsInvalidState) return;
""", """        Logger.logVerbose(LOG_TAG, "onResume");

        if (mIsInvalidState) return;

        if (mLmxServicePending) lmxBindService();
""")

# 3. One bootstrap run, shared with the chat, and no eager Terminal 1 before the user opens Terminal.
sub("TermuxInstaller.setupBootstrapIfNeeded(TermuxActivity.this, () -> {",
    "ensureBootstrap(() -> {")
sub("                    if (mTermuxService == null) return; // Activity might have been destroyed.",
    "                    if (mTermuxService == null || !onTerminal()) return; // Lemux: wait until Terminal opens")

# 4. Back is handled by the chat: drawers, then terminal -> chat, then home.
sub("""    @SuppressLint("RtlHardcoded")
    @Override
    public void onBackPressed() {
        if (getDrawer().isDrawerOpen(Gravity.LEFT)) {
            getDrawer().closeDrawers();
        } else {
            finishActivityIfNotFinishing();
        }
    }
""", "")

# 5. With no terminal sessions left, return to the chat instead of closing the app.
sub("""    public void finishActivityIfNotFinishing() {
        // prevent duplicate calls to finish() if called from multiple places
""", """    public void finishActivityIfNotFinishing() {
        // Lemux: the chat lives here too. With the last session gone (and the service not
        // stopping), show the chat; the terminal tab starts a new session when it is opened.
        if (mTermuxService != null && !mTermuxService.wantsToStop()
                && mTermuxService.isTermuxSessionsEmpty() && !isFinishing()) {
            showChatTab();
            return;
        }
        // prevent duplicate calls to finish() if called from multiple places
""")

# 6. Session titles feed the shared header.
sub("""    public void termuxSessionListNotifyUpdated() {
        mTermuxSessionListViewController.notifyDataSetChanged();
""", """    public void termuxSessionListNotifyUpdated() {
        if (mTermuxSessionListViewController != null) mTermuxSessionListViewController.notifyDataSetChanged();
        refreshTerminalHeader();
""")

# 6b. Route stock Termux Settings triggers to Lemux's native SettingsScreen.
sub("""            ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
        });""",
    """            openAppSettings();
        });""")
sub("""            case CONTEXT_MENU_SETTINGS_ID:
                ActivityUtils.startActivity(this, new Intent(this, SettingsActivity.class));
                return true;""",
    """            case CONTEXT_MENU_SETTINGS_ID:
                openAppSettings();
                return true;""")

# 7. The hooks.
HOOKS = r'''
    // ------------------------------------------------------------------ Lemux chat hooks

    private boolean mLmxBootstrapRunning, mLmxBootstrapDone;
    private final java.util.ArrayList<Runnable> mLmxBootstrapWaiters = new java.util.ArrayList<>();

    /** The installer runs once; the chat and the first terminal session both wait for it. */
    @Override
    protected void ensureBootstrap(Runnable done) {
        if (mLmxBootstrapDone) { done.run(); return; }
        mLmxBootstrapWaiters.add(done);
        if (mLmxBootstrapRunning) return;
        mLmxBootstrapRunning = true;
        TermuxInstaller.setupBootstrapIfNeeded(TermuxActivity.this, () -> {
            mLmxBootstrapRunning = false;
            mLmxBootstrapDone = true;
            java.util.ArrayList<Runnable> waiters = new java.util.ArrayList<>(mLmxBootstrapWaiters);
            mLmxBootstrapWaiters.clear();
            for (Runnable r : waiters) r.run();
        });
    }

    @Override
    protected void startBackgroundService() {
        startService(new Intent(this, TermuxService.class));
    }

    @Override
    protected String terminalTitle() {
        TerminalSession s = getCurrentSession();
        if (s == null) return "Terminal";
        if (s.mSessionName != null && !s.mSessionName.isEmpty()) return s.mSessionName;
        int i = mTermuxService == null ? -1 : mTermuxService.getIndexOfSession(s);
        return "Terminal " + (i < 0 ? 1 : i + 1);
    }

    @Override
    protected String terminalSubtitle() {
        if (mTermuxService == null) return "Starting";
        int n = mTermuxService.getTermuxSessionsSize();
        TerminalSession s = getCurrentSession();
        if (s == null || n == 0) return "No session. Tap + to start one.";
        int i = mTermuxService.getIndexOfSession(s);
        String where = "session " + (i + 1) + " of " + n;
        String t = s.getTitle();
        return t == null || t.isEmpty() ? where : where + "  ·  " + t;
    }

    private boolean mLmxServicePending;

    /** The service start onCreate could not make from the background. */
    private void lmxBindService() {
        try {
            Intent serviceIntent = new Intent(this, TermuxService.class);
            startService(serviceIntent);
            if (bindService(serviceIntent, this, 0)) mLmxServicePending = false;
        } catch (Exception e) {
            Logger.logStackTraceWithMessage(LOG_TAG, "TermuxActivity: TermuxService still not started", e);
        }
    }

    private boolean mLmxRedirecting;

    /** Colours around the terminal, and Termux's own drawer replaced by the chat's. */
    private void lmxStyleTerminal() {
        androidx.viewpager.widget.ViewPager keys = getTerminalToolbarViewPager();
        if (keys != null) keys.setBackgroundColor(0xFF161618);
        View left = findViewById(R.id.left_drawer);
        if (left != null) left.setVisibility(View.INVISIBLE);
        final DrawerLayout termuxDrawer = getDrawer();
        if (termuxDrawer == null) return;
        termuxDrawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
        termuxDrawer.setScrimColor(0);
        // Ctrl+Alt+Right, the DRAWER extra key and copy mode still reach Termux's drawer; the
        // moment it moves, close it and open ours.
        termuxDrawer.addDrawerListener(new DrawerLayout.SimpleDrawerListener() {
            @Override
            public void onDrawerSlide(View drawerView, float offset) {
                if (offset <= 0 || mLmxRedirecting) return;
                mLmxRedirecting = true;
                termuxDrawer.post(() -> {
                    termuxDrawer.closeDrawer(Gravity.LEFT, false);
                    termuxDrawer.setDrawerLockMode(DrawerLayout.LOCK_MODE_LOCKED_CLOSED);
                    mLmxRedirecting = false;
                    openAppDrawer();
                });
            }
        });
    }

    private TerminalSession lmxSession(int i) {
        if (mTermuxService == null || mTermuxService.getTermuxSession(i) == null) return null;
        return mTermuxService.getTermuxSession(i).getTerminalSession();
    }

    @Override
    protected int terminalSessionCount() {
        return mTermuxService == null ? 0 : mTermuxService.getTermuxSessionsSize();
    }

    @Override
    protected int terminalCurrentSession() {
        TerminalSession s = getCurrentSession();
        return s == null || mTermuxService == null ? -1 : mTermuxService.getIndexOfSession(s);
    }

    @Override
    protected String terminalSessionLabel(int i) {
        TerminalSession s = lmxSession(i);
        if (s != null && s.mSessionName != null && !s.mSessionName.isEmpty()) return s.mSessionName;
        return "Terminal " + (i + 1);
    }

    @Override
    protected String terminalSessionDetail(int i) {
        TerminalSession s = lmxSession(i);
        if (s == null) return null;
        if (!s.isRunning()) return "finished";
        return s.getTitle();
    }

    @Override
    protected void switchTerminalSession(int i) {
        TerminalSession s = lmxSession(i);
        if (s != null) mTermuxTerminalSessionActivityClient.setCurrentSession(s);
    }

    /** Kills what runs in it, waits for the exit, then removes it (Termux keeps exited sessions). */
    @Override
    protected void closeTerminalSession(int i) {
        final TerminalSession s = lmxSession(i);
        if (s == null) return;
        s.finishIfRunning();
        final android.os.Handler h = new android.os.Handler(android.os.Looper.getMainLooper());
        final int[] tries = {0};
        h.post(new Runnable() {
            @Override
            public void run() {
                if (s.isRunning() && tries[0]++ < 30) { h.postDelayed(this, 100); return; }
                if (mTermuxService != null && mTermuxService.getIndexOfSession(s) >= 0)
                    mTermuxTerminalSessionActivityClient.removeFinishedSession(s);
                termuxSessionListNotifyUpdated();
            }
        });
    }

    @Override
    protected void renameTerminalSession(int i, String name) {
        TerminalSession s = lmxSession(i);
        if (s == null) return;
        s.mSessionName = name == null || name.isEmpty() ? null : name;
        if (mTermuxService != null && mTermuxService.getTermuxSessionForTerminalSession(s) != null)
            mTermuxService.getTermuxSessionForTerminalSession(s).getExecutionCommand().shellName = s.mSessionName;
        termuxSessionListNotifyUpdated();
    }

    @Override
    protected int terminalFontDp() {
        float density = getResources().getDisplayMetrics().density;
        int px = mPreferences == null ? 0 : mPreferences.getFontSize();
        return density <= 0 ? px : Math.round(px / density);
    }

    @Override
    protected void stepTerminalFont(boolean larger) {
        if (mTermuxTerminalViewClient != null) mTermuxTerminalViewClient.changeFontSize(larger);
    }

    @Override
    protected boolean terminalKeepScreenOn() {
        return mPreferences != null && mPreferences.shouldKeepScreenOn();
    }

    @Override
    protected void setTerminalKeepScreenOn(boolean on) {
        if (mPreferences != null) mPreferences.setKeepScreenOn(on);
        if (mTerminalView != null) mTerminalView.setKeepScreenOn(on);
        if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    @Override
    protected boolean terminalExtraKeysShown() { return mPreferences.shouldShowTerminalToolbar(); }

    @Override
    protected void setTerminalExtraKeysShown(boolean shown) {
        mPreferences.setShowTerminalToolbar(shown);
        androidx.viewpager.widget.ViewPager keys = getTerminalToolbarViewPager();
        if (keys != null) keys.setVisibility(shown ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void newTerminalSession() {
        if (mTermuxService == null) return;
        ensureBootstrap(() -> {
            if (mTermuxService == null) return;
            try { mTermuxTerminalSessionActivityClient.addNewSession(false, null); }
            catch (WindowManager.BadTokenException ignored) {}
        });
    }

    /** Reattaches to an existing session when command is empty; otherwise switches to a matching
     *  named session or creates one session to run the command. */
    @Override
    protected void runInTerminal(final String command) {
        ensureBootstrap(() -> {
            if (mTermuxService == null) return;
            if (command == null || command.isEmpty()) {
                if (mTermuxService.isTermuxSessionsEmpty()) {
                    try { mTermuxTerminalSessionActivityClient.addNewSession(false, null); }
                    catch (WindowManager.BadTokenException ignored) {}
                } else if (getCurrentSession() == null) {
                    switchTerminalSession(0);
                }
                return;
            }
            int n = mTermuxService.getTermuxSessionsSize();
            for (int i = 0; i < n; i++) {
                TerminalSession existing = lmxSession(i);
                if (existing != null && existing.isRunning() && command.equals(existing.mSessionName)) {
                    mTermuxTerminalSessionActivityClient.setCurrentSession(existing);
                    return;
                }
            }
            try { mTermuxTerminalSessionActivityClient.addNewSession(false, command); }
            catch (WindowManager.BadTokenException e) { return; }
            final TerminalSession s = getCurrentSession();
            if (s != null) {
                s.mSessionName = command;
                s.write(command + "\r");
            }
        });
    }

    @Override
    protected void onTerminalTabShown(boolean shown) {
        if (mTerminalView == null) return;
        if (shown) {
            if (mTermuxService != null && mTermuxService.isTermuxSessionsEmpty()) {
                newTerminalSession();
            } else if (mTermuxService != null && getCurrentSession() == null) {
                switchTerminalSession(0);
            }
            // Termux's focus listener shows the keyboard.
            mTerminalView.requestFocus();
        } else {
            mTerminalView.clearFocus();
        }
    }

    public void finishActivityIfNotFinishing() {'''

sub("\n    public void finishActivityIfNotFinishing() {", HOOKS)

open(path, "w", encoding="utf-8", newline=chr(10)).write(src)
print("patch-termux: TermuxActivity and the terminal's look patched")
