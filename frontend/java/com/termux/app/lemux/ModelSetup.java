package com.termux.app.lemux;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Everything `hermes setup` / `hermes model` asks in a terminal, as native sheets: pick a
 *  provider, sign in (device code or browser) or paste a key, pick a model. The work is done by
 *  Hermes's own backend ({@link Backend}), so the rules (where keys go, what a provider needs,
 *  which models it has) stay Hermes's. Keys providers still work if that backend won't start. */
final class ModelSetup {

    private ModelSetup() {}

    // ------------------------------------------------------------------ provider picker

    /** done runs on the main thread after the agent's model changed. */
    static void show(final LemuxActivity a, final Agents.Agent agent, final Runnable done) {
        prewarm(a);
        String current = Agents.provider(agent.id);
        LinearLayout body = Sheets.sheetBody(a, "What should " + agent.name + " think with?",
            "Keys and sign-ins stay on this phone, in " + agent.name + "'s own settings.");
        final Dialog[] d = new Dialog[1];
        for (final Agents.Provider p : Agents.PROVIDERS) {
            Sheets.sheetRow(body, p.label, p.hint, p.id.equals(current), false, v -> { d[0].dismiss(); choose(a, agent, p, done); });
        }
        Sheets.sheetRow(body, "Every provider Hermes knows", "Local models, other clouds, other sign-ins", false, false,
            v -> { d[0].dismiss(); everything(a, agent, done); });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    /** One curated provider, whatever kind it is. */
    static void choose(LemuxActivity a, Agents.Agent agent, Agents.Provider p, Runnable done) {
        if (p.id.equals("custom")) custom(a, agent, done);
        else if (p.signIn()) signIn(a, agent, p.id, p.label, done);
        else pick(a, agent, p, done);
    }

    /** Quick callback when the user picks a model in the grouped picker sheet. */
    interface ModelPicked { void picked(String provider, String model); }

    /** Short display label for the composer pill: strips a leading vendor prefix if present. */
    static String shortModelName(String model) {
        if (model == null) return "";
        String m = model.trim();
        int slash = m.indexOf('/');
        return slash >= 0 && slash + 1 < m.length() ? m.substring(slash + 1) : m;
    }

    private static final class ProviderModels {
        final String slug, name;
        final List<String> models;
        ProviderModels(String slug, String name, List<String> models) {
            this.slug = slug; this.name = name; this.models = models;
        }
    }

    /** Grouped model picker sheet (models grouped by configured provider, deduplicated, current
     *  model checked). Uses the fast gateway endpoint first, falling back to `hermes serve`. */
    static void pickModel(final LemuxActivity a, final Agents.Agent agent,
                          final String currentProvider, final String currentModel,
                          final boolean perChat, final ModelPicked onPicked) {
        final Busy b = new Busy(a, "Models", "Loading available models…", null);
        a.work(() -> {
            JSONArray rows = null;
            if (Gateway.get().ready()) {
                try {
                    rows = Hermes.modelOptions(agent.id).optJSONArray("providers");
                } catch (Exception ignored) {}
            }
            if (rows == null) {
                try {
                    Backend.ensure(a);
                    rows = Backend.get("/api/model/options", agent.id).optJSONArray("providers");
                } catch (Exception ignored) {}
            }
            final List<ProviderModels> groups = groupConfiguredModels(rows, currentProvider, currentModel);
            a.ui(() -> {
                b.close();
                showGroupedModelSheet(a, agent, groups, currentProvider, currentModel, perChat, onPicked);
            });
        });
    }

    private static List<ProviderModels> groupConfiguredModels(JSONArray rows, String currentProvider, String currentModel) {
        List<ProviderModels> out = new ArrayList<>();
        Set<String> seenSlugs = new LinkedHashSet<>();
        if (rows != null) {
            for (int i = 0; i < rows.length(); i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row == null) continue;
                String slug = row.optString("slug", "").trim();
                if (slug.isEmpty() || !seenSlugs.add(slug.toLowerCase(java.util.Locale.US))) continue;
                boolean isCurrent = row.optBoolean("is_current", false)
                    || (currentProvider != null && currentProvider.equalsIgnoreCase(slug));
                boolean authed = row.has("authenticated") ? row.optBoolean("authenticated", false) : true;
                List<String> ids = new ArrayList<>();
                addIds(ids, row.optJSONArray("models"));
                if (!authed && !isCurrent) continue;
                if (ids.isEmpty() && isCurrent && currentModel != null && !currentModel.trim().isEmpty()) {
                    ids.add(currentModel.trim());
                }
                if (ids.isEmpty()) continue;
                String label = row.optString("name", "").trim();
                if (label.isEmpty()) label = Agents.providerLabel(slug);
                out.add(new ProviderModels(slug, label, ids));
            }
        }
        // Ensure the currently active model is always visible and checkable even if offline.
        if (currentModel != null && !currentModel.trim().isEmpty()) {
            String cur = currentModel.trim();
            boolean found = false;
            for (ProviderModels pm : out) {
                for (String m : pm.models) {
                    if (m.equalsIgnoreCase(cur)) { found = true; break; }
                }
                if (found) break;
            }
            if (!found) {
                String pSlug = currentProvider == null || currentProvider.trim().isEmpty() ? "current" : currentProvider.trim();
                String pLabel = Agents.providerLabel(pSlug);
                List<String> single = new ArrayList<>();
                single.add(cur);
                out.add(0, new ProviderModels(pSlug, pLabel, single));
            }
        }
        return out;
    }

