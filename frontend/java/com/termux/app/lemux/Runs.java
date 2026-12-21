package com.termux.app.lemux;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Chat turns in flight. A stream lives here, not in a screen, because Hermes takes a dropped
 *  connection as an interrupt: leaving a chat must not stop its turn. Keys are "profile/session". */
final class Runs {

    /** One tool call, note or piece of thinking inside a turn. */
    static final class Step {
        String tool, preview, output;
        boolean done, failed, thinking, open;
        long started, ended;
    }

    static final class Run {
        final String profile, session;
        String runId;
        final StringBuilder text = new StringBuilder();
        final List<Step> steps = new ArrayList<>();
        JSONObject approval;
        final long started = System.currentTimeMillis();
        long ended;
        boolean done;
        String error;
        String userText;
        List<String> files = new ArrayList<>();
        Hermes.Stream stream;

        Run(String profile, String session) { this.profile = profile; this.session = session; }

        String key() { return Runs.key(profile, session); }

        int toolCount() {
            int n = 0;
            for (Step s : steps) if (s.tool != null) n++;
            return n;
        }
    }

    interface Listener { void runChanged(Run r); }

    private static final Handler sMain = new Handler(Looper.getMainLooper());
    private static final Map<String, Run> sRuns = new HashMap<>();
    private static final Map<String, List<Listener>> sListeners = new HashMap<>();
    private static final List<Listener> sGlobal = new ArrayList<>();
    private static final Set<String> sPending = new HashSet<>();
    /** The chat on screen, which never gets an unread mark. */
    static String sOpen;
    private static Context sApp;

    private Runs() {}

    static String key(String profile, String session) {
        return (profile == null ? Agents.DEFAULT : profile) + "/" + session;
    }

    static Run get(String profile, String session) { return sRuns.get(key(profile, session)); }

    /** How many turns an agent has running. */
    static int running(String profile) {
        int n = 0;
        String p = (profile == null ? Agents.DEFAULT : profile) + "/";
        for (Run r : sRuns.values()) if (!r.done && r.key().startsWith(p)) n++;
        return n;
    }

    /** Every agent with a turn running, for the notification. Main thread. */
    static Set<String> workingAgents() {
        Set<String> out = new HashSet<>();
        for (Run r : sRuns.values()) if (!r.done) out.add(r.profile);
        return out;
    }

    static Set<String> runningKeys() {
        Set<String> out = new HashSet<>();
        for (Run r : sRuns.values()) if (!r.done) out.add(r.key());
        return out;
    }

    static boolean isRunning(String profile, String session) {
        Run r = get(profile, session);
        return r != null && !r.done;
    }

    static void listen(String key, Listener l) {
        List<Listener> ls = sListeners.get(key);
        if (ls == null) sListeners.put(key, ls = new ArrayList<>());
        if (!ls.contains(l)) ls.add(l);
    }

    static void unlisten(String key, Listener l) {
        List<Listener> ls = sListeners.get(key);
        if (ls != null) ls.remove(l);
    }

    static void listenAll(Listener l) { if (!sGlobal.contains(l)) sGlobal.add(l); }
    static void unlistenAll(Listener l) { sGlobal.remove(l); }

    /** The chat has reloaded its history from Hermes, so the finished turn is no longer needed. */
    static void forget(String profile, String session) {
        Run r = sRuns.get(key(profile, session));
        if (r != null && r.done) sRuns.remove(r.key());
    }

    // ------------------------------------------------------------------ unread

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lemux", 0); }

    static boolean unread(Context c, String profile, String session) {
        return prefs(c).getStringSet("unread", new HashSet<String>()).contains(key(profile, session));
    }

    static void markRead(Context c, String profile, String session) {
        Set<String> s = new HashSet<>(prefs(c).getStringSet("unread", new HashSet<String>()));
        if (s.remove(key(profile, session))) prefs(c).edit().putStringSet("unread", s).apply();
    }

    private static void markUnread(String key) {
        if (sApp == null) return;
        Set<String> s = new HashSet<>(prefs(sApp).getStringSet("unread", new HashSet<String>()));
        if (s.add(key)) prefs(sApp).edit().putStringSet("unread", s).apply();
    }

    // ------------------------------------------------------------------ starting and steering

    /** Starts a turn. The message is a string or a JSON array of parts; level is the thinking level
     *  picked for the chat, or null. */
    static Run start(Context ctx, String profile, String session, Object message, String level, String userText, List<String> files) {
        sApp = ctx.getApplicationContext();
        final Run r = new Run(profile == null ? Agents.DEFAULT : profile, session);
        r.userText = userText;
        if (files != null) r.files = new ArrayList<>(files);
        Run old = sRuns.get(r.key());
        if (old != null && !old.done && old.stream != null) old.stream.cancel();
        sRuns.put(r.key(), r);
        Background.refresh();
        r.stream = Hermes.chat(r.profile, session, message, Reasoning.options(level), new Hermes.Events() {
            @Override public void event(final String name, final JSONObject data) {
                sMain.post(() -> handle(r, name, data));
            }
            @Override public void closed(final String error) {
                sMain.post(() -> finish(r, error));
            }
        });
        changed(r, true);
        return r;
    }

    static void stop(final Run r) {
        if (r == null || r.done) return;
        final String runId = r.runId;
        new Thread(() -> {
            boolean ok = false;
            if (runId != null) try { Hermes.stop(r.profile, runId); ok = true; } catch (Exception ignored) {}
            if (!ok && r.stream != null) r.stream.cancel();
        }, "lemux-stop").start();
    }

