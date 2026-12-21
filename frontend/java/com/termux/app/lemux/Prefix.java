package com.termux.app.lemux;

import android.content.Context;
import android.system.Os;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/**
 * Lemux's own files under $PREFIX (the repo's prefix/ folder), laid down again after every app
 * update. The Linux side is only unpacked on a first install, so without this a fix to one of our
 * scripts would never reach a phone that already has Lemux.
 */
final class Prefix {

    private Prefix() {}

    static final String ASSET = "prefix.zip";
    static final String STAGE2 = "etc/termux/termux-bootstrap/second-stage/termux-bootstrap-second-stage.sh";

    /** Scripts an older Lemux or the stock system left that would talk over ours. */
    private static final String[] GONE = {
        "etc/profile.d/99-get-hermes.sh",                                  // setup installs Hermes, not the first login
        "etc/motd", "etc/motd.sh", "etc/motd-playstore",
    };

    /** Runs on a worker, at each launch; does its work once per app version. */
    static synchronized void heal(Context ctx) {
        File root = new File(Lemux.prefix());
        if (!new File(root, "bin").isDirectory()) return;
        File mark = new File(root, "var/lib/lmxlab/app-version");
        String version = version(ctx);
        if (version.equals(Lemux.readText(mark))) return;
        boolean ok = lay(ctx, root);
        for (String g : GONE) {
            //noinspection ResultOfMethodCallIgnored
            new File(root, g).delete();
        }
        settleMirror(root);
        finishPackages(ctx, root);
        if (ok) Lemux.writeText(mark, version);
    }

    private static String version(Context ctx) {
        try {
            android.content.pm.PackageInfo p = ctx.getPackageManager().getPackageInfo(ctx.getPackageName(), 0);
            return p.versionCode + " " + p.lastUpdateTime;
        } catch (Exception e) { return "?"; }
    }

    private static boolean lay(Context ctx, File root) {
        try (ZipInputStream z = new ZipInputStream(ctx.getAssets().open(ASSET))) {
            ZipEntry e;
            byte[] buf = new byte[1 << 14];
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName();
                if (e.isDirectory() || name.contains("..") || gone(name)) continue;
                File to = new File(root, name);
                // Someone may have edited their package sources; only fill in a missing one.
                if (name.startsWith("etc/apt/sources.list.d/") && to.exists()) continue;
                //noinspection ResultOfMethodCallIgnored
                to.getParentFile().mkdirs();
                File tmp = new File(to.getParentFile(), "." + to.getName() + ".lemux-tmp");
                try (FileOutputStream o = new FileOutputStream(tmp)) {
                    int n;
                    while ((n = z.read(buf)) > 0) o.write(buf, 0, n);
                }
                //noinspection OctalInteger
                Os.chmod(tmp.getAbsolutePath(), name.startsWith("bin/") || name.startsWith("libexec/") ? 0700 : 0600);
                if (!tmp.renameTo(to)) return false;
            }
            return true;
        } catch (java.io.FileNotFoundException e) {
            return true; // this build carries none
        } catch (Exception e) {
            android.util.Log.e("Lemux", "prefix files", e);
            return false;
        }
    }

    private static boolean gone(String name) {
        for (String g : GONE) if (g.equals(name)) return true;
        return false;
    }

    /** pkg nags about picking a download mirror until one is chosen; choose the default one. */
    private static void settleMirror(File root) {
        try {
            File chosen = new File(root, "etc/termux/chosen_mirrors");
            File def = new File(root, "etc/termux/mirrors/default");
            boolean exists;
            try { Os.lstat(chosen.getAbsolutePath()); exists = true; } catch (android.system.ErrnoException e) { exists = false; }
            if (!exists && def.isFile()) Os.symlink(def.getAbsolutePath(), chosen.getAbsolutePath());
        } catch (Exception e) {
            android.util.Log.w("Lemux", "mirror", e);
        }
    }

    /**
     * The packages in the APK are unpacked without a package manager, so their own setup scripts
     * still have to run, once. 0.5 tested the script with -x, which it never is, so they ran in the
     * first terminal instead, as a wall of text. Its lock file keeps a second run from doing harm.
     */
    static void finishPackages(Context ctx, File root) {
        File script = new File(root, STAGE2);
        File lock = new File(root, STAGE2 + ".lock");
        boolean ran;
        try { Os.lstat(lock.getAbsolutePath()); ran = true; } catch (android.system.ErrnoException e) { ran = false; }
        if (!ran && script.isFile()) {
            String log = root + "/var/log/lemux-setup.log";
            Lemux.run(ctx, "mkdir -p " + Lemux.q(root + "/var/log") + "; DEBIAN_FRONTEND=noninteractive bash "
                + Lemux.q(script.getAbsolutePath()) + " >" + Lemux.q(log) + " 2>&1 </dev/null", null, 5 * 60_000);
        }
        //noinspection ResultOfMethodCallIgnored
        new File(root, "etc/profile.d/01-termux-bootstrap-second-stage-fallback.sh").delete();
    }

    static InputStream open(Context ctx, String asset) throws java.io.IOException {
        return ctx.getAssets().open(asset, android.content.res.AssetManager.ACCESS_STREAMING);
    }
}
