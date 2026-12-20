package com.termux.app.lemux;

import android.os.Bundle;
import android.os.Looper;
import android.widget.FrameLayout;

import org.junit.After;
import org.junit.Assert;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

import static org.robolectric.Shadows.shadowOf;

/**
 * Walks the chat side through its launch paths on the JVM, with a fake prefix under
 * /data/data/<pkg>/files and a fake Hermes API on 127.0.0.1:8652. Catches the Java crashes a
 * phone would show as "keeps stopping". Run: GRADLE_TASKS=":app:testDebugUnitTest --tests '*LemuxSmokeTest*'"
 * with apk/build-app.sh (see docs/TESTING.md). The prefix must be writable by the test user.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28)
@LooperMode(LooperMode.Mode.PAUSED)
public class LemuxSmokeTest {

    /** LemuxActivity with the Termux hooks stubbed out: no bootstrap, no terminal sessions. */
    public static class TestActivity extends LemuxActivity {
        @Override protected void onCreate(Bundle b) {
            setTheme(androidx.appcompat.R.style.Theme_AppCompat_NoActionBar);
            super.onCreate(b);
            FrameLayout root = new FrameLayout(this);
            FrameLayout term = new FrameLayout(this);
            root.addView(term);
            setContentView(root);
            installChat(term);
        }
        @Override protected void ensureBootstrap(Runnable done) { done.run(); }
        @Override protected void startBackgroundService() {}
        @Override protected String terminalTitle() { return "Terminal"; }
        @Override protected String terminalSubtitle() { return ""; }
        @Override protected int terminalSessionCount() { return 0; }
        @Override protected int terminalCurrentSession() { return -1; }
        @Override protected String terminalSessionLabel(int i) { return ""; }
        @Override protected String terminalSessionDetail(int i) { return ""; }
        @Override protected void switchTerminalSession(int i) {}
        @Override protected void closeTerminalSession(int i) {}
        @Override protected void renameTerminalSession(int i, String name) {}
        @Override protected void openTerminalSettings() {}
        @Override protected boolean terminalExtraKeysShown() { return true; }
        @Override protected void setTerminalExtraKeysShown(boolean shown) {}
        @Override protected void newTerminalSession() {}
        @Override protected void runInTerminal(String command) {}
        @Override protected void onTerminalTabShown(boolean shown) {}
    }

    private ServerSocket mServer;
    private final File mPrefix = new File(Lemux.prefix());
    private final File mHome = new File(Lemux.home());

    @Before
    public void fakeHermes() throws Exception {
        rm(mHome);
        rm(mPrefix);
        File hermes = new File(Lemux.hermesBin());
        Assert.assertTrue("can't make " + hermes.getParent(), hermes.getParentFile().mkdirs() || hermes.getParentFile().isDirectory());
        write(hermes, "#!/bin/sh\nexit 0\n");
        Assert.assertTrue(hermes.setExecutable(true));
        // A tiny HTTP/1.0 server: the test classpath is android.jar, so no com.sun.net.httpserver.
        mServer = new ServerSocket(Lemux.PORT, 16, InetAddress.getByName("127.0.0.1"));
        mServer.setReuseAddress(true);
        final ServerSocket server = mServer;
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    String line = in.readLine();
                    if (line == null) continue;
                    String path = line.split(" ")[1];
                    int q = path.indexOf('?');
                    if (q >= 0) path = path.substring(0, q);
                    while ((line = in.readLine()) != null && !line.isEmpty()) { }
                    byte[] b = body(path).getBytes(StandardCharsets.UTF_8);
                    OutputStream o = s.getOutputStream();
                    o.write(("HTTP/1.0 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + b.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    o.write(b);
                    o.flush();
                } catch (Exception e) {
                    // closed or a client went away; keep serving until stop()
                }
            }
        }, "fake-hermes");
        t.setDaemon(true);
        t.start();
    }

    private static String body(String path) {
        if (path.equals("/health")) return "{\"status\":\"ok\"}";
        if (path.endsWith("/api/sessions")) return "{\"data\":["
            + "{\"id\":\"lemux-main\",\"title\":null,\"last_active\":" + (System.currentTimeMillis() / 1000 - 30) + "},"
            + "{\"id\":\"s2\",\"title\":\"Groceries\",\"preview\":\"eggs\",\"started_at\":1766000000,\"source\":\"telegram\"},"
            + "{\"id\":\"s3\",\"pinned\":true,\"last_active\":1766100000.5}]}";
        return "{}";
    }

    @After
    public void stop() throws Exception {
        if (mServer != null) mServer.close();
    }

    /** Taylor's state after `hermes model` with a ChatGPT sign-in: auth.json and a model block. */
    private void signedIn() throws Exception {
        File h = new File(mHome, ".hermes");
        write(new File(h, "auth.json"), "{\"providers\":{\"openai-codex\":{}}}");
        write(new File(h, "config.yaml"), "model:\n  default: gpt-6.1-terra\n  provider: openai-codex\n  base_url: https://chatgpt.com/backend-api/codex\nagent:\n  reasoning_effort: high\n");
    }

    private static void idle(long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            shadowOf(Looper.getMainLooper()).idle();
            try { Thread.sleep(50); } catch (InterruptedException e) { return; }
        }
        shadowOf(Looper.getMainLooper()).idle();
    }

    @Test
    public void notInstalledShowsInstall() {
        Assert.assertTrue(new File(Lemux.hermesBin()).delete());
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(300);
        Assert.assertTrue(c.get().top() instanceof WelcomeScreen);
        c.pause().stop().destroy();
    }

    @Test
    public void installedShowsProvider() {
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(300);
        Assert.assertTrue(c.get().top() instanceof WelcomeScreen);
        c.pause().stop().destroy();
    }

    @Test
    public void signedInLaunchGoesHome() throws Exception {
        signedIn();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(4000);
        TestActivity a = c.get();
        Assert.assertTrue("top is " + a.top(), a.top() instanceof HomeScreen);
        // The round trip from the recording: terminal tab, back to chats, app to background and back.
        a.openTerminal(null);
        idle(200);
        a.onBackPressed();
        idle(200);
        c.pause().stop();
        idle(200);
        c.restart().start().resume();
        idle(2000);
        Assert.assertTrue(a.top() instanceof HomeScreen);
        c.pause().stop().destroy();
    }

    @Test
    public void providerScreenAfterTerminalSignInGoesHome() throws Exception {
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(300);
        TestActivity a = c.get();
        Assert.assertTrue(a.top() instanceof WelcomeScreen);
        a.openTerminal(null);
        idle(100);
        signedIn();
        a.onBackPressed();
        idle(3000);
        Assert.assertTrue("top is " + a.top(), a.top() instanceof HomeScreen);
        c.pause().stop().destroy();
    }

    @Test
    public void crashReportShownOnNextLaunch() {
        ActivityController<TestActivity> c0 = Robolectric.buildActivity(TestActivity.class).setup();
        Crash.save(c0.get(), Thread.currentThread(), new IllegalStateException("boom"));
        c0.pause().stop().destroy();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(300);
        Assert.assertTrue(c.get().top() instanceof CrashScreen);
        Crash.clear(c.get());
        c.pause().stop().destroy();
    }

    private static void write(File f, String s) throws Exception {
        //noinspection ResultOfMethodCallIgnored
        f.getParentFile().mkdirs();
        try (OutputStream o = new java.io.FileOutputStream(f)) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
    }

    private static void rm(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) rm(k);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
