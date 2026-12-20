package com.termux.app.lemux;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** First run: the Linux environment, then Hermes itself, then what it thinks with. */
final class WelcomeScreen extends Screen {

    static final int PREPARING = 0, INSTALL = 1, PROVIDER = 2;

    private int mState;
    private LinearLayout mBody;
    private TextView mTitle, mText, mLog;
    private ScrollView mLogScroll;
    private boolean mInstalling, mAutoStarted;

    WelcomeScreen(LemuxActivity a, int state) {
        super(a);
        mState = state;
    }

    @Override
    View build() {
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        LinearLayout col = Ui.column(a);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(24), dp(56), dp(24), dp(24));

        BotView bot = new BotView(a);
        bot.set("blob", Ui.COLOURS[0]);
        col.addView(bot, new LinearLayout.LayoutParams(dp(112), dp(112)));

        mTitle = Ui.semi(a, 26, Ui.TEXT, "");
        mTitle.setGravity(Gravity.CENTER);
        col.addView(mTitle);
        Ui.margins(mTitle, 0, dp(22), 0, 0);
        mText = Ui.text(a, 15, Ui.MUTED, "");
        mText.setGravity(Gravity.CENTER);
        mText.setLineSpacing(0, 1.25f);
        col.addView(mText);
        Ui.margins(mText, dp(8), dp(10), dp(8), 0);

        mBody = Ui.column(a);
        col.addView(mBody, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(mBody, 0, dp(28), 0, 0);
        scroll.addView(col, new FrameLayout.LayoutParams(MATCH, WRAP));
        render();
        return scroll;
    }

    void setState(int state) {
        mState = state;
        if (built()) render();
    }

    @Override
    void onShow() {
        if (!a.started()) return;
        if (mState == INSTALL && !mInstalling && Lemux.installed()) { a.route(); return; }
        // Signed in some other way (the terminal tab, a restored ~/.hermes): skip the picker.
        if (mState == PROVIDER && Agents.configured(a)) { a.goHome(); return; }
    }

    private void render() {
        mBody.removeAllViews();
        switch (mState) {
            case PREPARING:
                mTitle.setText("Setting up");
                mText.setText("Unpacking the Linux environment Hermes runs in. This happens once.");
                BotView.Spinner sp = new BotView.Spinner(a, Ui.MUTED);
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(dp(28), dp(28));
                lp.gravity = Gravity.CENTER_HORIZONTAL;
                mBody.addView(sp, lp);
                break;
            case INSTALL:
                mTitle.setText("Setting up Hermes");
                mText.setText(Lemux.bundled(a)
                    ? "Unpacking Hermes, which came inside the app. About a minute, no download."
                    : "Downloading Hermes into this app. A few minutes on Wi-Fi.");
                renderInstall();
                break;
            default:
                mTitle.setText("Hermes lives here now");
                mText.setText("It runs on your phone, keeps its own memory, and can make other agents for you later. "
                    + "First, pick what it thinks with.");
                renderProviders();
        }
    }

    // ------------------------------------------------------------------ install

    private void renderInstall() {
        if (mLog == null) {
            mLog = Ui.mono(a, 11.5f, Ui.MUTED);
            mLog.setPadding(dp(14), dp(12), dp(14), dp(12));
            mLogScroll = new ScrollView(a);
            mLogScroll.setBackground(Ui.round(a, Ui.CODE_BG, 14, Ui.BORDER));
            mLogScroll.addView(mLog);
        }
        if (mLogScroll.getParent() != null) ((android.view.ViewGroup) mLogScroll.getParent()).removeView(mLogScroll);
        if (mInstalling || mLog.length() > 0) {
            mBody.addView(mLogScroll, new LinearLayout.LayoutParams(MATCH, dp(240)));
        }
        if (mInstalling) {
            TextView t = Ui.text(a, 14, Ui.MUTED, "You can leave the app; it keeps going.");
            t.setGravity(Gravity.CENTER);
            mBody.addView(t);
            Ui.margins(t, 0, dp(16), 0, 0);
            return;
        }
        boolean failed = mLog.length() > 0;
        if (!failed && !mAutoStarted && a.started()) {
            // Nothing to ask: Hermes is the point of the app. Start straight away.
            mAutoStarted = true;
            mBody.post(this::install);
            return;
        }
        TextView go = Ui.button(a, failed ? "Try again" : "Install Hermes", true);
        go.setOnClickListener(v -> install());
        addButton(go, 16);
        if (failed) {
            TextView term = Ui.button(a, "Open the terminal", false);
            term.setOnClickListener(v -> a.openTerminal("get-hermes"));
            addButton(term, 10);
        }
    }

