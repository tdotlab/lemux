package com.termux.app.lemux;

import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.system.Os;

import com.termux.shared.android.PackageUtils;
import com.termux.shared.errors.Error;
import com.termux.shared.file.FileUtils;
import com.termux.shared.termux.TermuxConstants;
import com.termux.shared.termux.file.TermuxFileUtils;
import com.termux.shared.termux.shell.command.environment.TermuxShellEnvironment;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * First-launch setup, in one run: check there is room, unpack the Linux side, unpack Hermes. One
 * per process, so it carries on when the person leaves the app and can't be started twice. The
 * welcome screen only draws what this says.
 */
final class Setup {

    private Setup() {}

    enum Step { IDLE, SYSTEM, HERMES, DONE, FAILED }

    interface Listener { void setup(); }

    /** The Linux side, in the APK as a plain file. */
    static final String SYSTEM_ASSET = "bootstrap.zip";
    /** Unpacked sizes, written by apk/build-app.sh. */
    static final String SIZES_ASSET = "sizes.properties";
    /** Room left over once everything is in: Hermes writes its own files as it starts. */
    private static final long SPARE = 200L << 20;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final StringBuilder LOG = new StringBuilder();
    private static final List<Listener> LISTENERS = new ArrayList<>();
    private static volatile Step sStep = Step.IDLE;
    private static volatile int sPercent;
    private static volatile String sProblem = "", sAdvice = "";
    private static volatile boolean sNeedsRoom;

    static Step step() { return sStep; }
    /** 0 to 100 over the whole of setup. */
    static int percent() { return sPercent; }
    static String problem() { return sProblem; }
    static String advice() { return sAdvice; }
    /** Setup stopped because the phone is short on storage. */
    static boolean needsRoom() { return sNeedsRoom; }
    static boolean running() { return sStep == Step.SYSTEM || sStep == Step.HERMES; }
    static String log() { synchronized (LOG) { return LOG.toString(); } }

    static void listen(Listener l) { if (!LISTENERS.contains(l)) LISTENERS.add(l); }
    static void unlisten(Listener l) { LISTENERS.remove(l); }

    private static void tell() {
        MAIN.post(() -> { for (Listener l : new ArrayList<>(LISTENERS)) l.setup(); });
    }

    private static void at(Step s, int percent) {
        boolean changed = s != sStep;
        if (!changed && percent == sPercent) return;
        sStep = s;
        sPercent = percent;
        tell();
        if (changed) Background.refresh();
    }

    private static void line(String s) {
        synchronized (LOG) {
            LOG.append(Lemux.strip(s)).append('\n');
            if (LOG.length() > 24_000) LOG.delete(0, LOG.length() - 16_000);
        }
    }

    private static final class Stop extends Exception {
        final String advice;
        final boolean room;
        Stop(String problem, String advice, boolean room) { super(problem); this.advice = advice; this.room = room; }
    }

    // ------------------------------------------------------------------ state

    /** The Linux side is in place (Hermes may not be). */
    static boolean systemReady() {
        return FileUtils.directoryFileExists(TermuxConstants.TERMUX_PREFIX_DIR_PATH, true)
            && !TermuxFileUtils.isTermuxPrefixDirectoryEmpty();
    }

    static boolean ready() { return systemReady() && Lemux.installed(); }

    /** Bytes setup still needs on this phone, counting what is only there while it works. */
    static long needed(Context ctx) {
        Properties p = new Properties();
        try (InputStream in = ctx.getAssets().open(SIZES_ASSET)) { p.load(in); } catch (Exception e) { return 0; }
        long n = 0;
        if (!systemReady()) n += size(p, "system");
        if (!Lemux.installed() && Lemux.bundled(ctx)) n += size(p, "hermes") + size(p, "hermes_package");
        return n == 0 ? 0 : n + SPARE;
    }

    private static long size(Properties p, String k) {
        try { return Long.parseLong(p.getProperty(k, "0").trim()); } catch (NumberFormatException e) { return 0; }
    }

    static long free(Context ctx) { return ctx.getFilesDir().getUsableSpace(); }

    /** "1.7 GB", in the decimal units Android's storage settings use. */
    static String gb(long bytes) { return String.format(Locale.US, "%.1f GB", bytes / 1e9); }

    /** What to tell someone who has {@code have} bytes free and needs {@code need}, or null if it fits. */
    static String roomAdvice(long need, long have) {
        if (need <= 0 || have >= need) return null;
        // Rounded against us, so the two never read the same.
        long tenth = 100_000_000L, up = (need + tenth - 1) / tenth * tenth, down = have / tenth * tenth;
        return "Setting up takes " + gb(up) + " and this phone has " + gb(down) + " free. Clear at least "
            + gb(up - down) + ", then try again.";
    }

    private static void checkRoom(Context ctx) throws Stop {
        String advice = roomAdvice(needed(ctx), free(ctx));
        if (advice != null) throw new Stop("Not enough free storage", advice, true);
    }

