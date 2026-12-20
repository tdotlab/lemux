package com.termux.app.lemux;

import android.widget.EditText;
import android.widget.LinearLayout;

import android.app.Dialog;

import java.util.HashMap;
import java.util.Map;

/** Picking what an agent thinks with: provider, key, model. Sign-in providers go to the terminal,
 *  where Hermes runs its own OAuth flow. */
final class ModelSetup {

    private ModelSetup() {}

    /** done runs on the main thread after the agent's config changed (not after a terminal hand-off). */
    static void show(final LemuxActivity a, final Agents.Agent agent, final Runnable done) {
        String current = Agents.provider(agent.id);
        LinearLayout body = Sheets.sheetBody(a, "What should " + agent.name + " think with?",
            "Keys stay on this phone, in " + agent.name + "'s own settings.");
        final Dialog[] d = new Dialog[1];
        for (final Agents.Provider p : Agents.PROVIDERS) {
            Sheets.sheetRow(body, p.label, p.hint, p.id.equals(current), false, v -> {
                d[0].dismiss();
                if (p.terminal()) {
                    a.toast("Pick " + p.label + " in the terminal, then come back");
                    a.openTerminal(agent.cli() + " model");
                } else {
                    pick(a, agent, p, done);
                }
            });
        }
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    static void pick(final LemuxActivity a, final Agents.Agent agent, final Agents.Provider p, final Runnable done) {
        Map<String, String> env = Lemux.readEnv(Agents.env(agent.id));
        String old = env.get(p.env);
        final boolean have = old != null && !old.isEmpty();
        final EditText f = Sheets.field(a, have ? "Leave empty to keep the saved key" : "Paste your " + p.label + " key", true);
        Sheets.panel(a, p.label + " key",
            have ? "A key is already saved. Paste a new one to replace it." : "It's written to " + agent.name + "'s .env and nowhere else.",
            f, "Next", () -> {
                String key = f.getText().toString().trim();
                if (key.isEmpty() && !have) { a.toast("Paste a key first"); return; }
                if (!key.isEmpty()) {
                    Map<String, String> m = new HashMap<>();
                    m.put(p.env, key);
                    Lemux.setEnv(Agents.env(agent.id), m);
                }
                modelSheet(a, agent, p, !key.isEmpty(), done);
            }, null, null).show();
    }

    private static void modelSheet(final LemuxActivity a, final Agents.Agent agent, final Agents.Provider p,
                                   final boolean keyChanged, final Runnable done) {
        String current = Agents.model(agent.id);
        LinearLayout body = Sheets.sheetBody(a, "Pick a model", p.label);
        final Dialog[] d = new Dialog[1];
        for (final String m : p.models) {
            Sheets.sheetRow(body, m, null, m.equals(current), false, v -> { d[0].dismiss(); apply(a, agent, p, m, keyChanged, done); });
        }
        Sheets.sheetRow(body, "Other…", "Type a model name", false, false, v -> {
            d[0].dismiss();
            final EditText f = Sheets.field(a, "Model name", false);
            Sheets.panel(a, "Model", null, f, "Use it", () -> {
                String m = f.getText().toString().trim();
                if (!m.isEmpty()) apply(a, agent, p, m, keyChanged, done);
            }, null, null).show();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static void apply(final LemuxActivity a, final Agents.Agent agent, final Agents.Provider p, final String model,
                              final boolean keyChanged, final Runnable done) {
        a.toast("Switching " + agent.name + " to " + model);
        a.work(() -> {
            final StringBuilder log = new StringBuilder();
            String cli = agent.cli();
            int code = Lemux.run(a, cli + " config set model.provider " + Lemux.q(p.id) + " && "
                + cli + " config set model.default " + Lemux.q(model), s -> log.append(s).append('\n'), 60_000);
            final String err = code == 0 ? null : Agents.last(log.toString().trim(), 2);
            if (code == 0) Agents.setConfigured(a);
            if (code == 0 && keyChanged) Gateway.get().ensure(a, true);
            a.ui(() -> {
                if (err != null) a.toast(err.isEmpty() ? "Hermes refused the change" : err);
                else if (done != null) done.run();
            });
        });
    }
}