    private static void showGroupedModelSheet(final LemuxActivity a, final Agents.Agent agent,
                                              final List<ProviderModels> groups,
                                              final String currentProvider, final String currentModel,
                                              final boolean perChat, final ModelPicked onPicked) {
        LinearLayout body = Sheets.sheetBody(a, "Switch model",
            perChat ? agent.name + " · this chat" : agent.name + " · default model");
        final Dialog[] d = new Dialog[1];

        int totalModels = 0;
        for (ProviderModels pm : groups) totalModels += pm.models.size();

        final LinearLayout list = Ui.column(a);
        if (totalModels > 8) {
            android.widget.EditText filter = Sheets.field(a, "Filter models…", false);
            filter.setTextSize(14);
            filter.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
            LinearLayout.LayoutParams flp = Ui.match();
            flp.setMargins(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 6));
            body.addView(filter, flp);
            filter.addTextChangedListener(new android.text.TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                @Override public void afterTextChanged(android.text.Editable s) {
                    renderGroupedModels(a, agent, list, groups, currentProvider, currentModel,
                        s.toString().trim().toLowerCase(java.util.Locale.ROOT), d, onPicked);
                }
            });
        }

        renderGroupedModels(a, agent, list, groups, currentProvider, currentModel, "", d, onPicked);

        Sheets.sheetSection(list, "PROVIDERS");
        Sheets.sheetRow(list, "Add or manage providers", "Sign in or paste an API key", false, false, v -> {
            d[0].dismiss();
            show(a, agent, () -> {
                if (onPicked != null) {
                    String np = Agents.provider(agent.id), nm = Agents.model(agent.id);
                    if (nm != null && !nm.isEmpty()) onPicked.picked(np, nm);
                }
            });
        });

        MaxHeightScroll scroll = new MaxHeightScroll(a, 0.72f);
        scroll.addView(list);
        body.addView(scroll, Ui.match());
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static void renderGroupedModels(final LemuxActivity a, final Agents.Agent agent, LinearLayout list,
                                            List<ProviderModels> groups, String currentProvider, String currentModel,
                                            String query, final Dialog[] d, final ModelPicked onPicked) {
        list.removeAllViews();
        int shown = 0;
        for (final ProviderModels pm : groups) {
            List<String> matches = new ArrayList<>();
            for (String m : pm.models) {
                if (query.isEmpty()
                    || m.toLowerCase(java.util.Locale.ROOT).contains(query)
                    || pm.name.toLowerCase(java.util.Locale.ROOT).contains(query)) {
                    matches.add(m);
                }
            }
            if (matches.isEmpty()) continue;
            Sheets.sheetSection(list, pm.name.toUpperCase(java.util.Locale.US));
            for (final String m : matches) {
                boolean selected = currentModel != null && m.equalsIgnoreCase(currentModel.trim())
                    && (currentProvider == null || currentProvider.isEmpty() || currentProvider.equalsIgnoreCase(pm.slug)
                        || "current".equals(pm.slug));
                Sheets.sheetRow(list, m, null, selected, false, v -> {
                    d[0].dismiss();
                    if (onPicked != null) onPicked.picked(pm.slug, m);
                });
                shown++;
            }
        }
        if (shown == 0) {
            TextView empty = Ui.text(a, 13.5f, Ui.MUTED,
                groups.isEmpty() ? "No providers configured yet." : "No models match \"" + query + "\".");
            empty.setPadding(Ui.dp(a, 20), Ui.dp(a, 10), Ui.dp(a, 20), Ui.dp(a, 10));
            list.addView(empty);
        }
    }

    /** Persists a provider/model choice as the agent's default in config.yaml. */
    static void applyAgentDefault(final LemuxActivity a, final Agents.Agent agent,
                                  final String provider, final String model, final Runnable done) {
        apply(a, agent, provider, model, false, null, null, false, done);
    }

    /** Starts Hermes's backend early so the sign-in sheet doesn't wait on it. */
    static void prewarm(final LemuxActivity a) {
        if (!Lemux.installed()) return;
        a.work(() -> { try { Backend.ensure(a); } catch (Exception ignored) {} });
    }

    // ------------------------------------------------------------------ keys

    static void pick(final LemuxActivity a, final Agents.Agent agent, final Agents.Provider p, final Runnable done) {
        key(a, agent, p.id, p.label, p.env, p.models, done);
    }

    private static void key(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                            final String envVar, final String[] curated, final Runnable done) {
        Map<String, String> env = Lemux.readEnv(Agents.env(agent.id));
        String old = env.get(envVar);
        final boolean have = old != null && !old.isEmpty();
        final EditText f = Sheets.field(a, have ? "Leave empty to keep the saved key" : "Paste your " + label + " key", true);
        Sheets.panel(a, label + " key",
            have ? "A key is already saved. Paste a new one to replace it." : "Hermes checks it, then keeps it in " + agent.name + "'s .env.",
            f, "Next", () -> {
                final String k = f.getText().toString().trim();
                if (k.isEmpty() && !have) { a.toast("Paste a key first"); return; }
                if (k.isEmpty()) { models(a, agent, provider, label, curated, false, null, null, done); return; }
                final Busy b = new Busy(a, "Checking the key", "Asking " + label + " if it works.", null);
                a.work(() -> {
                    String problem = null, warning = null;
                    boolean saved = false;
                    try {
                        Backend.ensure(a);
                        JSONObject v = Backend.post("/api/providers/validate", null, Json.obj("key", envVar).put("value", k));
                        if (!v.optBoolean("ok") && v.optBoolean("reachable", true)) problem = v.optString("message", "That key was refused.");
                        else if (!v.optBoolean("ok")) warning = "Couldn't reach " + label + " to check it; saved anyway.";
                        if (problem == null) {
                            JSONObject body = Json.obj("key", envVar).put("value", k).put("provider_setup", true);
                            Backend.call("PUT", "/api/env", agent.id, body, 30_000);
                            saved = true;
                        }
                    } catch (Exception e) {
                        // Backend down: save the key the plain way so keys never depend on it.
                    }
                    if (problem == null && !saved) {
                        Map<String, String> m = new HashMap<>();
                        m.put(envVar, k);
                        saved = Lemux.setEnv(Agents.env(agent.id), m);
                    }
                    if (problem == null && saved) {
                        Lemux.ensureApiConfig();
                        if (Gateway.get().state() == Gateway.State.STOPPED) Gateway.get().ensure(a, false);
                    }
                    final String bad = problem, warn = warning;
                    final boolean ok = saved;
                    a.ui(() -> {
                        b.close();
                        if (bad != null) { a.toast(bad); key(a, agent, provider, label, envVar, curated, done); return; }
                        if (!ok) { a.toast("Couldn't save the key"); return; }
                        if (warn != null) a.toast(warn);
                        models(a, agent, provider, label, curated, true, null, null, done);
                    });
                });
            }, null, null).show();
    }

    // ------------------------------------------------------------------ custom endpoint

    static void custom(final LemuxActivity a, final Agents.Agent agent, final Runnable done) {
        final LinearLayout fields = Ui.column(a);
        final EditText url = Sheets.field(a, "https://host:port/v1", false);
        final EditText key = Sheets.field(a, "API key (if it needs one)", true);
        fields.addView(url, Ui.match());
        fields.addView(key, Ui.match());
        Ui.margins(key, 0, Ui.dp(a, 8), 0, 0);
        Sheets.panel(a, "Another endpoint", "Any OpenAI-compatible server: Ollama, llama.cpp, vLLM, LM Studio, a gateway.",
            fields, "Connect", () -> {
                final String u = url.getText().toString().trim(), k = key.getText().toString().trim();
                if (u.isEmpty()) { a.toast("Type the address first"); return; }
                final Busy b = new Busy(a, "Connecting", "Asking " + u + " what models it has.", null);
                a.work(() -> {
                    String err = null, base = u;
                    List<String> found = new ArrayList<>();
                    try {
                        Backend.ensure(a);
                        JSONObject v = Backend.post("/api/providers/validate", null,
                            Json.obj("key", "OPENAI_BASE_URL").put("value", u).put("api_key", k));
                        if (!v.optBoolean("ok")) err = v.optString("message", "It didn't answer.");
                        base = v.optString("resolved_base_url", u);
                        addIds(found, v.optJSONArray("models"));
                    } catch (Exception e) {
                        err = "Hermes's backend isn't running: " + e.getMessage();
                    }
                    final String problem = err, resolved = base;
                    a.ui(() -> {
                        b.close();
                        if (problem != null) { a.toast(problem); return; }
                        String[] ids = found.toArray(new String[0]);
                        models(a, agent, "custom", resolved, ids, true, resolved, k, done);
                    });
                });
            }, null, null).show();
        url.requestFocus();
    }

    // ------------------------------------------------------------------ sign-in

    /** OAuth through Hermes's backend: a device code to type on another page, or a browser
     *  sign-in whose code comes back here. Only "external" providers (their own CLI owns the
     *  login) still need the terminal. */
    static void signIn(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                       final Runnable done) {
        final Busy b = new Busy(a, "Signing in to " + label, "Starting Hermes's sign-in.", null);
        a.work(() -> {
            JSONObject start = null;
            String err = null;
            try {
                Backend.ensure(a);
                start = Backend.post("/api/providers/oauth/" + Hermes.enc(provider) + "/start", agent.id, null);
            } catch (Exception e) {
                err = e.getMessage() == null ? e.toString() : e.getMessage();
            }
            final JSONObject s = start;
            final String problem = err;
            a.ui(() -> {
                b.close();
                if (s == null) {
                    Sheets.panel(a, "Sign-in didn't start", problem + "\n\nHermes can still do it in the terminal.", null,
                        "Use the terminal", () -> a.openTerminal(agent.cli() + " auth add " + Lemux.q(provider)), null, null).show();
                    return;
                }
                if ("pkce".equals(s.optString("flow"))) browser(a, agent, provider, label, s, done);
                else deviceCode(a, agent, provider, label, s, done);
            });
        });
    }

    private static void deviceCode(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                                   final JSONObject s, final Runnable done) {
        final String sid = s.optString("session_id"), code = s.optString("user_code"), url = s.optString("verification_url");
        LinearLayout body = Sheets.sheetBody(a, "Sign in to " + label,
            "Open the page, enter this code, and approve. Lemux notices when you're done.");
        TextView big = Ui.mono(a, 30, Ui.TEXT);
        big.setText(code);
        big.setLetterSpacing(0.12f);
        big.setGravity(Gravity.CENTER);
        big.setTextIsSelectable(true);
        big.setPadding(0, Ui.dp(a, 14), 0, Ui.dp(a, 14));
        big.setBackground(Ui.round(a, Ui.CODE_BG, 14, Ui.BORDER));
        LinearLayout.LayoutParams lp = Ui.match();
        lp.setMargins(Ui.dp(a, 20), Ui.dp(a, 4), Ui.dp(a, 20), Ui.dp(a, 12));
        body.addView(big, lp);
        final Waiter w = new Waiter(a, body, "Waiting for you to approve");
        TextView open = Ui.button(a, "Copy code and open", true);
        open.setOnClickListener(v -> { copy(a, code); browse(a, url); });
        TextView cancel = Ui.button(a, "Cancel", false);
        LinearLayout buttons = buttons(a, cancel, open);
        body.addView(buttons, Ui.match());
        final Dialog d = Sheets.sheet(body);
        d.setCanceledOnTouchOutside(false);
        cancel.setOnClickListener(v -> d.cancel());
        d.setOnCancelListener(x -> { w.stop(); cancelSession(a, sid); });
        d.show();
        poll(a, agent, provider, label, sid, w, d, done);
    }

    private static void browser(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                                final JSONObject s, final Runnable done) {
        final String sid = s.optString("session_id"), url = s.optString("auth_url");
        LinearLayout body = Sheets.sheetBody(a, "Sign in to " + label,
            "Finish in the browser. If it ends on a code, or on a page that won't load, paste the code or that page's whole address here.");
        final EditText f = Sheets.field(a, "Code or address", false);
        LinearLayout.LayoutParams lp = Ui.match();
        lp.setMargins(Ui.dp(a, 20), 0, Ui.dp(a, 20), Ui.dp(a, 4));
        body.addView(f, lp);
        final Waiter w = new Waiter(a, body, "Waiting for the browser");
        TextView again = Ui.button(a, "Open again", false);
        again.setOnClickListener(v -> browse(a, url));
        TextView submit = Ui.button(a, "Submit", true);
        body.addView(buttons(a, again, submit), Ui.match());
        final Dialog d = Sheets.sheet(body);
        d.setCanceledOnTouchOutside(false);
        d.setOnCancelListener(x -> { w.stop(); cancelSession(a, sid); });
        submit.setOnClickListener(v -> {
            final String code = f.getText().toString().trim();
            if (code.isEmpty()) { a.toast("Paste the code first"); return; }
            w.say("Checking the code");
            a.work(() -> {
                String err = null;
                try {
                    JSONObject r = Backend.post("/api/providers/oauth/" + Hermes.enc(provider) + "/submit", agent.id,
                        Json.obj("session_id", sid).put("code", code));
                    if (!r.optBoolean("ok") && !"pending".equals(r.optString("status"))) err = r.optString("message", "That code didn't work.");
                } catch (Exception e) {
                    err = e.getMessage();
                }
                final String problem = err;
                if (problem != null) a.ui(() -> { w.say("Waiting for the browser"); a.toast(problem); });
                // Success lands through the poll loop.
            });
        });
        d.show();
        browse(a, url);
        poll(a, agent, provider, label, sid, w, d, done);
    }

    /** Long-polls the session until it leaves pending, then moves on to the model. */
    private static void poll(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                             final String sid, final Waiter w, final Dialog d, final Runnable done) {
        a.work(() -> {
            JSONObject last = null;
            int errors = 0;
            while (!w.stopped()) {
                try {
                    last = Backend.call("GET", "/api/providers/oauth/" + Hermes.enc(provider) + "/poll/" + Hermes.enc(sid)
                        + "?wait=20", agent.id, null, 30_000);
                    errors = 0;
                    if (!"pending".equals(last.optString("status"))) break;
                } catch (Exception e) {
                    if (++errors >= 5) { last = Json.obj("status", "error"); Json.put(last, "error_message", e.getMessage()); break; }
                    try { Thread.sleep(2000); } catch (InterruptedException ie) { return; }
                }
            }
            if (w.stopped() || last == null) return;
            final JSONObject r = last;
            a.ui(() -> {
                if (w.stopped()) return;
                w.stop();
                d.dismiss();
                String status = r.optString("status");
                if ("approved".equals(status)) {
                    String who = Json.str(r, "account_email");
                    a.toast(who.isEmpty() ? "Signed in to " + label : "Signed in as " + who);
                    Agents.setConfigured(a);
                    a.work(() -> {
                        Lemux.ensureApiConfig();
                        if (Gateway.get().state() == Gateway.State.STOPPED) Gateway.get().ensure(a, false);
                    });
                    Agents.Provider p = Agents.findProvider(provider);
                    models(a, agent, provider, label, p == null ? new String[0] : p.models, true, null, null, done);
                } else {
                    String m = Json.str(r, "error_message");
                    a.toast(m.isEmpty() ? "Sign-in " + status : m);
                }
            });
        });
    }

    private static void cancelSession(final LemuxActivity a, final String sid) {
        a.work(() -> { try { Backend.call("DELETE", "/api/providers/oauth/sessions/" + Hermes.enc(sid), null, null, 10_000); } catch (Exception ignored) {} });
    }

    // ------------------------------------------------------------------ every provider

    /** Hermes's whole catalog: sign-ins, every key provider it knows, local servers. */
    static void everything(final LemuxActivity a, final Agents.Agent agent, final Runnable done) {
        final Busy b = new Busy(a, "Every provider", "Asking Hermes what it knows.", null);
        a.work(() -> {
            JSONArray rows = null, oauth = null;
            JSONObject env = null;
            String err = null;
            try {
                Backend.ensure(a);
                rows = Backend.get("/api/model/options?include_unconfigured=true", agent.id).optJSONArray("providers");
                oauth = Backend.get("/api/providers/oauth", agent.id).optJSONArray("providers");
                env = Backend.get("/api/env", agent.id);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final JSONArray providers = rows, signIns = oauth;
            final JSONObject vars = env;
            final String problem = err;
            a.ui(() -> {
                b.close();
                if (problem != null || providers == null) {
                    Sheets.panel(a, "Hermes's backend didn't answer", problem + "\n\nThe terminal still has every provider.", null,
                        "Use the terminal", () -> a.openTerminal(agent.cli() + " model"), null, null).show();
                    return;
                }
                catalog(a, agent, providers, signIns, vars, done);
            });
        });
    }

    private static void catalog(final LemuxActivity a, final Agents.Agent agent, JSONArray providers, JSONArray signIns,
                                JSONObject vars, final Runnable done) {
        LinearLayout body = Sheets.sheetBody(a, "Every provider", "Ready ones first. Tap one to set it up or pick its model.");
        final Dialog[] d = new Dialog[1];
        final Map<String, JSONObject> oauth = new HashMap<>();
        if (signIns != null) for (int i = 0; i < signIns.length(); i++) {
            JSONObject o = signIns.optJSONObject(i);
            if (o != null) oauth.put(o.optString("id"), o);
        }
        Set<String> shown = new LinkedHashSet<>();
        for (int i = 0; i < providers.length(); i++) {
            final JSONObject row = providers.optJSONObject(i);
            if (row == null) continue;
            final String slug = row.optString("slug"), name = row.optString("name", slug);
            if (slug.isEmpty() || !shown.add(slug)) continue;
            final boolean ready = row.optBoolean("authenticated", row.optJSONArray("models") != null && row.optJSONArray("models").length() > 0
                && !row.has("authenticated"));
            final List<String> ids = new ArrayList<>();
            addIds(ids, row.optJSONArray("models"));
            final String envVar = primaryEnv(vars, slug);
            final JSONObject sign = oauth.get(slug);
            String hint = row.optBoolean("is_current") ? "In use" : ready ? ids.size() + " models" : sign != null ? "Sign in"
                : envVar != null ? "Needs a key" : "Set up in the terminal";
            Sheets.sheetRow(body, name, hint, row.optBoolean("is_current"), false, v -> {
                d[0].dismiss();
                String[] curated = ids.toArray(new String[0]);
                if (ready) models(a, agent, slug, name, curated, false, null, null, done);
                else if (sign != null && !"external".equals(sign.optString("flow"))) signIn(a, agent, slug, name, done);
                else if (envVar != null) key(a, agent, slug, name, envVar, curated, done);
                else a.openTerminal(agent.cli() + " model");
            });
        }
        for (final JSONObject o : oauth.values()) {
            final String id = o.optString("id");
            if (shown.contains(id) || "external".equals(o.optString("flow"))) continue;
            JSONObject st = o.optJSONObject("status");
            boolean in = st != null && st.optBoolean("logged_in");
            Sheets.sheetRow(body, o.optString("name", id), in ? "Signed in" : "Sign in", false, false,
                v -> { d[0].dismiss(); signIn(a, agent, id, o.optString("name", id), done); });
        }
        android.widget.ScrollView scroll = new MaxHeightScroll(a, 0.8f);
        scroll.addView(body);
        d[0] = Sheets.sheet(scroll);
        d[0].show();
    }

    /** The env var Hermes's catalog marks as a provider's own key. */
    private static String primaryEnv(JSONObject vars, String slug) {
        if (vars == null) return null;
        String fallback = null;
        java.util.Iterator<String> it = vars.keys();
        while (it.hasNext()) {
            String k = it.next();
            JSONObject v = vars.optJSONObject(k);
            if (v == null || !slug.equals(v.optString("provider"))) continue;
            if (v.optBoolean("provider_primary")) return k;
            if (fallback == null && v.optBoolean("is_password") && k.endsWith("_API_KEY")) fallback = k;
        }
        return fallback;
    }

    // ------------------------------------------------------------------ models

    /** Hermes's live model list for the provider (recommended first), else the curated one. */
    private static void models(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                               final String[] curated, final boolean credsChanged, final String baseUrl, final String apiKey,
                               final Runnable done) {
        final Busy b = new Busy(a, "Models", "Asking " + label + " what it has.", null);
        a.work(() -> {
            final List<String> ids = new ArrayList<>();
            String recommended = null;
            if (!"custom".equals(provider)) {
                try {
                    Backend.ensure(a);
                    JSONObject r = Backend.get("/api/model/recommended-default?provider=" + Hermes.enc(provider), agent.id);
                    recommended = Json.str(r, "model");
                    JSONArray rows = Backend.get("/api/model/options", agent.id).optJSONArray("providers");
                    if (rows != null) for (int i = 0; i < rows.length(); i++) {
                        JSONObject row = rows.optJSONObject(i);
                        if (row != null && provider.equals(row.optString("slug"))) addIds(ids, row.optJSONArray("models"));
                    }
                } catch (Exception ignored) {}
            }
            if (ids.isEmpty() && curated != null) {
                Set<String> seen = new LinkedHashSet<>();
                for (String m : curated) {
                    if (m == null) continue;
                    String t = m.trim();
                    if (!t.isEmpty() && seen.add(t.toLowerCase(java.util.Locale.US))) ids.add(t);
                }
            }
            if (recommended != null) {
                String recTrim = recommended.trim();
                if (!recTrim.isEmpty()) {
                    for (int i = ids.size() - 1; i >= 0; i--) {
                        if (ids.get(i).equalsIgnoreCase(recTrim)) ids.remove(i);
                    }
                    ids.add(0, recTrim);
                    recommended = recTrim;
                }
            }
            final String rec = recommended;
            a.ui(() -> {
                b.close();
                modelSheet(a, agent, provider, label, ids, rec, credsChanged, baseUrl, apiKey, done);
            });
        });
    }

    private static void modelSheet(final LemuxActivity a, final Agents.Agent agent, final String provider, final String label,
                                   List<String> ids, String recommended, final boolean credsChanged, final String baseUrl,
                                   final String apiKey, final Runnable done) {
        String current = Agents.model(agent.id);
        LinearLayout body = Sheets.sheetBody(a, "Pick a model", label);
        final Dialog[] d = new Dialog[1];
        int n = 0;
        for (final String m : ids) {
            if (n++ >= 40) break;
            Sheets.sheetRow(body, m, m.equals(recommended) ? "Recommended" : null, m.equals(current), false,
                v -> { d[0].dismiss(); apply(a, agent, provider, m, credsChanged, baseUrl, apiKey, false, done); });
        }
        Sheets.sheetRow(body, "Other…", "Type a model name", false, false, v -> {
            d[0].dismiss();
            final EditText f = Sheets.field(a, "Model name", false);
            Sheets.panel(a, "Model", null, f, "Use it", () -> {
                String m = f.getText().toString().trim();
                if (!m.isEmpty()) apply(a, agent, provider, m, credsChanged, baseUrl, apiKey, false, done);
            }, null, null).show();
        });
        android.widget.ScrollView scroll = new MaxHeightScroll(a, 0.8f);
        scroll.addView(body);
        d[0] = Sheets.sheet(scroll);
        d[0].show();
    }

    /** POST /api/model/set (Hermes's own writer for config.yaml); the CLI if the backend is down. */
    private static void apply(final LemuxActivity a, final Agents.Agent agent, final String provider, final String model,
                              final boolean credsChanged, final String baseUrl, final String apiKey, final boolean confirmed,
                              final Runnable done) {
        a.toast("Switching " + agent.name + " to " + model);
        a.work(() -> {
            String err = null, confirm = null;
            boolean ok = false;
            try {
                Backend.ensure(a);
                JSONObject body = Json.obj("scope", "main").put("provider", provider).put("model", model);
                if (baseUrl != null) body.put("base_url", baseUrl);
                if (apiKey != null && !apiKey.isEmpty()) body.put("api_key", apiKey);
                if (confirmed) body.put("confirm_expensive_model", true);
                if (!agent.isDefault()) body.put("profile", agent.id);
                JSONObject r = Backend.post("/api/model/set", agent.id, body);
                if (r.optBoolean("confirm_required")) confirm = r.optString("confirm_message", "This model is expensive.");
                else if (r.optBoolean("ok", true)) ok = true;
                else err = Json.str(r, "error").isEmpty() ? Json.str(r, "message") : Json.str(r, "error");
            } catch (Exception e) {
                // Backend down: the CLI writes the same two keys.
                StringBuilder log = new StringBuilder();
                String cli = agent.cli();
                String script = cli + " config set model.provider " + Lemux.q(provider) + " && "
                    + cli + " config set model.default " + Lemux.q(model);
                if (baseUrl != null) script += " && " + cli + " config set model.base_url " + Lemux.q(baseUrl);
                int code = Lemux.run(a, script, s -> log.append(s).append('\n'), 60_000);
                ok = code == 0;
                if (!ok) err = Agents.last(log.toString().trim(), 2);
            }
            if (ok) {
                Agents.setConfigured(a);
                if (credsChanged) {
                    Gateway.State st = Gateway.get().state();
                    Gateway.get().ensure(a, st == Gateway.State.READY || st == Gateway.State.STARTING);
                }
            }
            final String problem = err, ask = confirm;
            final boolean fine = ok;
            a.ui(() -> {
                if (ask != null) {
                    Sheets.panel(a, "Heads up", ask, null, "Use it anyway",
                        () -> apply(a, agent, provider, model, credsChanged, baseUrl, apiKey, true, done), "Pick another", null).show();
                } else if (!fine) {
                    a.toast(problem == null || problem.isEmpty() ? "Hermes refused the change" : problem);
                } else if (done != null) {
                    done.run();
                }
            });
        });
    }

    // ------------------------------------------------------------------ bits

    private static void addIds(List<String> out, JSONArray models) {
        if (models == null) return;
        Set<String> seen = new LinkedHashSet<>();
        for (String existing : out) seen.add(existing.trim().toLowerCase(java.util.Locale.US));
        for (int i = 0; i < models.length(); i++) {
            Object o = models.opt(i);
            String id = o instanceof JSONObject ? ((JSONObject) o).optString("id", ((JSONObject) o).optString("name")) : String.valueOf(o);
            if (id == null) continue;
            id = id.trim();
            if (!id.isEmpty() && !"null".equals(id) && seen.add(id.toLowerCase(java.util.Locale.US))) out.add(id);
        }
    }

    private static void copy(Context c, String text) {
        ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("code", text));
    }

    private static void browse(LemuxActivity a, String url) {
        if (url == null || url.isEmpty()) return;
        try {
            a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Exception e) {
            copy(a, url);
            a.toast("No browser found; the address is copied");
        }
    }

    private static LinearLayout buttons(Context c, TextView second, TextView first) {
        LinearLayout row = Ui.row(c);
        row.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(c, 20), Ui.dp(c, 12), Ui.dp(c, 20), Ui.dp(c, 6));
        row.addView(second);
        row.addView(first);
        Ui.margins(first, Ui.dp(c, 10), 0, 0, 0);
        return row;
    }

    /** A spinner and a status line inside a sheet, with a stop flag for the poll loop. */
    private static final class Waiter {
        private final TextView mText;
        private volatile boolean mStopped;
        Waiter(Context c, LinearLayout parent, String text) {
            LinearLayout row = Ui.row(c);
            row.setGravity(Gravity.CENTER);
            row.setPadding(Ui.dp(c, 20), Ui.dp(c, 4), Ui.dp(c, 20), Ui.dp(c, 4));
            BotView.Spinner sp = new BotView.Spinner(c, Ui.MUTED);
            row.addView(sp, new LinearLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16)));
            mText = Ui.text(c, 13, Ui.MUTED, text);
            row.addView(mText);
            Ui.margins(mText, Ui.dp(c, 8), 0, 0, 0);
            parent.addView(row, Ui.lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        void say(String s) { mText.setText(s); }
        void stop() { mStopped = true; }
        boolean stopped() { return mStopped; }
    }

    /** A small sheet that says what's happening while background work runs. */
    static final class Busy {
        private final Dialog mDialog;
        Busy(LemuxActivity a, String title, String message, final Runnable onCancel) {
            LinearLayout body = Sheets.sheetBody(a, title, message);
            BotView.Spinner sp = new BotView.Spinner(a, Ui.MUTED);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26));
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.setMargins(0, Ui.dp(a, 6), 0, Ui.dp(a, 14));
            body.addView(sp, lp);
            mDialog = Sheets.sheet(body);
            mDialog.setCanceledOnTouchOutside(false);
            mDialog.setCancelable(onCancel != null);
            if (onCancel != null) mDialog.setOnCancelListener(x -> onCancel.run());
            mDialog.show();
        }
        void close() { try { mDialog.dismiss(); } catch (Exception ignored) {} }
    }
}
