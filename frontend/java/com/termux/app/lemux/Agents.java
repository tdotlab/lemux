package com.termux.app.lemux;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Hermes profiles as agents. The default profile is Hermes itself; every other profile is a
 *  directory under ~/.hermes/profiles. Their look (shape, colour) lives in the app's prefs. */
final class Agents {

    private Agents() {}

    static final String DEFAULT = "default";

    static final class Agent {
        final String id;
        String name;
        String shape;
        int color;
        Agent(String id, String name, String shape, int color) {
            this.id = id; this.name = name; this.shape = shape; this.color = color;
        }
        boolean isDefault() { return DEFAULT.equals(id); }
        /** What `hermes` needs to talk to this profile. */
        String cli() { return isDefault() ? "hermes" : "hermes -p " + Lemux.q(id); }
    }

    private static SharedPreferences prefs(Context c) { return c.getSharedPreferences("lemux", Context.MODE_PRIVATE); }

    private static JSONObject meta(Context c) {
        try { return new JSONObject(prefs(c).getString("agents", "{}")); } catch (Exception e) { return new JSONObject(); }
    }

    static List<Agent> list(Context c) {
        JSONObject meta = meta(c);
        List<Agent> out = new ArrayList<>();
        out.add(from(DEFAULT, meta.optJSONObject(DEFAULT)));
        File[] dirs = new File(Lemux.hermesHome(null), "profiles").listFiles();
        if (dirs != null) {
            Arrays.sort(dirs, (x, y) -> Long.compare(x.lastModified(), y.lastModified()));
            for (File d : dirs) {
                if (!d.isDirectory() || d.getName().startsWith(".")) continue;
                out.add(from(d.getName(), meta.optJSONObject(d.getName())));
            }
        }
        return out;
    }

    static Agent get(Context c, String id) {
        if (id == null) id = DEFAULT;
        return from(id, meta(c).optJSONObject(id));
    }

    private static Agent from(String id, JSONObject m) {
        int n = Math.abs(id.hashCode());
        String name = DEFAULT.equals(id) ? "Hermes" : titleCase(id);
        String shape = DEFAULT.equals(id) ? "blob" : Shapes.BOTS[n % Shapes.BOTS.length];
        int color = DEFAULT.equals(id) ? Ui.COLOURS[0] : Ui.COLOURS[1 + n % (Ui.COLOURS.length - 1)];
        if (m != null) {
            name = m.optString("name", name);
            shape = m.optString("shape", shape);
            color = m.optInt("color", color);
        }
        return new Agent(id, name, shape, color);
    }

    static void save(Context c, Agent agent) {
        JSONObject meta = meta(c);
        JSONObject m = new JSONObject();
        Json.put(m, "name", agent.name);
        Json.put(m, "shape", agent.shape);
        Json.put(m, "color", agent.color);
        Json.put(meta, agent.id, m);
        prefs(c).edit().putString("agents", meta.toString()).apply();
    }

    private static void forget(Context c, String id) {
        JSONObject meta = meta(c);
        meta.remove(id);
        prefs(c).edit().putString("agents", meta.toString()).remove("main:" + id).apply();
    }

    static String titleCase(String id) {
        String s = id.replace('-', ' ').replace('_', ' ').trim();
        if (s.isEmpty()) return id;
        return s.substring(0, 1).toUpperCase(Locale.US) + s.substring(1);
    }

