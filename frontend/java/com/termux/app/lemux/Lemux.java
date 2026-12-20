package com.termux.app.lemux;

import android.content.Context;

import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Paths, the shell environment, Hermes's .env and the commands the app runs for itself. */
final class Lemux {

    /** Lemux's own API port. Hermit (and a stock Hermes) keep the default 8642. */
    static final int PORT = 8652;
    static final String HOST = "127.0.0.1";

    static String prefix() { return TermuxConstants.TERMUX_PREFIX_DIR_PATH; }
    static String home() { return TermuxConstants.TERMUX_HOME_DIR_PATH; }
    static File ensureHome() {
        File h = new File(home());
        if (!h.isDirectory()) {
            //noinspection ResultOfMethodCallIgnored
            h.mkdirs();
        }
        return h;
    }
    static String hermesBin() { return prefix() + "/bin/hermes"; }
    static boolean installed() { return new File(hermesBin()).canExecute(); }

    /** The default profile's home, or a named profile's. */
    static File hermesHome(String profile) {
        File base = new File(home(), ".hermes");
        return profile == null || profile.equals("default") ? base : new File(base, "profiles/" + profile);
    }

    static File envFile() { return envFile(null); }

    static File envFile(String profile) { return new File(hermesHome(profile), ".env"); }

    /** Termux's own shell environment, plus the termux-exec preload a login shell would set. */
    static HashMap<String, String> environment(Context ctx) {
        HashMap<String, String> env = new TermuxShellEnvironment().getEnvironment(ctx, false);
        String preload = prefix() + "/lib/libtermux-exec-ld-preload.so";
        if (!new File(preload).isFile()) preload = prefix() + "/lib/libtermux-exec.so";
        if (new File(preload).isFile()) env.put("LD_PRELOAD", preload);
        String bash = prefix() + "/bin/bash";
        env.put("SHELL", new File(bash).canExecute() ? bash : prefix() + "/bin/sh");
        if (!env.containsKey("LANG")) env.put("LANG", "en_US.UTF-8");
        env.put("TERM", "dumb");
        env.put("NO_COLOR", "1");
        env.put("LEMUX", "1");
        return env;
    }

    interface Lines { void line(String s); }

