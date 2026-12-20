package com.termux.app.lemux;

import android.content.Context;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayDeque;
import java.util.Deque;

/** Hermes's own headless backend, `hermes serve`: the REST + JSON-RPC server that Hermes Desktop
 *  drives. Lemux uses it for everything `hermes setup` and `hermes model` do in a terminal
 *  (OAuth sign-ins, key checks, the model catalog, writing config), so setup is native screens
 *  on top of Hermes's own code instead of a copy of it.
 *
 *  It is started on demand on 127.0.0.1:8653 with a session token only this app knows, and
 *  every call blocks: run them off the main thread. */
final class Backend {

    static final int PORT = 8653;
    private static final String HEADER = "X-Hermes-Session-Token";
    private static final long START_TIMEOUT_MS = 180_000;

    private static final Object LOCK = new Object();
    private static Process sProcess;
    private static final Deque<String> sLog = new ArrayDeque<>();

    private Backend() {}

    static String base() { return "http://" + Lemux.HOST + ":" + PORT; }

    static File tokenFile() { return new File(Lemux.hermesHome(null), "lemux-backend.token"); }

    /** The token, made once and kept owner-only next to Hermes's own secrets. */
    static String token() {
        File f = tokenFile();
        String t = Lemux.readText(f);
        if (t != null && t.trim().length() >= 32) return t.trim();
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format("%02x", x & 0xff));
        t = sb.toString();
        f.getParentFile().mkdirs();
        Lemux.writeText(f, t + "\n");
        f.setReadable(false, false);
        f.setReadable(true, true);
        f.setWritable(false, false);
        f.setWritable(true, true);
        return t;
    }

    /** /api/status answers without auth; a 2xx means some serve is up on our port. */
    static boolean up() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(base() + "/api/status").openConnection();
            c.setConnectTimeout(1500);
            c.setReadTimeout(3000);
            int code = c.getResponseCode();
            c.disconnect();
            return code < 300;
        } catch (Exception e) {
            return false;
        }
    }

    /** Up and accepting our token (a serve someone else started would refuse it). */
    static boolean ours() {
        try {
            call("GET", "/api/model/info", null, null, 5000);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Starts `hermes serve` if it isn't answering, and waits until it is. Throws with the last
     *  lines it printed if it dies or takes too long. */
    static void ensure(Context ctx) throws Exception {
        synchronized (LOCK) {
            if (up() && ours()) return;
            if (!Lemux.installed()) throw new Exception("Hermes isn't installed yet");
            if (sProcess != null && alive(sProcess)) {
                // Started earlier and still booting: wait for it below.
            } else {
                start(ctx);
            }
            long deadline = System.currentTimeMillis() + START_TIMEOUT_MS;
            while (System.currentTimeMillis() < deadline) {
                if (up()) {
                    if (ours()) return;
                    throw new Exception("Another Hermes backend holds port " + PORT);
                }
                if (sProcess == null || !alive(sProcess)) throw new Exception("Hermes's backend stopped: " + tail(4));
                Thread.sleep(400);
            }
            throw new Exception("Hermes's backend took too long to start: " + tail(3));
        }
    }

    private static void start(Context ctx) throws Exception {
        String bash = Lemux.prefix() + "/bin/bash";
        if (!new File(bash).canExecute()) bash = Lemux.prefix() + "/bin/sh";
        ProcessBuilder pb = new ProcessBuilder(bash, "-c",
            "exec " + Lemux.q(Lemux.hermesBin()) + " serve --host 127.0.0.1 --port " + PORT + " </dev/null");
        pb.directory(new File(Lemux.home()));
        pb.redirectErrorStream(true);
        pb.environment().clear();
        pb.environment().putAll(Lemux.environment(ctx));
        token();
        pb.environment().put("HERMES_DASHBOARD_SESSION_TOKEN", "file:" + tokenFile().getAbsolutePath());
        synchronized (sLog) { sLog.clear(); }
        final Process p = pb.start();
        sProcess = p;
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String s;
                while ((s = r.readLine()) != null) {
                    s = Lemux.strip(s).trim();
                    if (s.isEmpty()) continue;
                    synchronized (sLog) {
                        sLog.addLast(s);
                        while (sLog.size() > 40) sLog.removeFirst();
                    }
                }
            } catch (Exception ignored) {}
        }, "lemux-backend-out");
        reader.setDaemon(true);
        reader.start();
    }

    private static boolean alive(Process p) {
        try { p.exitValue(); return false; } catch (IllegalThreadStateException running) { return true; }
    }

    static String tail(int n) {
        synchronized (sLog) {
            if (sLog.isEmpty()) return "no output";
            StringBuilder sb = new StringBuilder();
            int skip = Math.max(0, sLog.size() - n), i = 0;
            for (String s : sLog) if (i++ >= skip) sb.append(sb.length() == 0 ? "" : " / ").append(s);
            return sb.toString();
        }
    }

    /** Stops the serve this app started, if any. */
    static void stop() {
        synchronized (LOCK) {
            if (sProcess != null) sProcess.destroy();
            sProcess = null;
        }
    }

    // ------------------------------------------------------------------ calls

    /** One JSON call; profile scopes it to a Hermes profile (null or "default" is ~/.hermes). */
    static JSONObject call(String method, String path, String profile, JSONObject body, int readTimeoutMs) throws Exception {
        String url = base() + path;
        if (profile != null && !profile.equals(Agents.DEFAULT)) {
            url += (path.contains("?") ? "&" : "?") + "profile=" + Hermes.enc(profile);
        }
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(3000);
        c.setReadTimeout(readTimeoutMs);
        c.setUseCaches(false);
        c.setRequestProperty(HEADER, token());
        c.setRequestProperty("Accept", "application/json");
        try {
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) throw new Hermes.Error(code, "", message(code, text));
            if (text.trim().startsWith("[")) return Json.obj("items", new org.json.JSONArray(text));
            return text.trim().isEmpty() ? new JSONObject() : new JSONObject(text);
        } finally {
            c.disconnect();
        }
    }

    static JSONObject get(String path, String profile) throws Exception { return call("GET", path, profile, null, 30_000); }

    static JSONObject post(String path, String profile, JSONObject body) throws Exception {
        return call("POST", path, profile, body == null ? new JSONObject() : body, 60_000);
    }

    /** FastAPI says {"detail": "..."} or {"detail": [{"msg": ...}]}; others say message/error. */
    static String message(int code, String text) {
        try {
            JSONObject o = new JSONObject(text);
            Object d = o.opt("detail");
            if (d instanceof String) return (String) d;
            if (d instanceof org.json.JSONArray && ((org.json.JSONArray) d).length() > 0) {
                JSONObject first = ((org.json.JSONArray) d).optJSONObject(0);
                if (first != null) return first.optString("msg", text);
            }
            if (d instanceof JSONObject) return ((JSONObject) d).optString("message", d.toString());
            Object e = o.opt("error");
            if (e instanceof String) return (String) e;
            if (e instanceof JSONObject) return ((JSONObject) e).optString("message", e.toString());
            String m = o.optString("message");
            if (!m.isEmpty()) return m;
        } catch (Exception ignored) {}
        return text == null || text.trim().isEmpty() ? "HTTP " + code : text.trim();
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        try (InputStream s = in) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = s.read(buf)) > 0) b.write(buf, 0, n);
            return b.toString("UTF-8");
        }
    }
}