    /** A profile id from a display name: [a-z0-9_-], not taken. */
    static String newId(Context c, String name) {
        String base = name.toLowerCase(Locale.US).replaceAll("[^a-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
        if (base.isEmpty() || base.equals(DEFAULT)) base = "agent";
        if (base.length() > 40) base = base.substring(0, 40);
        Set<String> taken = new HashSet<>();
        for (Agent x : list(c)) taken.add(x.id);
        String id = base;
        for (int i = 2; taken.contains(id) || new File(Lemux.hermesHome(null), "profiles/" + id).exists(); i++) id = base + "-" + i;
        return id;
    }

    // ------------------------------------------------------------------ files

    static File home(String id) { return Lemux.hermesHome(id); }
    static File soul(String id) { return new File(home(id), "SOUL.md"); }
    static File memory(String id) { return new File(home(id), "memories/MEMORY.md"); }
    static File user(String id) { return new File(home(id), "memories/USER.md"); }
    static File config(String id) { return new File(home(id), "config.yaml"); }
    static File env(String id) { return new File(home(id), ".env"); }
    static File jobs(String id) { return new File(home(id), "cron/jobs.json"); }
    static File skills(String id) { return new File(home(id), "skills"); }

    /** Memory files hold entries separated by a line with §. */
    static int entries(File f) {
        String t = Lemux.readText(f);
        if (t == null || t.trim().isEmpty()) return 0;
        if (t.contains("§")) {
            int n = 0;
            for (String part : t.split("§")) if (!part.trim().isEmpty()) n++;
            return n;
        }
        int n = 0;
        for (String line : t.split("\n")) if (!line.trim().isEmpty() && !line.trim().startsWith("#")) n++;
        return n;
    }

    static int skillCount(String id) {
        return countSkills(skills(id), 0);
    }

    private static int countSkills(File dir, int depth) {
        File[] kids = dir.listFiles();
        if (kids == null || depth > 3) return 0;
        int n = 0;
        for (File k : kids) {
            if (!k.isDirectory() || k.getName().startsWith(".")) continue;
            if (new File(k, "SKILL.md").isFile()) n++;
            else n += countSkills(k, depth + 1);
        }
        return n;
    }

    static int routineCount(String id) {
        try {
            String t = Lemux.readText(jobs(id));
            if (t == null) return 0;
            JSONArray a = new JSONObject(t).optJSONArray("jobs");
            return a == null ? 0 : a.length();
        } catch (Exception e) { return 0; }
    }

    static boolean telegramLinked(String id) {
        String token = Lemux.readEnv(env(id)).get("TELEGRAM_BOT_TOKEN");
        return token != null && !token.isEmpty();
    }

    // ------------------------------------------------------------------ config.yaml

    /** A value under a top-level block, like model.default or approvals.mode. Plain scalars only. */
    static String config(String id, String block, String key) {
        String text = Lemux.readText(config(id));
        if (text == null) return null;
        String[] lines = text.split("\n");
        for (int i = 0; i < lines.length; i++) {
            String l = lines[i];
            if (!l.startsWith(block + ":")) continue;
            String rest = l.substring(block.length() + 1).trim();
            if (key == null) return rest.isEmpty() ? null : unquote(rest);
            if (!rest.isEmpty() && !rest.startsWith("#")) {
                // model: some-model  (a plain string stands for model.default)
                return "default".equals(key) && !rest.startsWith("{") ? unquote(rest) : null;
            }
            for (int j = i + 1; j < lines.length; j++) {
                String m = lines[j];
                if (m.trim().isEmpty() || m.trim().startsWith("#")) continue;
                if (!m.startsWith(" ") && !m.startsWith("\t")) break;
                String t = m.trim();
                if (t.startsWith(key + ":")) {
                    String v = t.substring(key.length() + 1).trim();
                    return v.isEmpty() ? null : unquote(v);
                }
            }
            return null;
        }
        return null;
    }

    private static String unquote(String v) {
        int hash = v.indexOf(" #");
        if (hash > 0) v = v.substring(0, hash).trim();
        if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'")))
            v = v.substring(1, v.length() - 1);
        return v.isEmpty() || v.equals("null") || v.equals("~") ? null : v;
    }

    static String model(String id) { return config(id, "model", "default"); }
    static String provider(String id) { return config(id, "model", "provider"); }

    static String approvals(String id) {
        String m = config(id, "approvals", "mode");
        return m == null ? "manual" : m;
    }

    static String approvalsLabel(String mode) {
        if ("smart".equals(mode)) return "Smart";
        if ("off".equals(mode)) return "Never ask";
        return "Ask first";
    }

    // ------------------------------------------------------------------ providers

    static final class Provider {
        final String id, label, hint, env;
        final String[] models;
        Provider(String id, String label, String hint, String env, String... models) {
            this.id = id; this.label = label; this.hint = hint; this.env = env; this.models = models;
        }
        /** Sign in with an account (OAuth) rather than paste a key. */
        boolean signIn() { return env == null && !"custom".equals(id); }
    }

    static final Provider[] PROVIDERS = {
        new Provider("openai-codex", "ChatGPT subscription", "Sign in with OpenAI. No API key.", null),
        new Provider("nous", "Nous Portal", "Hermes models, sign in with Nous", null),
        new Provider("openrouter", "OpenRouter", "Paste a key, pick any model", "OPENROUTER_API_KEY",
            "anthropic/claude-sonnet-5.5", "anthropic/claude-opus-5.5", "openai/gpt-6.2-sol",
            "google/gemini-3.8-flash", "deepseek/deepseek-v4.1-flash"),
        new Provider("anthropic", "Anthropic", "Paste an API key", "ANTHROPIC_API_KEY",
            "claude-sonnet-5-5", "claude-opus-5-5", "claude-haiku-5-5", "claude-fable-5-2"),
        new Provider("openai-api", "OpenAI", "Paste an API key", "OPENAI_API_KEY",
            "gpt-6.2-sol", "gpt-6-luna", "gpt-5.4-mini"),
        new Provider("gemini", "Gemini", "Paste an API key", "GEMINI_API_KEY",
            "gemini-3.1-pro-preview", "gemini-3.8-flash"),
        new Provider("custom", "Another endpoint", "Any OpenAI-compatible URL", null),
    };

    static Provider findProvider(String id) {
        for (Provider p : PROVIDERS) if (p.id.equals(id)) return p;
        return null;
    }

    static String providerLabel(String id) {
        if (id == null) return "Not set";
        Provider p = findProvider(id);
        return p == null ? id : p.label;
    }

    /** Hermes can think: a provider key, a sign-in, or the user said so after the terminal. */
    static boolean configured(Context c) {
        if (prefs(c).getBoolean("configured", false)) return true;
        Map<String, String> env = Lemux.readEnv(Lemux.envFile());
        for (Provider p : PROVIDERS) {
            if (p.env == null) continue;
            String v = env.get(p.env);
            if (v != null && !v.isEmpty()) return true;
        }
        return new File(Lemux.hermesHome(null), "auth.json").isFile();
    }

    static void setConfigured(Context c) { prefs(c).edit().putBoolean("configured", true).apply(); }

    // ------------------------------------------------------------------ home agent

    static String homeAgent(Context c) {
        String id = prefs(c).getString("homeAgent", DEFAULT);
        if (id == null || id.isEmpty() || DEFAULT.equals(id)) return DEFAULT;
        return home(id).isDirectory() ? id : DEFAULT;
    }

    static void setHomeAgent(Context c, String id) {
        prefs(c).edit().putString("homeAgent", id == null || id.isEmpty() ? DEFAULT : id).apply();
    }

    // ------------------------------------------------------------------ main chat

    static String mainChat(Context c, String id) {
        return prefs(c).getString("main:" + id, "lemux-main");
    }

    static void setMainChat(Context c, String id, String session) {
        prefs(c).edit().putString("main:" + id, session).apply();
    }

    // ------------------------------------------------------------------ create and delete

    /** Runs on a worker thread. Returns null, or what went wrong. */
    static String create(Context c, Agent agent, String purpose) {
        String desc = purpose == null || purpose.trim().isEmpty() ? agent.name : purpose.trim();
        if (desc.length() > 200) desc = desc.substring(0, 200);
        final StringBuilder log = new StringBuilder();
        int code = Lemux.run(c, "hermes profile create " + Lemux.q(agent.id) + " --clone --no-alias --description "
            + Lemux.q(desc), s -> { synchronized (log) { log.append(s).append('\n'); } }, 120_000);
        if (code != 0 || !home(agent.id).isDirectory()) {
            String l = log.toString().trim();
            return l.isEmpty() ? "hermes profile create failed (" + code + ")" : last(l, 4);
        }
        StringBuilder soul = new StringBuilder("You are ").append(agent.name).append('.');
        if (purpose != null && !purpose.trim().isEmpty()) soul.append(' ').append(purpose.trim());
        soul.append('\n');
        Lemux.writeText(soul(agent.id), soul.toString());
        memory(agent.id).getParentFile().mkdirs();
        Lemux.writeText(memory(agent.id), "");
        String user = Lemux.readText(user(DEFAULT));
        Lemux.writeText(user(agent.id), user == null ? "" : user);
        Lemux.settleTelemetry(config(agent.id), Lemux.telemetryEnabled(config(DEFAULT)), false);
        Lemux.ensureProfileApiKey(agent.id);
        save(c, agent);
        return null;
    }

    static String delete(Context c, String id) {
        if (DEFAULT.equals(id)) return "Hermes stays.";
        final StringBuilder log = new StringBuilder();
        int code = Lemux.run(c, "hermes profile delete " + Lemux.q(id) + " -y",
            s -> { synchronized (log) { log.append(s).append('\n'); } }, 60_000);
        if (code != 0 && home(id).exists()) return last(log.toString().trim(), 4);
        if (id.equals(homeAgent(c))) setHomeAgent(c, DEFAULT);
        forget(c, id);
        return null;
    }

    static String last(String text, int lines) {
        String[] l = text.split("\n");
        StringBuilder sb = new StringBuilder();
        for (int i = Math.max(0, l.length - lines); i < l.length; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(Lemux.strip(l[i]));
        }
        return sb.toString();
    }
}
