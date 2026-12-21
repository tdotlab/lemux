package com.termux.app.lemux;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** First launch: setting up (Setup does the work, this draws it), then what Hermes thinks with. */
final class WelcomeScreen extends Screen implements Setup.Listener {

    static final int SETUP = 0, PROVIDER = 1;

    private final int mState;
    private LinearLayout mBody;
    private TextView mTitle, mText, mStep;
    private BarView mBar;
    private TextView mLog;
    private Setup.Step mDrawn;
    private boolean mDetails;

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
        if (mState == SETUP) renderSetup();
        else {
            mTitle.setText("Hermes lives here now");
            mText.setText("It runs on your phone, keeps its own memory, and can make other agents for you later. "
                + "First, pick what it thinks with.");
            renderProviders();
        }
        return scroll;
    }

    @Override
    void onShow() {
        if (mState == SETUP) {
            Setup.listen(this);
            if (a.started() && Setup.ready()) a.route(); // it finished under another page
            else setup();
        } else if (Agents.configured(a)) {
            a.goHome(); // signed in some other way: the terminal, a restored ~/.hermes
        }
    }

    @Override void onHide() { Setup.unlisten(this); }

    // ------------------------------------------------------------------ setting up

    @Override
    public void setup() {
        if (!built() || mState != SETUP) return;
        if (Setup.step() != mDrawn) renderSetup();
        if (mBar != null) mBar.set(Setup.percent());
        if (mStep != null) mStep.setText(stepText());
        if (mLog != null) mLog.setText(Setup.log().trim());
    }

    private String stepText() {
        if (Setup.step() == Setup.Step.SYSTEM) return Setup.percent() < 31 ? "Unpacking the system" : "Getting its programs ready";
        if (Setup.percent() >= 95) return "Almost there";
        return Lemux.bundled(a) ? "Unpacking Hermes" : "Downloading Hermes";
    }

    private void renderSetup() {
        mDrawn = Setup.step();
        mBody.removeAllViews();
        mBar = null;
        mStep = mLog = null;
        if (mDrawn == Setup.Step.FAILED) { renderProblem(); return; }
        mTitle.setText("Setting up");
        mText.setText(Lemux.bundled(a)
            ? "Lemux is unpacking what it needs onto your phone. It happens once, takes a few minutes, and downloads nothing."
            : "Lemux is getting what it needs onto your phone. It happens once and takes a few minutes on Wi-Fi.");
        mBar = new BarView(a);
        mBar.set(Setup.percent());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, dp(6));
        lp.setMargins(dp(24), dp(8), dp(24), 0);
        mBody.addView(mBar, lp);
        mStep = Ui.text(a, 14, Ui.TEXT2, stepText());
        mStep.setGravity(Gravity.CENTER);
        mBody.addView(mStep, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(mStep, 0, dp(14), 0, 0);
        TextView leave = Ui.text(a, 13, Ui.FAINT, "You can leave the app. It keeps going.");
        leave.setGravity(Gravity.CENTER);
        mBody.addView(leave, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(leave, 0, dp(6), 0, 0);
    }

    private void renderProblem() {
        mTitle.setText(Setup.problem());
        mText.setText(Setup.advice());
        addButton(Ui.button(a, "Try again", true), 0, v -> Setup.start(a));
        if (Setup.needsRoom()) {
            addButton(Ui.button(a, "Open storage settings", false), 10, v -> openStorage());
            return;
        }
        if (Setup.systemReady()) addButton(Ui.button(a, "Open the terminal", false), 10, v -> a.openTerminal(null));
        TextView more = Ui.text(a, 14, Ui.TEXT2, mDetails ? "Hide details" : "Show details");
        more.setGravity(Gravity.CENTER);
        more.setPadding(dp(16), dp(16), dp(16), dp(12));
        more.setOnClickListener(v -> { mDetails = !mDetails; renderSetup(); });
        mBody.addView(more, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (!mDetails) return;
        mLog = Ui.mono(a, 11.5f, Ui.MUTED);
        mLog.setPadding(dp(14), dp(12), dp(14), dp(12));
        mLog.setTextIsSelectable(true);
        mLog.setBackground(Ui.round(a, Ui.CODE_BG, 14, Ui.BORDER));
        mLog.setText(Setup.log().trim());
        mBody.addView(mLog, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void openStorage() {
        String[] pages = {"android.os.storage.action.MANAGE_STORAGE", android.provider.Settings.ACTION_INTERNAL_STORAGE_SETTINGS,
            android.provider.Settings.ACTION_SETTINGS};
        for (String p : pages) {
            try { a.startActivity(new android.content.Intent(p)); return; } catch (Exception ignored) {}
        }
    }

    private void addButton(TextView b, int topDp, View.OnClickListener l) {
        b.setGravity(Gravity.CENTER);
        b.setMinHeight(dp(50));
        b.setOnClickListener(l);
        mBody.addView(b, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(b, 0, dp(topDp), 0, 0);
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