    static void steer(final Run r, final String text, final Runnable onAccepted, final Lemux.Lines onError) {
        if (r == null || r.done || r.runId == null || text == null || text.trim().isEmpty()) return;
        final String runId = r.runId, clean = text.trim();
        new Thread(() -> {
            try {
                Hermes.steer(r.profile, runId, clean);
                sMain.post(() -> {
                    Step s = new Step();
                    s.preview = "Steered: " + clean;
                    s.done = true;
                    s.started = s.ended = System.currentTimeMillis();
                    r.steps.add(s);
                    changed(r, true);
                    if (onAccepted != null) onAccepted.run();
                });
            } catch (Exception e) {
                if (onError != null) sMain.post(() -> onError.line(e.getMessage()));
            }
        }, "lemux-steer").start();
    }

    /** once, session, always or deny. */
    static void approve(final Run r, final String choice, final Lemux.Lines onError) {
        if (r == null || r.approval == null) return;
        final String runId = r.runId != null ? r.runId : Json.str(r.approval, "run_id");
        r.approval = null;
        changed(r, true);
        new Thread(() -> {
            try { Hermes.approve(r.profile, runId, choice); }
            catch (Exception e) { if (onError != null) sMain.post(() -> onError.line(e.getMessage())); }
        }, "lemux-approve").start();
    }

    // ------------------------------------------------------------------ events

    private static void handle(Run r, String name, JSONObject d) {
        if (r.done) return;
        String rid = Json.str(d, "run_id");
        if (rid.length() > 0) r.runId = rid;
        switch (name) {
            case "assistant.delta":
                r.text.append(Json.str(d, "delta"));
                break;
            case "tool.progress":
                // Hermes sends the opening of what the model thought, once per answer it gives;
                // the whole of it comes with the history when the turn is over.
                if ("_thinking".equals(Json.str(d, "tool_name"))) r.steps.add(thought(Json.str(d, "delta")));
                break;
            case "tool.started": {
                Step s = new Step();
                s.tool = Json.str(d, "tool_name");
                s.preview = preview(d);
                s.started = System.currentTimeMillis();
                r.steps.add(s);
                break;
            }
            case "tool.completed":
            case "tool.failed": {
                String tool = Json.str(d, "tool_name");
                Step s = null;
                for (int i = r.steps.size() - 1; i >= 0; i--) {
                    Step x = r.steps.get(i);
                    if (!x.done && x.tool != null && x.tool.equals(tool)) { s = x; break; }
                }
                if (s == null) {
                    s = new Step();
                    s.tool = tool;
                    s.started = System.currentTimeMillis();
                    r.steps.add(s);
                }
                String prev = preview(d);
                if (s.preview == null || s.preview.isEmpty()) s.preview = prev;
                else if (!prev.isEmpty() && !prev.equals(s.preview)) s.output = prev;
                s.done = true;
                s.failed = name.equals("tool.failed");
                s.ended = System.currentTimeMillis();
                break;
            }
            case "assistant.commentary":
                if (!d.optBoolean("already_streamed", false)) {
                    String t = Json.str(d, "text");
                    if (t.length() > 0) {
                        Step s = new Step();
                        s.preview = t;
                        s.done = true;
                        s.started = s.ended = System.currentTimeMillis();
                        r.steps.add(s);
                    }
                }
                break;
            case "approval.request":
                r.approval = d;
                break;
            case "run.failed":
            case "error":
                r.error = Json.message(d);
                if (r.error.isEmpty()) r.error = "The turn failed";
                break;
            case "run.cancelled":
                r.error = "Stopped";
                break;
            default:
                break;
        }
        changed(r, false);
    }

    static Step thought(String text) {
        Step s = new Step();
        s.thinking = true;
        s.preview = text.trim();
        s.done = true;
        s.started = s.ended = System.currentTimeMillis();
        return s;
    }

    private static String preview(JSONObject d) {
        String p = Json.str(d, "preview");
        if (p.length() > 0) return p;
        JSONObject args = d.optJSONObject("args");
        if (args != null) {
            java.util.Iterator<String> it = args.keys();
            while (it.hasNext()) {
                Object v = args.opt(it.next());
                if (v instanceof String && ((String) v).length() > 0) return (String) v;
            }
        }
        return "";
    }

    private static void finish(Run r, String error) {
        if (r.done) return;
        r.done = true;
        r.ended = System.currentTimeMillis();
        r.approval = null;
        if (error != null && r.error == null) r.error = error;
        if (!r.key().equals(sOpen)) markUnread(r.key());
        Background.refresh();
        changed(r, true);
    }

    // ------------------------------------------------------------------ telling the screens, coalesced

    private static void changed(final Run r, boolean now) {
        final String k = r.key();
        if (now) { sPending.remove(k); notify(r); return; }
        if (!sPending.add(k)) return;
        sMain.postDelayed(() -> { if (sPending.remove(k)) notify(r); }, 80);
    }

    private static void notify(Run r) {
        List<Listener> ls = sListeners.get(r.key());
        if (ls != null) for (Listener l : new ArrayList<>(ls)) l.runChanged(r);
        for (Listener l : new ArrayList<>(sGlobal)) l.runChanged(r);
    }
}