    private void addButton(TextView b, int topDp) {
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        mBody.addView(b, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(b, 0, dp(topDp), 0, 0);
    }

    private void install() {
        mInstalling = true;
        mLog.setText("");
        render();
        a.work(() -> {
            // The APK carries Hermes; get-hermes (Nous's apt repo) is the fallback for builds that don't.
            int first = Lemux.installBundled(a, this::appendLog);
            if (first != 0 && first != -2) appendLog("Trying the download instead.");
            final int code = first == 0 ? 0
                    : Lemux.run(a, "DEBIAN_FRONTEND=noninteractive get-hermes </dev/null", this::appendLog, 45 * 60_000);
            a.ui(() -> {
                mInstalling = false;
                if (code == 0 && Lemux.installed()) {
                    ModelSetup.prewarm(a);
                    a.route();
                    return;
                }
                appendLogNow(code < 0 ? "Timed out." : "get-hermes exited with " + code + ".");
                a.toast("Hermes didn't install. The log says why.");
                render();
            });
        });
    }

    private void appendLog(final String line) {
        a.ui(() -> appendLogNow(line));
    }

    private void appendLogNow(String line) {
        if (mLog == null) return;
        String l = Lemux.strip(line);
        if (mLog.length() > 20_000) mLog.setText(mLog.getText().subSequence(mLog.length() - 12_000, mLog.length()));
        mLog.append(l + "\n");
        mLogScroll.post(() -> mLogScroll.fullScroll(View.FOCUS_DOWN));
    }

    // ------------------------------------------------------------------ provider

    private void renderProviders() {
        final Agents.Agent hermes = Agents.get(a, Agents.DEFAULT);
        ModelSetup.prewarm(a);
        LinearLayout list = group();
        for (final Agents.Provider p : Agents.PROVIDERS) {
            LinearLayout row = Ui.row(a);
            row.setPadding(dp(18), dp(14), dp(14), dp(14));
            row.setMinimumHeight(dp(64));
            LinearLayout texts = Ui.column(a);
            texts.addView(Ui.semi(a, 15, Ui.TEXT, p.label));
            TextView h = Ui.text(a, 13, Ui.MUTED, p.hint);
            texts.addView(h);
            Ui.margins(h, 0, dp(2), 0, 0);
            row.addView(texts, Ui.weight());
            row.addView(icon(a, "chevron", Ui.FAINT, 18));
            row.setBackground(Ui.press(a));
            row.setOnClickListener(v -> ModelSetup.choose(a, hermes, p, a::goHome));
            addToGroup(list, row);
        }
        LinearLayout all = Ui.row(a);
        all.setPadding(dp(18), dp(14), dp(14), dp(14));
        all.setMinimumHeight(dp(64));
        LinearLayout allTexts = Ui.column(a);
        allTexts.addView(Ui.semi(a, 15, Ui.TEXT, "Something else"));
        TextView allHint = Ui.text(a, 13, Ui.MUTED, "Every provider Hermes knows");
        allTexts.addView(allHint);
        Ui.margins(allHint, 0, dp(2), 0, 0);
        all.addView(allTexts, Ui.weight());
        all.addView(icon(a, "chevron", Ui.FAINT, 18));
        all.setBackground(Ui.press(a));
        all.setOnClickListener(v -> ModelSetup.everything(a, hermes, a::goHome));
        addToGroup(list, all);
        mBody.addView(list, new LinearLayout.LayoutParams(MATCH, WRAP));
        TextView foot = Ui.text(a, 13, Ui.FAINT, "You can add more providers later in settings.");
        foot.setGravity(Gravity.CENTER);
        mBody.addView(foot, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(foot, 0, dp(16), 0, 0);
        TextView skip = Ui.text(a, 14, Ui.TEXT2, "Skip for now");
        skip.setGravity(Gravity.CENTER);
        skip.setPadding(dp(16), dp(12), dp(16), dp(12));
        skip.setOnClickListener(v -> { Agents.setConfigured(a); a.goHome(); });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(WRAP, WRAP);
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        mBody.addView(skip, lp);
    }
}
