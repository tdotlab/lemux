package com.termux.app.lemux;

import android.widget.EditText;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Every agent's chats as Hermes lists them, kept so the drawer opens full, and what can be done to one. */
final class Chats {

    private Chats() {}

    private static final Map<String, List<JSONObject>> CACHE = new HashMap<>();

    /** The last list read for an agent, newest first. Main thread. */
    static List<JSONObject> of(String agentId) {
        List<JSONObject> l = CACHE.get(agentId);
        return l == null ? Collections.<JSONObject>emptyList() : l;
    }

    /** Reads an agent's chats again, then runs {@code done} on the main thread if that worked. */
    static void load(final LemuxActivity a, final String agentId, final Runnable done) {
        a.work(() -> {
            final List<JSONObject> out = new ArrayList<>();
            try {
                JSONArray arr = Hermes.sessions(agentId, 40);
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject s = arr.optJSONObject(i);
                    if (s == null || s.optBoolean("archived") || s.optBoolean("hidden")) continue;
                    if (!Json.str(s, "id").isEmpty()) out.add(s);
                }
            } catch (Exception e) { return; }
            Collections.sort(out, (x, y) -> Double.compare(active(y), active(x)));
            a.ui(() -> { CACHE.put(agentId, out); done.run(); });
        });
    }

    static double active(JSONObject s) {
        double t = s.optDouble("last_active", 0);
        if (Double.isNaN(t) || t <= 0) t = s.optDouble("started_at", 0);
        return Double.isNaN(t) ? 0 : t;
    }

    static String title(JSONObject s) {
        String t = Json.str(s, "title");
        if (t.isEmpty()) t = Json.str(s, "preview");
        if (t.isEmpty()) t = "New chat";
        return t.replace('\n', ' ');
    }

    static void rename(final LemuxActivity a, final String profile, final String id, String current, final Runnable done) {
        final EditText f = Sheets.field(a, "Title", false);
        f.setText(current);
        f.selectAll();
        Sheets.panel(a, "Rename chat", null, f, "Rename", () -> {
            final String t = f.getText().toString().trim();
            if (!t.isEmpty()) patch(a, profile, id, Json.obj("title", t), done);
        }, null, null).show();
    }

    static void patch(final LemuxActivity a, final String profile, final String id, final JSONObject fields, final Runnable done) {
        a.work(() -> {
            try { Hermes.patchSession(profile, id, fields); a.ui(done); }
            catch (Exception e) { a.ui(() -> a.toast(e.getMessage())); }
        });
    }

    static void delete(final LemuxActivity a, final String profile, final String id, final Runnable done) {
        Sheets.panel(a, "Delete this chat?", "It's removed from Hermes for good.", null, "Delete", () -> a.work(() -> {
            try {
                Hermes.deleteSession(profile, id);
                Runs.markRead(a, profile, id);
                a.ui(done);
            } catch (Hermes.Error e) {
                a.ui(() -> a.toast(e.status == 409 ? "It's still running. Stop it first." : e.getMessage()));
            } catch (Exception e) {
                a.ui(() -> a.toast(e.getMessage()));
            }
        }), null, null).show();
    }
}
