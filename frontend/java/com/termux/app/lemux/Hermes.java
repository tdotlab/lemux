package com.termux.app.lemux;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

/** Hermes's local API server: JSON calls and the session chat stream. Every call blocks, so
 *  run them off the main thread. A named profile is reached through /p/<profile>/. */
final class Hermes {

    static final class Error extends Exception {
        final int status;
        final String code;
        Error(int status, String code, String message) {
            super(message);
            this.status = status;
            this.code = code;
        }
    }

    private static String base(String profile) {
        String b = "http://" + Lemux.HOST + ":" + Lemux.PORT;
        return profile == null || profile.equals("default") ? b : b + "/p/" + enc(profile);
    }

    static String enc(String s) {
        try { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); } catch (Exception e) { return s; }
    }

    private static HttpURLConnection open(String profile, String method, String path, int readTimeoutMs) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(base(profile) + path).openConnection();
        c.setRequestMethod(method);
        c.setConnectTimeout(3000);
        c.setReadTimeout(readTimeoutMs);
        c.setUseCaches(false);
        String key = Lemux.apiKey(profile);
        if (key != null) c.setRequestProperty("Authorization", "Bearer " + key);
        c.setRequestProperty("Accept", "application/json");
        return c;
    }

    /** One JSON call. A non-2xx answer throws with the server's message. */
    static JSONObject call(String profile, String method, String path, JSONObject body) throws Exception {
        HttpURLConnection c = open(profile, method, path, 30000);
        try {
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
            }
            int code = c.getResponseCode();
            String text = read(code >= 400 ? c.getErrorStream() : c.getInputStream());
            if (code >= 400) throw error(code, text);
            return text.isEmpty() ? new JSONObject() : new JSONObject(text);
        } finally {
            c.disconnect();
        }
    }

    static JSONObject get(String profile, String path) throws Exception { return call(profile, "GET", path, null); }

    private static Error error(int code, String text) {
        String msg = text, err = "";
        try {
            JSONObject o = new JSONObject(text);
            JSONObject e = o.optJSONObject("error");
            if (e != null) { msg = e.optString("message", text); err = e.optString("code"); }
            else if (o.opt("error") instanceof String) msg = o.optString("error");
            else msg = o.optString("message", o.optString("detail", text));
        } catch (Exception ignored) {}
        if (msg == null || msg.isEmpty()) msg = "HTTP " + code;
        return new Error(code, err, msg);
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

    /** True when the API server answers and accepts our key. */
    static boolean healthy() {
        try {
            HttpURLConnection c = open(null, "GET", "/health", 2500);
            int code = c.getResponseCode();
            c.disconnect();
            if (code >= 300) return false;
            get(null, "/api/sessions?limit=1");
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** A port that answers at all, key or not. */
    static boolean listening() {
        try {
            HttpURLConnection c = open(null, "GET", "/health", 2000);
            c.getResponseCode();
            c.disconnect();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ models

    static JSONObject modelOptions(String profile) throws Exception {
        return get(profile, "/api/model/options?include_unconfigured=false");
    }

    // ------------------------------------------------------------------ skills

    static JSONArray skills(String profile) throws Exception {
        JSONArray a = get(profile, "/v1/skills").optJSONArray("data");
        return a == null ? new JSONArray() : a;
    }

    // ------------------------------------------------------------------ routines (cron jobs)

    static JSONArray jobs(String profile) throws Exception {
        JSONArray a = get(profile, "/api/jobs?include_disabled=true").optJSONArray("jobs");
        return a == null ? new JSONArray() : a;
    }

    static JSONObject createJob(String profile, String name, String schedule, String prompt, String deliver) throws Exception {
        JSONObject b = Json.obj("name", name).put("schedule", schedule).put("prompt", prompt)
            .put("deliver", deliver == null || deliver.isEmpty() ? "local" : deliver);
        return call(profile, "POST", "/api/jobs", b).optJSONObject("job");
    }

    static JSONObject updateJob(String profile, String id, JSONObject fields) throws Exception {
        return call(profile, "PATCH", "/api/jobs/" + enc(id), fields).optJSONObject("job");
    }

    /** action is pause, resume or run. */
    static void jobAction(String profile, String id, String action) throws Exception {
        call(profile, "POST", "/api/jobs/" + enc(id) + "/" + action, new JSONObject());
    }

    static void deleteJob(String profile, String id) throws Exception {
        call(profile, "DELETE", "/api/jobs/" + enc(id), null);
    }

    // ------------------------------------------------------------------ sessions

    static JSONArray sessions(String profile, int limit) throws Exception {
        return get(profile, "/api/sessions?limit=" + limit).optJSONArray("data");
    }

    static JSONObject session(String profile, String id) throws Exception {
        return get(profile, "/api/sessions/" + enc(id)).optJSONObject("session");
    }

    static JSONObject createSession(String profile, String id, String title) throws Exception {
        JSONObject b = new JSONObject();
        if (id != null) b.put("id", id);
        if (title != null) b.put("title", title);
        return call(profile, "POST", "/api/sessions", b).optJSONObject("session");
    }

    static void patchSession(String profile, String id, JSONObject fields) throws Exception {
        call(profile, "PATCH", "/api/sessions/" + enc(id), fields);
    }

    static void deleteSession(String profile, String id) throws Exception {
        call(profile, "DELETE", "/api/sessions/" + enc(id), null);
    }

    static JSONArray messages(String profile, String id, int limit) throws Exception {
        return get(profile, "/api/sessions/" + enc(id) + "/messages?order=latest&tool_preview_chars=600&limit=" + limit).optJSONArray("data");
    }

    static JSONObject forkSession(String profile, String id, String title) throws Exception {
        JSONObject body = title == null || title.isEmpty() ? new JSONObject() : Json.obj("title", title);
        return call(profile, "POST", "/api/sessions/" + enc(id) + "/fork", body).optJSONObject("session");
    }

    static void lockSessionModel(String profile, String id, String provider, String model) throws Exception {
        JSONObject body = Json.obj("provider", provider).put("model", model);
        call(profile, "POST", "/api/sessions/" + enc(id) + "/model", body);
    }

    static void steer(String profile, String runId, String text) throws Exception {
        call(profile, "POST", "/v1/runs/" + enc(runId) + "/steer", Json.obj("text", text));
    }

    static void approve(String profile, String runId, String choice) throws Exception {
        call(profile, "POST", "/v1/runs/" + enc(runId) + "/approval", Json.obj("choice", choice));
    }

    static void stop(String profile, String runId) throws Exception {
        call(profile, "POST", "/v1/runs/" + enc(runId) + "/stop", new JSONObject());
    }

    // ------------------------------------------------------------------ stream

    interface Events {
        void event(String name, JSONObject data);
        void closed(String error);
    }

    /** A running chat turn. cancel() drops the connection, which Hermes takes as an interrupt. */
    static final class Stream {
        private volatile HttpURLConnection mConn;
        private volatile boolean mCancelled;
        void cancel() {
            mCancelled = true;
            HttpURLConnection c = mConn;
            if (c != null) try { c.disconnect(); } catch (Exception ignored) {}
        }
    }

    /** POST /api/sessions/{id}/chat/stream on its own thread; events arrive on that thread. */
    static Stream chat(final String profile, final String sessionId, final Object message, final JSONObject modelOptions, final Events out) {
        final Stream s = new Stream();
        new Thread(() -> {
            String err = null;
            try {
                HttpURLConnection c = open(profile, "POST", "/api/sessions/" + enc(sessionId) + "/chat/stream", 0);
                s.mConn = c;
                c.setDoOutput(true);
                c.setChunkedStreamingMode(0);
                c.setRequestProperty("Content-Type", "application/json");
                c.setRequestProperty("Accept", "text/event-stream");
                JSONObject body = new JSONObject();
                body.put("message", message);
                if (modelOptions != null) body.put("model_options", modelOptions);
                try (OutputStream o = c.getOutputStream()) { o.write(body.toString().getBytes(StandardCharsets.UTF_8)); }
                int code = c.getResponseCode();
                if (code >= 400) throw error(code, read(c.getErrorStream()));
                try (BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.UTF_8))) {
                    String line, event = "message";
                    StringBuilder data = new StringBuilder();
                    while ((line = r.readLine()) != null) {
                        if (line.isEmpty()) {
                            if (data.length() > 0) {
                                JSONObject d;
                                try { d = new JSONObject(data.toString()); } catch (Exception e) { d = Json.obj("text", data.toString()); }
                                out.event(event, d);
                                if (event.equals("done")) break;
                            }
                            event = "message";
                            data.setLength(0);
                        } else if (line.startsWith(":")) {
                            // keepalive
                        } else if (line.startsWith("event:")) {
                            event = line.substring(6).trim();
                        } else if (line.startsWith("data:")) {
                            if (data.length() > 0) data.append('\n');
                            data.append(line.substring(5).startsWith(" ") ? line.substring(6) : line.substring(5));
                        }
                    }
                }
            } catch (Exception e) {
                if (!s.mCancelled) err = e.getMessage() == null ? e.toString() : e.getMessage();
            } finally {
                HttpURLConnection c = s.mConn;
                if (c != null) c.disconnect();
            }
            out.closed(err);
        }, "lemux-stream").start();
        return s;
    }
}