    /** What went wrong in words, if the reason was that the storage filled up on the way. */
    private static Stop explain(Context ctx, String problem, String detail) {
        line(detail == null ? problem : detail);
        boolean full = free(ctx) < (50L << 20) || detail != null && (detail.contains("ENOSPC") || detail.contains("No space left"));
        if (full) return new Stop("The storage filled up", "Lemux ran out of room part way. Free up some storage and try again; "
            + "it picks up where it can.", true);
        return new Stop(problem, "The details below say why. Trying again is safe.", false);
    }

    // ------------------------------------------------------------------ the run

    static synchronized void start(Context ctx) {
        if (running()) return;
        final Context app = ctx.getApplicationContext();
        sProblem = sAdvice = "";
        sNeedsRoom = false;
        synchronized (LOG) { LOG.setLength(0); }
        final boolean system = !systemReady();
        at(system ? Step.SYSTEM : Step.HERMES, 0);
        new Thread(() -> {
            try {
                checkUser(app);
                checkRoom(app);
                if (system) system(app);
                Lemux.ensureHome();
                Prefix.heal(app);
                at(Step.HERMES, system ? 36 : 2);
                if (!Lemux.installed()) hermes(app, system ? 36 : 2);
                at(Step.DONE, 100);
            } catch (Stop e) {
                fail(e);
            } catch (Throwable e) {
                fail(explain(app, "Setup stopped", String.valueOf(e)));
            }
        }, "lemux-setup").start();
    }

    private static void fail(Stop e) {
        sProblem = e.getMessage();
        sAdvice = e.advice;
        sNeedsRoom = e.room;
        line(e.getMessage());
        at(Step.FAILED, sPercent);
    }

    /** Everything is compiled for one path, which only the phone's main user has. */
    private static void checkUser(Context ctx) throws Stop {
        if (!PackageUtils.isCurrentUserThePrimaryUser(ctx))
            throw new Stop("Lemux can't run in this profile", "It only works in the phone's main profile, "
                + "not in a second user, a work profile or a secure folder.", false);
        Error e = TermuxFileUtils.isTermuxFilesDirectoryAccessible(ctx, true, true);
        if (e != null) {
            line(Error.getMinimalErrorString(e));
            throw new Stop("Lemux can't reach its own storage", "It has to be installed on the phone's internal storage, not a card.", false);
        }
    }

