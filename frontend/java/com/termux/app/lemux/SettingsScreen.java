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
        final Agents.Agent homeAgent = Agents.get(a, Agents.homeAgent(a));
        addToGroup(hermes, infoRow("Home agent", homeAgent.name, v -> pickHomeAgent()));
        addToGroup(hermes, infoRow("Gateway", state, null));
        addToGroup(hermes, infoRow("Restart Hermes", null, v -> { Gateway.get().ensure(a, true); a.toast("Restarting Hermes"); }));
        addToGroup(hermes, infoRow("Gateway log", null, v -> log()));
        final Agents.Agent hermesAgent = Agents.get(a, Agents.DEFAULT);
        String model = Agents.model(Agents.DEFAULT);
        String provider = Agents.provider(Agents.DEFAULT);
        addToGroup(hermes, infoRow("Default model", model == null ? "Not set" : model,
            v -> ModelSetup.pickModel(a, hermesAgent, provider, model, false,
                (p, m) -> ModelSetup.applyAgentDefault(a, hermesAgent, p, m, this::refresh))));
        addToGroup(hermes, infoRow("Providers & sign-ins", null, v -> ModelSetup.everything(a, hermesAgent, this::refresh)));
        if (Lemux.installed()) {
            addToGroup(hermes, infoRow("Check for updates", "Update Hermes engine", v -> updateHermes()));
        }
        addToGroup(hermes, switchRow("Share anonymous usage stats", "Coarse counts sent to Nous daily. Never chats or files.",
            Lemux.telemetryEnabled(Agents.config(Agents.DEFAULT)), on -> {
                Lemux.settleTelemetry(Agents.config(Agents.DEFAULT), on, false);
                for (Agents.Agent ag : Agents.list(a)) {
                    if (!ag.isDefault()) Lemux.settleTelemetry(Agents.config(ag.id), on, false);
                }
            }));
        mBody.addView(sectionLabel("HERMES"));
        addPadded(mBody, hermes, 0);

        LinearLayout term = group();
        addToGroup(term, switchRow("Extra keys", "Esc, Tab, Ctrl and arrows above the keyboard.",
            a.terminalExtraKeysShown(), on -> a.setTerminalExtraKeysShown(on)));
        addToGroup(term, fontSizeRow());
        addToGroup(term, switchRow("Keep screen on", "Stop the display dimming while you're in a shell.",
            a.terminalKeepScreenOn(), on -> a.setTerminalKeepScreenOn(on)));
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

    private View fontSizeRow() {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(20), dp(10), dp(16), dp(10));
        row.setMinimumHeight(dp(56));
        LinearLayout text = Ui.column(a);
        text.addView(Ui.text(a, 15, Ui.TEXT, "Text size"));
        text.addView(Ui.text(a, 13, Ui.MUTED, "Terminal font size. Pinch-zoom still works."));
        row.addView(text, Ui.weight());
        final TextView value = Ui.mono(a, 13, Ui.TEXT2);
        value.setText(a.terminalFontDp() + "dp");
        value.setPadding(dp(10), 0, dp(10), 0);
        TextView minus = stepButton("−", "Smaller text", v -> {
            a.stepTerminalFont(false);
            value.setText(a.terminalFontDp() + "dp");
        });
        TextView plus = stepButton("+", "Larger text", v -> {
            a.stepTerminalFont(true);
            value.setText(a.terminalFontDp() + "dp");
        });
        row.addView(minus, new LinearLayout.LayoutParams(dp(36), dp(36)));
        row.addView(value);
        row.addView(plus, new LinearLayout.LayoutParams(dp(36), dp(36)));
        return row;
    }

    private TextView stepButton(String label, String desc, View.OnClickListener l) {
        TextView b = Ui.semi(a, 17, Ui.TEXT, label);
        b.setGravity(android.view.Gravity.CENTER);
        b.setBackground(Ui.ripple(a, Ui.SURFACE2, 18, Ui.BORDER));
        b.setContentDescription(desc);
        b.setOnClickListener(l);
        return b;
    }

    private void pickHomeAgent() {
        final String current = Agents.homeAgent(a);
        LinearLayout body = Sheets.sheetBody(a, "Home agent", "Which agent opens when you launch Lemux.");
        final android.app.Dialog[] d = new android.app.Dialog[1];
        for (final Agents.Agent ag : Agents.list(a)) {
            boolean selected = ag.id.equals(current);
            Sheets.sheetRow(body, ag.name, ag.isDefault() ? "Default profile" : Agents.model(ag.id), selected, false, v -> {
                d[0].dismiss();
                Agents.setHomeAgent(a, ag.id);
                a.toast(ag.name + " is now your Home agent");
                refresh();
            });
        }
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void updateHermes() {
        final TextView out = Ui.mono(a, 11.5f, Ui.TEXT2);
        out.setText("Checking for Hermes updates…\n");
        out.setTextIsSelectable(true);
        out.setPadding(dp(12), dp(10), dp(12), dp(10));
        final MaxHeightScroll scroll = new MaxHeightScroll(a, dp(320));
        scroll.setBackground(Ui.round(a, Ui.CODE_BG, 12, 0));
        scroll.addView(out, new FrameLayout.LayoutParams(MATCH, WRAP));
        final android.app.Dialog d = Sheets.panel(a, "Hermes updates", "Runs apt through Lemux's retarget hook. Takes a minute if a new canary is out.",
            scroll, "Close", null, null, null);
        d.show();
        a.work(() -> {
            int code = Lemux.run(a,
                "DEBIAN_FRONTEND=noninteractive apt-get update && apt-get install --only-upgrade -y hermes-agent",
                line -> a.ui(() -> {
                    out.append(line + "\n");
                    scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                }), 20 * 60_000);
            String v = code == 0 ? Lemux.capture(a, "hermes --version 2>/dev/null | head -n 1", 15_000) : null;
            final int exit = code;
            final String ver = v == null ? null : Lemux.strip(v).trim();
            a.ui(() -> {
                out.append(exit == 0 ? "\nDone.\n" : "\nExited with " + exit + ".\n");
                scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
                if (exit == 0) {
                    if (ver != null && !ver.isEmpty()) mHermesVersion = ver;
                    Gateway.get().ensure(a, true);
                    refresh();
                }
            });
        });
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