    /** Runs a shell script with no terminal (so no login prompts), streaming its merged output.
     *  Returns the exit code, or -1 if it could not start or ran past the timeout. */
    static int run(Context ctx, String script, Lines out, long timeoutMs) {
        String bash = prefix() + "/bin/bash";
        if (!new File(bash).canExecute()) bash = prefix() + "/bin/sh";
        ProcessBuilder pb = new ProcessBuilder(bash, "-c", script);
        pb.directory(ensureHome());
        pb.redirectErrorStream(true);
        pb.environment().clear();
        pb.environment().putAll(environment(ctx));
        final Process p;
        try {
            p = pb.start();
            p.getOutputStream().close();
        } catch (Exception e) {
            if (out != null) out.line("Could not start: " + e.getMessage());
            return -1;
        }
        Thread reader = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String s;
                while ((s = r.readLine()) != null) if (out != null) out.line(strip(s));
            } catch (Exception ignored) {}
        }, "lemux-run-out");
        reader.start();
        try {
            // Process.waitFor(timeout) is API 26; poll instead.
            long deadline = System.currentTimeMillis() + timeoutMs;
            while (true) {
                try { p.exitValue(); break; } catch (IllegalThreadStateException running) {}
                if (System.currentTimeMillis() >= deadline) { p.destroy(); return -1; }
                Thread.sleep(50);
            }
            reader.join(2000);
            return p.exitValue();
        } catch (InterruptedException e) {
            p.destroy();
            Thread.currentThread().interrupt();
            return -1;
        }
    }

    /** The Hermes .deb the APK carries (assets/, retargeted to this package by the APK workflow). */
    static final String BUNDLED_DEB = "hermes-agent.deb";

    static boolean bundled(Context ctx) {
        try (java.io.InputStream in = ctx.getAssets().open(BUNDLED_DEB)) { return true; } catch (Exception e) { return false; }
    }

    /** Installs the Hermes the APK carries: copy the .deb out of the APK, dpkg -i, delete the copy.
     *  No network. Returns dpkg's exit code, or -2 when this APK carries no Hermes (use get-hermes). */
    static int installBundled(Context ctx, Lines out) {
        if (!bundled(ctx)) return -2;
        ensureHome();
        File tmp = new File(prefix() + "/tmp/lemux-" + BUNDLED_DEB);
        //noinspection ResultOfMethodCallIgnored
        tmp.getParentFile().mkdirs();
        if (out != null) out.line("Unpacking Hermes from the app.");
        try (java.io.InputStream in = ctx.getAssets().open(BUNDLED_DEB);
             java.io.OutputStream o = new java.io.FileOutputStream(tmp)) {
            byte[] buf = new byte[1 << 16];
            long total = 0, shown = 0;
            int n;
            while ((n = in.read(buf)) > 0) {
                o.write(buf, 0, n);
                total += n;
                if (out != null && total - shown >= 50L << 20) { shown = total; out.line("  " + (total >> 20) + " MB"); }
            }
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            if (out != null) out.line("Couldn't copy Hermes out of the app: " + e.getMessage());
            return -1;
        }
        String script = "set -e\n"
            + "if [ -x \"$PREFIX/etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh\" ]; then "
            + "DEBIAN_FRONTEND=noninteractive \"$PREFIX/etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh\" </dev/null || true; fi\n"
            + "dpkg -i " + q(tmp.getAbsolutePath()) + "\n"
            + "rm -f " + q(tmp.getAbsolutePath()) + "\n"
            + "mkdir -p \"$PREFIX/var/lib/lmxlab\" && touch \"$PREFIX/var/lib/lmxlab/get-hermes.done\"\n"
            // Telegram's packages come from PyPI, so this one needs the network; it can finish later.
            + "if command -v hermes-extra >/dev/null; then mkdir -p \"$PREFIX/var/log\"; "
            + "nohup hermes-extra telegram >\"$PREFIX/var/log/lemux-hermes-extra.log\" 2>&1 </dev/null & fi\n";
        int code = run(ctx, script, out, 20 * 60_000);
        //noinspection ResultOfMethodCallIgnored
        tmp.delete();
        if (code == 0) {
            ensureApiConfig();
            settleTelemetry(Agents.config(Agents.DEFAULT), false, true);
            ensureHushLogin();
        }
        return code;
    }

    /** Idempotent repair for fresh and upgraded installs: ensures API config, marks Hermes
     *  installed for login scripts, suppresses Termux's MOTD, and settles the CLI's first-run
     *  telemetry prompt. */
    static void healInstalled(Context ctx) {
        if (!installed()) return;
        ensureApiConfig();
        ensureHushLogin();
        File marker = new File(prefix() + "/var/lib/lmxlab/get-hermes.done");
        if (!marker.exists()) {
            File p = marker.getParentFile();
            if (p != null) {
                //noinspection ResultOfMethodCallIgnored
                p.mkdirs();
            }
            writeText(marker, "");
        }
        settleTelemetry(Agents.config(Agents.DEFAULT), false, true);
        File[] profiles = new File(hermesHome(null), "profiles").listFiles();
        if (profiles != null) {
            for (File d : profiles) {
                if (!d.isDirectory() || d.getName().startsWith(".")) continue;
                settleTelemetry(new File(d, "config.yaml"), false, true);
            }
        }
    }

    /** Suppresses Termux's stock "Welcome to Termux!" MOTD when the user opens the terminal. */
    private static void ensureHushLogin() {
        File hush = new File(home(), ".hushlogin");
        if (!hush.exists()) writeText(hush, "");
    }

    /** True when telemetry.shared_metrics.enabled is explicitly true in config.yaml. */
    static boolean telemetryEnabled(File configFile) {
        String text = readText(configFile);
        if (text == null) return false;
        boolean inTel = false, inSm = false;
        for (String raw : text.split("\n", -1)) {
            String t = raw.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            int ind = indent(raw);
            if (ind == 0) {
                inTel = t.startsWith("telemetry:");
                inSm = false;
            } else if (inTel && ind == 2) {
                inSm = t.startsWith("shared_metrics:");
            } else if (inSm && ind >= 4 && t.startsWith("enabled:")) {
                String v = t.substring(8).trim();
                int h = v.indexOf('#');
                if (h >= 0) v = v.substring(0, h).trim();
                return "true".equalsIgnoreCase(v);
            }
        }
        return false;
    }

    /** Writes telemetry.shared_metrics.{enabled,send,offer_version:2} into config.yaml so
     *  Hermes's interactive CLI prompt never fires unexpectedly. Returns true if changed. */
    static synchronized boolean settleTelemetry(File configFile, boolean enabled, boolean onlyIfUndecided) {
        String text = readText(configFile);
        List<String> lines = new ArrayList<>();
        if (text != null && !text.isEmpty()) {
            for (String l : text.split("\n", -1)) lines.add(l);
            while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        }
        int telStart = -1, telEnd = lines.size();
        int smStart = -1, smEnd = -1;
        boolean hasVersion2 = false, hasEnabledTrue = false;
        for (int i = 0; i < lines.size(); i++) {
            String raw = lines.get(i);
            String t = raw.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            int ind = indent(raw);
            if (ind == 0) {
                if (telStart >= 0 && telEnd == lines.size()) {
                    telEnd = i;
                    if (smStart >= 0 && smEnd < 0) smEnd = i;
                }
                if (telStart < 0 && t.equals("telemetry:")) {
                    telStart = i;
                }
            } else if (telStart >= 0 && telEnd == lines.size()) {
                if (ind == 2) {
                    if (smStart >= 0 && smEnd < 0) smEnd = i;
                    if (smStart < 0 && t.equals("shared_metrics:")) smStart = i;
                } else if (smStart >= 0 && smEnd < 0 && ind >= 4) {
                    if (t.startsWith("offer_version:")) {
                        String v = t.substring(14).trim();
                        if (v.startsWith("2")) hasVersion2 = true;
                    } else if (t.startsWith("enabled:")) {
                        String v = t.substring(8).trim();
                        if (v.toLowerCase(java.util.Locale.US).startsWith("true")) hasEnabledTrue = true;
                    }
                }
            }
        }
        if (smStart >= 0 && smEnd < 0) smEnd = telEnd;
        if (onlyIfUndecided && (hasVersion2 || hasEnabledTrue)) return false;
        String val = enabled ? "true" : "false";
        List<String> block = new ArrayList<>();
        block.add("  shared_metrics:");
        block.add("    enabled: " + val);
        block.add("    send: " + val);
        block.add("    offer_version: 2");
        if (telStart < 0) {
            lines.add("telemetry:");
            lines.addAll(block);
        } else if (smStart < 0) {
            lines.addAll(telEnd, block);
        } else {
            for (int i = smEnd - 1; i >= smStart; i--) lines.remove(i);
            lines.addAll(smStart, block);
        }
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        return writeText(configFile, sb.toString());
    }

    private static int indent(String line) {
        int n = 0;
        while (n < line.length()) {
            char c = line.charAt(n);
            if (c == ' ') n++;
            else if (c == '\t') n += 2;
            else break;
        }
        return n;
    }

    /** Output collected into a string, for short commands. */
    static String capture(Context ctx, String script, long timeoutMs) {
        final StringBuilder sb = new StringBuilder();
        int code = run(ctx, script, s -> { synchronized (sb) { sb.append(s).append('\n'); } }, timeoutMs);
        synchronized (sb) { return code == 0 ? sb.toString().trim() : null; }
    }

    /** Drops ANSI colour and cursor codes and carriage-return progress redraws. */
    static String strip(String s) {
        s = s.replaceAll("\u001B\\[[0-9;?]*[ -/]*[@-~]", "").replaceAll("\u001B\\][^\u0007]*\u0007", "");
        int cr = s.lastIndexOf('\r');
        return cr >= 0 ? s.substring(cr + 1) : s;
    }

    /** Single-quotes a value for the shell. */
    static String q(String s) { return "'" + s.replace("'", "'\\''") + "'"; }

    // ------------------------------------------------------------------ files

    static String readText(File f) {
        try (InputStream in = new FileInputStream(f)) {
            java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0 && b.size() < (4 << 20)) b.write(buf, 0, n);
            return b.toString("UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    /** Writes through a temporary file and a rename, so a crash never leaves half a file. */
    static boolean writeText(File f, String text) {
        File dir = f.getParentFile();
        if (dir != null && !dir.isDirectory() && !dir.mkdirs()) return false;
        File tmp = new File(dir, "." + f.getName() + ".lemux-tmp");
        try (OutputStream out = new FileOutputStream(tmp)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        }
        return tmp.renameTo(f);
    }

    // ------------------------------------------------------------------ .env

    /** KEY=value pairs from an env file; quotes are taken off. */
    static Map<String, String> readEnv(File f) {
        Map<String, String> m = new LinkedHashMap<>();
        String text = readText(f);
        if (text == null) return m;
        for (String line : text.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (t.startsWith("export ")) t = t.substring(7).trim();
            int eq = t.indexOf('=');
            if (eq <= 0) continue;
            String v = t.substring(eq + 1).trim();
            if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'")))
                v = v.substring(1, v.length() - 1);
            m.put(t.substring(0, eq).trim(), v);
        }
        return m;
    }

    /** Sets keys in an env file in place, keeping every other line (comments included). A null
     *  value removes the key. Returns true if the file changed. */
    static synchronized boolean setEnv(File f, Map<String, String> values) {
        String text = readText(f);
        List<String> lines = new ArrayList<>();
        if (text != null && !text.isEmpty()) for (String l : text.split("\n", -1)) lines.add(l);
        while (!lines.isEmpty() && lines.get(lines.size() - 1).isEmpty()) lines.remove(lines.size() - 1);
        Map<String, String> left = new LinkedHashMap<>(values);
        boolean changed = false;
        for (int i = 0; i < lines.size(); i++) {
            String t = lines.get(i).trim();
            if (t.startsWith("export ")) t = t.substring(7).trim();
            int eq = t.indexOf('=');
            if (t.startsWith("#") || eq <= 0) continue;
            String k = t.substring(0, eq).trim();
            if (!left.containsKey(k)) continue;
            String v = left.remove(k);
            String want = v == null ? null : k + "=" + v;
            if (want == null) { lines.remove(i--); changed = true; }
            else if (!lines.get(i).equals(want)) { lines.set(i, want); changed = true; }
        }
        for (Map.Entry<String, String> e : left.entrySet()) {
            if (e.getValue() == null) continue;
            lines.add(e.getKey() + "=" + e.getValue());
            changed = true;
        }
        if (!changed) return false;
        StringBuilder sb = new StringBuilder();
        for (String l : lines) sb.append(l).append('\n');
        if (!writeText(f, sb.toString())) return false;
        try { android.system.Os.chmod(f.getAbsolutePath(), 0600); } catch (Exception ignored) {}
        return true;
    }

    /** Ensures a named profile's .env carries its own API_SERVER_KEY so the multiplexed gateway
     *  authorizes /p/<profile>/ requests. Returns true if the file had to change. */
    static boolean ensureProfileApiKey(String profile) {
        if (profile == null || Agents.DEFAULT.equals(profile)) return ensureApiConfig();
        File f = envFile(profile);
        Map<String, String> env = readEnv(f);
        String key = env.get("API_SERVER_KEY");
        if (key != null && key.length() >= 32) return false;
        Map<String, String> diff = new LinkedHashMap<>();
        diff.put("API_SERVER_KEY", newKey());
        return setEnv(f, diff);
    }

    /** The API server settings Lemux needs: on, loopback only, its own port, multiplexing on,
     *  a long key for default, and a distinct key for every named profile. True if anything
     *  had to change (a running gateway then needs a restart to see it). */
    static boolean ensureApiConfig() {
        Map<String, String> env = readEnv(envFile());
        Map<String, String> want = new LinkedHashMap<>();
        want.put("API_SERVER_ENABLED", "true");
        want.put("API_SERVER_HOST", HOST);
        want.put("API_SERVER_PORT", String.valueOf(PORT));
        want.put("GATEWAY_MULTIPLEX_PROFILES", "true");
        String key = env.get("API_SERVER_KEY");
        want.put("API_SERVER_KEY", key != null && key.length() >= 32 ? key : newKey());
        Map<String, String> diff = new LinkedHashMap<>();
        for (Map.Entry<String, String> e : want.entrySet())
            if (!e.getValue().equals(env.get(e.getKey()))) diff.put(e.getKey(), e.getValue());
        boolean changed = !diff.isEmpty() && setEnv(envFile(), diff);
        File[] profiles = new File(hermesHome(null), "profiles").listFiles();
        if (profiles != null) {
            for (File d : profiles) {
                if (!d.isDirectory() || d.getName().startsWith(".")) continue;
                if (ensureProfileApiKey(d.getName())) changed = true;
            }
        }
        return changed;
    }

    static String apiKey() { return apiKey(null); }

    static String apiKey(String profile) { return readEnv(envFile(profile)).get("API_SERVER_KEY"); }

    private static String newKey() {
        byte[] b = new byte[24];
        new SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder("lmx");
        for (byte x : b) sb.append(String.format("%02x", x));
        return sb.toString();
    }
}