    /** Counts what has been read, for the progress bar. */
    private static final class Counted extends FilterInputStream {
        long read;
        Counted(InputStream in) { super(in); }
        @Override public int read() throws IOException { int b = super.read(); if (b >= 0) read++; return b; }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0) read += n;
            return n;
        }
    }

    /** Unpacks into a staging folder and renames it into place, so a half-done run never counts. */
    private static void system(Context ctx) throws Stop {
        line("Unpacking the system");
        String staging = TermuxConstants.TERMUX_STAGING_PREFIX_DIR_PATH, prefix = TermuxConstants.TERMUX_PREFIX_DIR_PATH;
        try {
            clear(staging);
            clear(prefix);
            File root = new File(staging);
            if (!root.mkdirs() && !root.isDirectory()) throw new IOException("can't make " + staging);
            //noinspection OctalInteger
            Os.chmod(staging, 0700);
            long total;
            try (android.content.res.AssetFileDescriptor fd = ctx.getAssets().openFd(SYSTEM_ASSET)) { total = fd.getLength(); }
            List<String[]> links = new ArrayList<>();
            byte[] buf = new byte[1 << 16];
            Counted counted = new Counted(Prefix.open(ctx, SYSTEM_ASSET));
            try (ZipInputStream z = new ZipInputStream(new java.io.BufferedInputStream(counted, 1 << 16))) {
                ZipEntry e;
                while ((e = z.getNextEntry()) != null) {
                    String name = e.getName();
                    if (name.contains("..")) throw new IOException("bad entry " + name);
                    if (name.equals("SYMLINKS.txt")) {
                        BufferedReader r = new BufferedReader(new InputStreamReader(z, StandardCharsets.UTF_8));
                        String l;
                        while ((l = r.readLine()) != null) {
                            String[] p = l.split("←");
                            if (p.length != 2) throw new IOException("bad link " + l);
                            links.add(p);
                        }
                        continue;
                    }
                    File to = new File(root, name);
                    if (e.isDirectory()) { mkdir(to); continue; }
                    mkdir(to.getParentFile());
                    try (FileOutputStream o = new FileOutputStream(to)) {
                        int n;
                        while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
                    }
                    //noinspection OctalInteger
                    if (executable(name)) Os.chmod(to.getAbsolutePath(), 0700);
                    if (total > 0) at(Step.SYSTEM, (int) Math.min(30, counted.read * 30 / total));
                }
            }
            if (links.isEmpty()) throw new IOException("no SYMLINKS.txt");
            for (String[] l : links) {
                File at = new File(root, l[1]);
                mkdir(at.getParentFile());
                Os.symlink(l[0], at.getAbsolutePath());
            }
            if (!root.renameTo(new File(prefix))) throw new IOException("can't rename " + staging);
            TermuxShellEnvironment.writeEnvironmentToFile(ctx);
        } catch (Exception e) {
            FileUtils.deleteFile("staging", staging, true);
            throw explain(ctx, "Couldn't unpack the system", String.valueOf(e));
        }
        at(Step.SYSTEM, 31);
        line("Finishing its packages");
        Lemux.ensureHome();
    }

    private static boolean executable(String name) {
        return name.startsWith("bin/") || name.startsWith("libexec") || name.startsWith("lib/apt/apt-helper")
            || name.startsWith("lib/apt/methods") || name.startsWith("etc/termux/termux-bootstrap/");
    }

    private static void clear(String path) throws IOException {
        Error e = FileUtils.deleteFile("old files", path, true);
        if (e != null) throw new IOException(Error.getMinimalErrorString(e));
    }

    private static void mkdir(File d) throws IOException {
        if (d != null && !d.isDirectory() && !d.mkdirs() && !d.isDirectory()) throw new IOException("can't make " + d);
    }

    private static void hermes(final Context ctx, final int from) throws Stop {
        final Properties p = new Properties();
        try (InputStream in = ctx.getAssets().open(SIZES_ASSET)) { p.load(in); } catch (Exception ignored) {}
        final long all = size(p, "hermes") + size(p, "hermes_package");
        final long before = free(ctx);
        final boolean[] over = {false};
        if (all > 0) {
            // dpkg says nothing while it unpacks 900 MB; the space it has used says how far it is.
            Thread meter = new Thread(() -> {
                while (!over[0]) {
                    long used = Math.max(0, before - free(ctx));
                    at(Step.HERMES, from + (int) Math.min(95 - from, used * (95 - from) / all));
                    try { Thread.sleep(700); } catch (InterruptedException e) { return; }
                }
            }, "lemux-setup-meter");
            meter.setDaemon(true);
            meter.start();
        }
        int code;
        try {
            line(Lemux.bundled(ctx) ? "Unpacking Hermes" : "Downloading Hermes");
            code = Lemux.installBundled(ctx, Setup::line);
            // Only a build that carries no Hermes downloads it. A failed unpack must not: the
            // usual reason is a full phone, and a download would fill it further.
            if (code == -2) code = Lemux.run(ctx, "DEBIAN_FRONTEND=noninteractive get-hermes </dev/null", Setup::line, 45 * 60_000);
        } finally {
            over[0] = true;
        }
        if (code != 0 || !Lemux.installed())
            throw explain(ctx, "Couldn't install Hermes", code < 0 ? "Stopped before it finished." : "exit " + code + "\n" + Agents.last(log().trim(), 2));
    }

    // ------------------------------------------------------------------ ~/storage

    /** Links the phone's shared folders under ~/storage. Null, or what went wrong. */
    static String linkStorage(Context ctx) {
        try {
            File dir = TermuxConstants.TERMUX_STORAGE_HOME_DIR;
            mkdir(dir);
            link(dir, "shared", android.os.Environment.getExternalStorageDirectory());
            String[][] kinds = {
                {"documents", android.os.Environment.DIRECTORY_DOCUMENTS}, {"downloads", android.os.Environment.DIRECTORY_DOWNLOADS},
                {"dcim", android.os.Environment.DIRECTORY_DCIM}, {"pictures", android.os.Environment.DIRECTORY_PICTURES},
                {"music", android.os.Environment.DIRECTORY_MUSIC}, {"movies", android.os.Environment.DIRECTORY_MOVIES},
                {"podcasts", android.os.Environment.DIRECTORY_PODCASTS}};
            for (String[] k : kinds) link(dir, k[0], android.os.Environment.getExternalStoragePublicDirectory(k[1]));
            if (Build.VERSION.SDK_INT >= 29)
                link(dir, "audiobooks", android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_AUDIOBOOKS));
            File[] own = ctx.getExternalFilesDirs(null);
            for (int i = 0; own != null && i < own.length; i++) if (own[i] != null) link(dir, "external-" + i, own[i]);
            own = ctx.getExternalMediaDirs();
            for (int i = 0; own != null && i < own.length; i++) if (own[i] != null) link(dir, "media-" + i, own[i]);
            return null;
        } catch (Exception e) {
            return e.getMessage() == null ? e.toString() : e.getMessage();
        }
    }

    /** Replaces an old link; anything that isn't a link is the person's own and stays. */
    private static void link(File dir, String name, File to) throws Exception {
        File at = new File(dir, name);
        try {
            if (!android.system.OsConstants.S_ISLNK(Os.lstat(at.getAbsolutePath()).st_mode)) return;
            //noinspection ResultOfMethodCallIgnored
            at.delete();
        } catch (android.system.ErrnoException missing) { /* nothing there yet */ }
        Os.symlink(to.getAbsolutePath(), at.getAbsolutePath());
    }
}
