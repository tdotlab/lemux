package com.termux.app.lemux;

import android.content.res.ColorStateList;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** App-wide settings: how it looks, the Hermes gateway behind it, the terminal, and versions.
 *  Anything that belongs to one agent lives on that agent's page instead. */
final class SettingsScreen extends Screen implements Gateway.Listener {

    private LinearLayout mBody;
    private String mHermesVersion;

    SettingsScreen(LemuxActivity a) { super(a); }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        col.addView(topBar("Settings", null, null), new LinearLayout.LayoutParams(MATCH, WRAP));
        ScrollView scroll = new ScrollView(a);
        mBody = Ui.column(a);
        mBody.setPadding(0, 0, 0, dp(32));
        scroll.addView(mBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    @Override
    void onShow() {
        Gateway.get().listen(this);
        refresh();
        if (mHermesVersion == null && Lemux.installed()) {
            a.work(() -> {
                String v = Lemux.capture(a, "hermes --version 2>/dev/null | head -n 1", 15_000);
                final String s = v == null ? "" : Lemux.strip(v).trim();
                a.ui(() -> { mHermesVersion = s.isEmpty() ? "?" : s; refresh(); });
            });
        }
    }

    @Override
    void onHide() { Gateway.get().unlisten(this); }

    @Override
    public void gateway(Gateway.State state, String detail) { refresh(); }

    private void refresh() {
        if (mBody == null) return;
        mBody.removeAllViews();

        LinearLayout look = group();
        addToGroup(look, switchRow("Motion", "Bots bob, blink and hop. Off keeps them still.",
            a.mPrefs.getBoolean("motion", true), on -> {
                a.mPrefs.edit().putBoolean("motion", on).apply();
                BotView.motionChanged();
            }));
        mBody.addView(sectionLabel("LOOK"));
        addPadded(mBody, look, 0);

        Gateway g = Gateway.get();
        String state;
        switch (g.state()) {
            case READY: state = "Running on port " + Lemux.PORT; break;
            case STARTING: state = g.detail().isEmpty() ? "Starting" : g.detail(); break;
            case FAILED: state = "Stopped: " + (g.detail().isEmpty() ? "see the log" : g.detail()); break;
            default: state = "Not started"; break;
        }
        LinearLayout hermes = group();
        addToGroup(hermes, infoRow("Gateway", state, null));
        addToGroup(hermes, infoRow("Restart Hermes", null, v -> { Gateway.get().ensure(a, true); a.toast("Restarting Hermes"); }));
        addToGroup(hermes, infoRow("Gateway log", null, v -> log()));
        final Agents.Agent hermesAgent = Agents.get(a, Agents.DEFAULT);
        String model = Agents.model(Agents.DEFAULT);
        addToGroup(hermes, infoRow("Hermes's model", model == null ? "Not set" : model,
            v -> ModelSetup.show(a, hermesAgent, this::refresh)));
        addToGroup(hermes, infoRow("Every provider Hermes knows", null, v -> ModelSetup.everything(a, hermesAgent, this::refresh)));
        mBody.addView(sectionLabel("HERMES"));
        addPadded(mBody, hermes, 0);

        LinearLayout term = group();
        addToGroup(term, switchRow("Extra keys", "Esc, Tab, Ctrl and arrows above the keyboard.",
            a.terminalExtraKeysShown(), on -> a.setTerminalExtraKeysShown(on)));
        addToGroup(term, infoRow("Terminal settings", null, v -> a.openTerminalSettings()));
        addToGroup(term, infoRow("Open the terminal", null, v -> a.openTerminal(null)));
        mBody.addView(sectionLabel("TERMINAL"));
        addPadded(mBody, term, 0);

        LinearLayout about = group();
        addToGroup(about, infoRow("Lemux", a.versionName(), null));
        addToGroup(about, infoRow("Hermes", mHermesVersion == null ? (Lemux.installed() ? "…" : "Not installed") : mHermesVersion, null));
        addToGroup(about, infoRow("API", Lemux.HOST + ":" + Lemux.PORT, null));
        mBody.addView(sectionLabel("ABOUT"));
        addPadded(mBody, about, 0);

        TextView note = Ui.text(a, 13, Ui.FAINT, "Lemux runs Hermes on this phone and talks to it over 127.0.0.1 with its own key. "
            + "Nothing leaves the phone except what Hermes sends to your model provider.");
        note.setLineSpacing(0, 1.2f);
        note.setPadding(dp(20), dp(14), dp(20), 0);
        mBody.addView(note);
    }

    interface Toggle { void set(boolean on); }

    private View switchRow(String label, String hint, boolean on, final Toggle t) {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(20), dp(12), dp(16), dp(12));
        row.setMinimumHeight(dp(60));
        LinearLayout text = Ui.column(a);
        text.addView(Ui.text(a, 15, Ui.TEXT, label));
        TextView h = Ui.text(a, 13, Ui.MUTED, hint);
        text.addView(h);
        Ui.margins(h, 0, dp(2), dp(12), 0);
        row.addView(text, Ui.weight());
        final Switch s = new Switch(a);
        s.setChecked(on);
        int[][] states = {{android.R.attr.state_checked}, {}};
        if (android.os.Build.VERSION.SDK_INT >= 23) {
            s.setThumbTintList(new ColorStateList(states, new int[]{Ui.ON_ACCENT, Ui.MUTED}));
            s.setTrackTintList(new ColorStateList(states, new int[]{Ui.GREEN, Ui.SURFACE2}));
        }
        s.setOnCheckedChangeListener((b, checked) -> t.set(checked));
        row.addView(s);
        row.setBackground(Ui.press(a));
        row.setOnClickListener(v -> s.toggle());
        return row;
    }

    private void log() {
        String text = Gateway.get().log().trim();
        MaxHeightScroll scroll = new MaxHeightScroll(a, dp(380));
        TextView t = Ui.mono(a, 12, Ui.TEXT2);
        t.setText(text.isEmpty() ? "Nothing yet. Lemux logs here each time it starts or restarts Hermes." : Lemux.strip(text));
        t.setTextIsSelectable(true);
        t.setPadding(dp(12), dp(10), dp(12), dp(10));
        scroll.addView(t, new FrameLayout.LayoutParams(MATCH, WRAP));
        scroll.setBackground(Ui.round(a, Ui.CODE_BG, 12, 0));
        scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        Sheets.panel(a, "Gateway log", null, scroll, "Done", null, "Restart", () -> Gateway.get().ensure(a, true)).show();
    }
}
