package com.termux.app.lemux;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How long a model thinks before it answers. The level belongs to a chat and goes to Hermes with
 * every message; a chat that never picked one sends nothing and gets the agent's own setting
 * (agent.reasoning_effort in its config.yaml, medium when that is empty).
 */
final class Reasoning {

    private Reasoning() {}

    static final class Level {
        final String id, name, hint;
        final int bars;
        Level(String id, String name, String hint, int bars) { this.id = id; this.name = name; this.hint = hint; this.bars = bars; }
    }

    /** Hermes's own levels, in order. */
    static final Level[] LEVELS = {
        new Level("none", "Off", "Answers right away", 0),
        new Level("minimal", "Minimal", "Barely a pause", 1),
        new Level("low", "Low", "Quick questions", 1),
        new Level("medium", "Medium", "Everyday work", 2),
        new Level("high", "High", "Harder problems", 3),
        new Level("xhigh", "Extra high", "Long, careful work", 4),
        new Level("max", "Max", "Slow and thorough", 4),
        new Level("ultra", "Ultra", "The slowest of all", 4),
    };

    static Level level(String id) {
        if (id != null) for (Level l : LEVELS) if (l.id.equalsIgnoreCase(id.trim())) return l;
        return null;
    }

    // ------------------------------------------------------------------ the choice

    private static String key(String agentId, String session) { return "level:" + agentId + "/" + session; }

    /** The level picked for a chat, or null. */
    static String picked(LemuxActivity a, String agentId, String session) {
        return session == null ? null : a.mPrefs.getString(key(agentId, session), null);
    }

    static void pick(LemuxActivity a, String agentId, String session, String level) {
        if (session == null) return;
        if (level == null) a.mPrefs.edit().remove(key(agentId, session)).apply();
        else a.mPrefs.edit().putString(key(agentId, session), level).apply();
    }

    /** What an agent does when a chat picked nothing. */
    static Level standard(String agentId) {
        String v = Agents.config(agentId, "agent", "reasoning_effort");
        if ("false".equalsIgnoreCase(v)) v = "none"; // YAML reads a bare "off" or "no" as false
        Level l = level(v);
        return l == null ? level("medium") : l;
    }

    /** The model_options field of a chat message, or null to leave it to the agent. */
    static JSONObject options(String level) {
        Level l = level(level);
        if (l == null) return null;
        JSONObject r = l.id.equals("none") ? Json.obj("enabled", false) : Json.obj("enabled", true);
        if (!l.id.equals("none")) Json.put(r, "effort", l.id);
        return Json.obj("reasoning", r);
    }

    static boolean alwaysShown(LemuxActivity a) { return a.mPrefs.getBoolean("showThinking", false); }
    static void alwaysShow(LemuxActivity a, boolean on) { a.mPrefs.edit().putBoolean("showThinking", on).apply(); }

    // ------------------------------------------------------------------ what the model can do

    static final class Can {
        final boolean think, stop;
        Can(boolean think, boolean stop) { this.think = think; this.stop = stop; }
    }

    private static final Can ANY = new Can(true, true);
    private static final Map<String, Can> CAN = new ConcurrentHashMap<>();
    private static final Map<String, Long> ASKED = new ConcurrentHashMap<>();

    private static String model(String provider, String model) { return provider + "\n" + model; }

    /** What Hermes says a model can do; everything, while it hasn't said. */
    static Can can(String provider, String model) {
        Can c = model == null ? null : CAN.get(model(provider, model));
        return c == null ? ANY : c;
    }

    /** Asks Hermes about an agent's models, at most every ten minutes. */
    static void learn(final LemuxActivity a, final String agentId, final Runnable done) {
        Long at = ASKED.get(agentId);
        long now = android.os.SystemClock.elapsedRealtime();
        if (at != null && now - at < 600_000 || !Gateway.get().ready()) return;
        ASKED.put(agentId, now);
        a.work(() -> {
            try { learn(Hermes.modelOptions(agentId)); a.ui(done); }
            catch (Exception e) { ASKED.remove(agentId); }
        });
    }

    static void learn(JSONObject options) {
        JSONArray ps = options == null ? null : options.optJSONArray("providers");
        for (int i = 0; ps != null && i < ps.length(); i++) {
            JSONObject p = ps.optJSONObject(i);
            JSONObject caps = p == null ? null : p.optJSONObject("capabilities");
            if (caps == null) continue;
            java.util.Iterator<String> it = caps.keys();
            while (it.hasNext()) {
                String m = it.next();
                JSONObject c = caps.optJSONObject(m);
                if (c != null) CAN.put(model(Json.str(p, "slug"), m),
                    new Can(c.optBoolean("reasoning", true), c.optBoolean("can_disable_reasoning", true)));
            }
        }
    }

    // ------------------------------------------------------------------ the four bars

    static final class Bars extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mBar = new RectF();
        private int mOn;

        Bars(Context c) { super(c); }

        void set(int on) { mOn = on; invalidate(); }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), gap = w / 9f, bw = (w - 3 * gap) / 4;
            for (int i = 0; i < 4; i++) {
                float top = h * (0.66f - 0.22f * i), left = i * (bw + gap);
                mBar.set(left, top, left + bw, h);
                mPaint.setColor(i < mOn ? Ui.TEXT : Ui.DASH);
                c.drawRoundRect(mBar, bw / 2.5f, bw / 2.5f, mPaint);
            }
        }
    }
}
