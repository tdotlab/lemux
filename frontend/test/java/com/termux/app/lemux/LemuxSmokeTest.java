package com.termux.app.lemux;

import android.os.Bundle;
import android.os.Looper;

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

    /** The real activity, minus the background service that holds the shells. */
    public static class TestActivity extends LemuxActivity {
        @Override protected void onCreate(Bundle b) {
            setTheme(com.termux.R.style.Theme_Lemux);
            super.onCreate(b);
        }
        @Override protected void connectService() {}
    }

    private final java.util.List<ServerSocket> mServers = new java.util.ArrayList<>();
    /** "METHOD /path?query body" for every call the fakes answered, oldest first. */
    private final java.util.List<String> mCalls = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
    /** Last Authorization header seen per path. */
    private final java.util.Map<String, String> mAuthHeaders = java.util.Collections.synchronizedMap(new java.util.HashMap<>());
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
        serve(Lemux.PORT);    // the api_server chat goes through
        serve(Backend.PORT);  // `hermes serve`, which setup goes through
    }

    /** A tiny HTTP/1.0 server: the test classpath is android.jar, so no com.sun.net.httpserver. */
    private void serve(final int port) throws Exception {
        final ServerSocket server = new ServerSocket();
        server.setReuseAddress(true);
        server.bind(new java.net.InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 16);
        mServers.add(server);
        Thread t = new Thread(() -> {
            while (!server.isClosed()) {
                try (Socket s = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                    String line = in.readLine();
                    if (line == null) continue;
                    String method = line.split(" ")[0], full = line.split(" ")[1], path = full;
                    int q = path.indexOf('?');
                    if (q >= 0) path = path.substring(0, q);
                    int length = 0;
                    String authHeader = null;
                    boolean chunked = false;
                    while ((line = in.readLine()) != null && !line.isEmpty()) {
                        String low = line.toLowerCase(java.util.Locale.ROOT);
                        if (low.startsWith("content-length:")) length = Integer.parseInt(line.substring(15).trim());
                        else if (low.startsWith("transfer-encoding:")) chunked = low.contains("chunked");
                        else if (low.startsWith("authorization:")) authHeader = line.substring(14).trim();
                    }
                    StringBuilder reqBody = new StringBuilder();
                    do {
                        if (chunked) length = Integer.parseInt(in.readLine().trim(), 16);
                        char[] buf = new char[length];
                        int got = 0;
                        while (got < length) { int n = in.read(buf, got, length - got); if (n < 0) break; got += n; }
                        reqBody.append(buf, 0, got);
                        if (chunked) in.readLine();
                    } while (chunked && length > 0);
                    mCalls.add(method + " " + full + (reqBody.length() == 0 ? "" : " " + reqBody));
                    if (authHeader != null) mAuthHeaders.put(path, authHeader);
                    byte[] b = (port == Backend.PORT ? backend(method, path) : body(path)).getBytes(StandardCharsets.UTF_8);
                    OutputStream o = s.getOutputStream();
                    o.write(("HTTP/1.0 200 OK\r\nContent-Type: application/json\r\nContent-Length: " + b.length
                        + "\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.UTF_8));
                    o.write(b);
                    o.flush();
                } catch (Exception e) {
                    // closed or a client went away; keep serving until stop()
                }
            }
        }, "fake-hermes-" + port);
        t.setDaemon(true);
        t.start();
    }

    private static String body(String path) {
        if (path.equals("/health")) return "{\"status\":\"ok\"}";
        if (path.endsWith("/messages")) return "{\"data\":[{\"role\":\"user\",\"content\":\"hi\",\"timestamp\":1766100000},{\"role\":\"assistant\",\"content\":\"hello\",\"timestamp\":1766100002}]}";
        if (path.endsWith("/api/jobs")) return "{\"jobs\":[{\"id\":\"j1\",\"name\":\"Morning brief\",\"schedule_display\":\"0 8 * * *\",\"enabled\":true,\"state\":\"active\"}]}";
        if (path.endsWith("/api/model/options")) return "{\"providers\":["
            + "{\"slug\":\"openai-codex\",\"name\":\"ChatGPT\",\"authenticated\":true,\"is_current\":true,"
            + "\"models\":[\"gpt-6.2-sol\",\"gpt-6.2-astra\",\"gpt-6.2-astra\",{\"id\":\"gpt-6.1-terra\"}],"
            + "\"capabilities\":{\"gpt-6.1-terra\":{\"reasoning\":true,\"can_disable_reasoning\":false}}},"
            + "{\"slug\":\"anthropic\",\"name\":\"Anthropic\",\"authenticated\":true,\"models\":[\"claude-opus-5-5\"]}]}";
        if (path.endsWith("/api/sessions")) return "{\"data\":["
            + "{\"id\":\"lemux-main\",\"title\":null,\"last_active\":" + (System.currentTimeMillis() / 1000 - 30) + "},"
            + "{\"id\":\"s2\",\"title\":\"Groceries\",\"preview\":\"eggs\",\"started_at\":1766000000,\"source\":\"telegram\"},"
            + "{\"id\":\"s3\",\"pinned\":true,\"last_active\":1766100000.5}]}";
        return "{}";
    }

    /** The slice of `hermes serve` (hermes_cli/web_routers) that setup uses, answering the happy path. */
    private static String backend(String method, String path) {
        if (path.equals("/api/status")) return "{\"version\":\"0.23.6\"}";
        if (path.equals("/api/model/info")) return "{\"provider\":\"\",\"model\":\"\"}";
        if (path.equals("/api/providers/oauth/openai-codex/start")) return "{\"session_id\":\"sid1\",\"flow\":\"device_code\","
            + "\"user_code\":\"ABCD-1234\",\"verification_url\":\"https://auth.example/device\",\"expires_in\":900,\"poll_interval\":5}";
        if (path.startsWith("/api/providers/oauth/openai-codex/poll/")) return "{\"session_id\":\"sid1\",\"status\":\"approved\",\"account_email\":\"t@example.com\"}";
        if (path.equals("/api/model/recommended-default")) return "{\"model\":\"gpt-6.1-terra\"}";
        if (path.equals("/api/model/options")) return "{\"providers\":[{\"slug\":\"openai-codex\",\"name\":\"ChatGPT\","
            + "\"models\":[\"gpt-6.2-sol\",{\"id\":\"gpt-6.1-terra\"}]},{\"slug\":\"anthropic\",\"models\":[\"claude-opus-5-5\"]}]}";
        if (path.equals("/api/providers/validate")) return "{\"ok\":true,\"reachable\":true,\"message\":\"ok\"}";
        if (path.equals("/api/env") && method.equals("PUT")) return "{\"ok\":true}";
        if (path.equals("/api/model/set")) return "{\"ok\":true}";
        if (path.equals("/api/messaging/platforms")) return "{\"platforms\":[{\"id\":\"telegram\",\"name\":\"Telegram\",\"description\":\"Bot token\",\"enabled\":false,\"configured\":false,\"state\":\"not_configured\",\"env_vars\":[]}]}";
        if (path.equals("/api/skills")) return "[{\"name\":\"weather\",\"description\":\"Checks weather\",\"category\":\"general\",\"enabled\":true},{\"name\":\"apple-notes\",\"description\":\"macOS notes\",\"category\":\"apple\",\"enabled\":true}]";
        if (path.equals("/api/skills/toggle")) return "{\"ok\":true}";
        if (path.equals("/api/skills/hub/official")) return "{\"skills\":[{\"name\":\"daily-brief\",\"identifier\":\"official/productivity/daily-brief\",\"description\":\"Daily summary\",\"installed\":false}]}";
        return "{}";
    }

    @After
    public void stop() throws Exception {
        for (ServerSocket s : mServers) s.close();
    }

    /** A typical state after `hermes model` with a ChatGPT sign-in: auth.json and a model block. */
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

    /** No Hermes and nothing to install it from: setup says so in words and offers a retry. */
    @Test
    public void setupProblemIsExplained() {
        Assert.assertTrue(new File(Lemux.hermesBin()).delete());
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        TestActivity a = c.get();
        Assert.assertTrue(a.top() instanceof WelcomeScreen);
        long end = System.currentTimeMillis() + 10_000;
        while (Setup.step() != Setup.Step.FAILED && System.currentTimeMillis() < end) idle(100);
        idle(200);
        Assert.assertEquals(Setup.log(), Setup.Step.FAILED, Setup.step());
        Assert.assertNotNull(find(a.getWindow().getDecorView(), "Try again"));
        Assert.assertNotNull(find(a.getWindow().getDecorView(), Setup.problem()));
        c.pause().stop().destroy();
    }

    /** A phone that is short on storage hears how much to clear before anything is unpacked. */
    @Test
    public void shortStorageSaysHowMuch() {
        Assert.assertNull(Setup.roomAdvice(0, 0));
        Assert.assertNull(Setup.roomAdvice(1_700_000_000L, 1_700_000_000L));
        String s = Setup.roomAdvice(1_700_000_000L, 600_000_000L);
        Assert.assertTrue(s, s.contains("takes 1.7 GB") && s.contains("has 0.6 GB free") && s.contains("at least 1.1 GB"));
        s = Setup.roomAdvice(1_700_000_000L, 1_699_000_000L);
        Assert.assertTrue(s, s.contains("at least 0.1 GB"));
    }

    /** The drawer: every agent with its own chats under it, and a chat of another agent one tap away. */
    @Test
    public void drawerNestsChatsUnderAgents() throws Exception {
        signedIn();
        File bob = new File(mHome, ".hermes/profiles/bob");
        Assert.assertTrue(bob.mkdirs());
        write(new File(bob, ".env"), "\n");
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(1500);
        TestActivity a = c.get();
        describedAs(a.getWindow().getDecorView(), "Agents and chats").performClick();
        idle(1000);
        android.view.View d = org.robolectric.shadows.ShadowDialog.getLatestDialog().getWindow().getDecorView();
        Assert.assertNotNull(find(d, "Hermes"));
        Assert.assertNotNull(find(d, "Home"));
        Assert.assertNotNull(find(d, "Bob"));
        Assert.assertEquals("each agent has its own list", 2, countText(d, "Groceries"));
        for (String page : new String[]{"Profile", "Files", "Artifacts", "Terminal"}) Assert.assertNotNull(page, find(d, page));
        describedAs(d, "Search chats and agents").performClick();
        editText(d).setText("grocer");
        idle(200);
        Assert.assertNull("search should hide the rest", find(d, "New chat"));
        Assert.assertEquals(2, countText(d, "Groceries"));
        editText(d).setText("bob");
        idle(200);
        Assert.assertNull(find(d, "Hermes"));
        click(d, "Groceries");
        idle(500);
        Assert.assertNotNull("header names the chat", find(a.getWindow().getDecorView(), "Groceries"));
        Assert.assertNotNull(find(a.getWindow().getDecorView(), "Bob · side chat"));
        c.pause().stop().destroy();
    }

    /** The thinking level sits beside the model, belongs to the chat, and goes out with the message. */
    @Test
    public void thinkingLevelGoesWithTheMessage() throws Exception {
        signedIn();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(2500);
        TestActivity a = c.get();
        android.view.View d = a.getWindow().getDecorView();
        android.view.View pill = describedAs(d, "Thinking: High"); // from the agent's config.yaml
        Assert.assertNotNull(pill);
        pill.performClick();
        idle(100);
        Assert.assertNotNull(find(d, "Extra high"));
        Assert.assertNull("this model can't stop thinking", find(d, "Answers right away"));
        click(d, "Quick questions");
        Assert.assertNotNull(describedAs(d, "Thinking: Low"));
        Assert.assertEquals("low", Reasoning.picked(a, Agents.DEFAULT, Agents.mainChat(a, Agents.DEFAULT)));
        a.top().composer().mInput.setText("hello there");
        describedAs(d, "Send").performClick();
        idle(1500);
        String sent = null;
        for (String call : new java.util.ArrayList<>(mCalls)) if (call.contains("/chat/stream")) sent = call;
        Assert.assertNotNull(mCalls.toString(), sent);
        Assert.assertTrue(sent, sent.contains("\"effort\":\"low\"") && sent.contains("\"enabled\":true"));
        c.pause().stop().destroy();
    }

    /** What the model thought is in the history, and opens by itself when that is asked for. */
    @Test
    public void thinkingIsInTheHistory() throws Exception {
        org.json.JSONArray rows = new org.json.JSONArray("[{\"role\":\"user\",\"content\":\"hi\",\"timestamp\":100},"
            + "{\"role\":\"assistant\",\"reasoning\":\"First I look.\",\"tool_calls\":[{\"function\":{\"name\":\"terminal\",\"arguments\":\"{}\"}}],\"timestamp\":103},"
            + "{\"role\":\"tool\",\"content\":\"ok\",\"timestamp\":104},"
            + "{\"role\":\"assistant\",\"reasoning_content\":\"Now I know.\",\"content\":\"Done.\",\"timestamp\":106}]");
        java.util.List<ChatScreen.Item> items = ChatScreen.map(rows);
        Assert.assertEquals(3, items.size());
        java.util.List<Runs.Step> steps = items.get(1).steps;
        Assert.assertEquals(3, steps.size());
        Assert.assertTrue(steps.get(0).thinking && "First I look.".equals(steps.get(0).preview));
        Assert.assertEquals("terminal", steps.get(1).tool);
        Assert.assertEquals("ok", steps.get(1).output);
        Assert.assertTrue(steps.get(2).thinking);
        Assert.assertEquals(6000, items.get(1).workMs);
    }

    /** Text from Android's share sheet lands in the main chat's box, unsent. */
    @Test
    public void sharedTextLandsInComposer() throws Exception {
        signedIn();
        android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_SEND)
            .setType("text/plain").putExtra(android.content.Intent.EXTRA_TEXT, "look at this");
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class, i).setup();
        idle(1000);
        TestActivity a = c.get();
        Assert.assertTrue("top is " + a.top(), a.top() instanceof ChatScreen);
        Assert.assertEquals("look at this", editText(a.top().composer().mView).getText().toString().trim());
        c.pause().stop().destroy();
    }

    /** The long-press Terminal shortcut opens the terminal over the chat; back returns to it. */
    @Test
    public void terminalShortcutSitsOverHome() throws Exception {
        signedIn();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class,
            new android.content.Intent("com.termux.app.TERMINAL")).setup();
        idle(1000);
        TestActivity a = c.get();
        Assert.assertTrue("top is " + a.top(), a.onTerminal());
        a.onBackPressed();
        idle(200);
        Assert.assertTrue("top is " + a.top(), a.top() instanceof ChatScreen);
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
        Assert.assertTrue("top is " + a.top(), a.top() instanceof ChatScreen);
        // The round trip from the recording: terminal tab, back to chats, app to background and back.
        a.openTerminal(null);
        idle(200);
        a.onBackPressed();
        idle(200);
        c.pause().stop();
        idle(200);
        c.restart().start().resume();
        idle(2000);
        Assert.assertTrue(a.top() instanceof ChatScreen);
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
        Assert.assertTrue("top is " + a.top(), a.top() instanceof ChatScreen);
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

    /** First run, ChatGPT: device-code sign-in and model pick through `hermes serve`, no terminal. */
    @Test
    public void chatGptSignInIsNative() throws Exception {
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(300);
        TestActivity a = c.get();
        Assert.assertTrue(a.top() instanceof WelcomeScreen);
        click(a.getWindow().getDecorView(), "ChatGPT subscription");
        android.app.Dialog models = waitForDialog("Pick a model", 8000);
        Assert.assertTrue(called("POST /api/providers/oauth/openai-codex/start {}"));
        Assert.assertTrue(called("GET /api/providers/oauth/openai-codex/poll/sid1?wait=20"));
        Assert.assertNotNull("recommended model first", find(models.getWindow().getDecorView(), "Recommended"));
        click(models.getWindow().getDecorView(), "gpt-6.1-terra");
        idle(3000);
        Assert.assertTrue(mCalls.toString(), called("POST /api/model/set {\"scope\":\"main\",\"provider\":\"openai-codex\",\"model\":\"gpt-6.1-terra\"}"));
        Assert.assertTrue("top is " + a.top(), a.top() instanceof ChatScreen);
        Assert.assertFalse("went to the terminal", a.onTerminal());
        c.pause().stop().destroy();
    }

    /** API key: Hermes checks it, saves it with its own writer, then the model list comes from Hermes. */
    @Test
    public void apiKeyIsCheckedAndSaved() throws Exception {
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(300);
        TestActivity a = c.get();
        click(a.getWindow().getDecorView(), "Anthropic");
        idle(200);
        android.app.Dialog keyPanel = org.robolectric.shadows.ShadowDialog.getLatestDialog();
        android.widget.EditText f = editText(keyPanel.getWindow().getDecorView());
        Assert.assertNotNull(f);
        f.setText("sk-ant-test");
        click(keyPanel.getWindow().getDecorView(), "Next");
        android.app.Dialog models = waitForDialog("Pick a model", 8000);
        Assert.assertTrue(mCalls.toString(), called("POST /api/providers/validate {\"key\":\"ANTHROPIC_API_KEY\",\"value\":\"sk-ant-test\"}"));
        Assert.assertTrue(mCalls.toString(), called("PUT /api/env {\"key\":\"ANTHROPIC_API_KEY\",\"value\":\"sk-ant-test\",\"provider_setup\":true}"));
        click(models.getWindow().getDecorView(), "claude-opus-5-5");
        idle(3000);
        Assert.assertTrue(mCalls.toString(), called("POST /api/model/set {\"scope\":\"main\",\"provider\":\"anthropic\",\"model\":\"claude-opus-5-5\"}"));
        Assert.assertTrue("top is " + a.top(), a.top() instanceof ChatScreen);
        c.pause().stop().destroy();
    }

    /** Regression guard for the 0.3.0 blank-chat bug (bare View spacer expanding under AT_MOST). */
    @Test
    public void chatComposerDoesNotCrushTranscript() throws Exception {
        signedIn();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(2000);
        TestActivity a = c.get();
        ChatScreen chat = new ChatScreen(a, Agents.DEFAULT, Agents.mainChat(a, Agents.DEFAULT), null);
        a.setRoot(chat);
        idle(1000);
        android.view.View decor = a.getWindow().getDecorView();
        decor.measure(
            android.view.View.MeasureSpec.makeMeasureSpec(1080, android.view.View.MeasureSpec.EXACTLY),
            android.view.View.MeasureSpec.makeMeasureSpec(2340, android.view.View.MeasureSpec.EXACTLY));
        decor.layout(0, 0, 1080, 2340);
        androidx.recyclerview.widget.RecyclerView rv = findType(chat.view(), androidx.recyclerview.widget.RecyclerView.class);
        Assert.assertNotNull("chat RecyclerView missing", rv);
        Assert.assertTrue("RecyclerView crushed to " + rv.getHeight() + "px", rv.getHeight() > 1000);
        android.view.View comp = chat.composer().mView;
        Assert.assertTrue("Composer stretched to " + comp.getHeight() + "px", comp.getHeight() < 500);
        c.pause().stop().destroy();
    }

    /** Every core management surface opens natively without falling back to the terminal. */
    @Test
    public void nativeScreensNeverOpenTerminal() throws Exception {
        signedIn();
        File notes = new File(mHome, "notes");
        write(new File(notes, "hello.md"), "# Hello\n");
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(1500);
        TestActivity a = c.get();
        a.push(new FilesScreen(a, Agents.DEFAULT, notes));
        idle(300);
        Assert.assertFalse(a.onTerminal());
        a.push(new SkillsScreen(a, Agents.DEFAULT));
        idle(500);
        Assert.assertFalse(a.onTerminal());
        a.push(new RoutinesScreen(a, Agents.DEFAULT));
        idle(500);
        Assert.assertFalse(a.onTerminal());
        a.push(new ChannelsScreen(a, Agents.DEFAULT));
        idle(500);
        Assert.assertFalse(a.onTerminal());
        a.push(new SettingsScreen(a));
        idle(500);
        Assert.assertFalse(a.onTerminal());
        c.pause().stop().destroy();
    }

    @Test
    public void healInstalledSettlesTelemetry() throws Exception {
        signedIn();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(500);
        Lemux.healInstalled(c.get());
        String cfg = Lemux.readText(Agents.config(Agents.DEFAULT));
        Assert.assertNotNull(cfg);
        Assert.assertTrue("missing offer_version: 2 in " + cfg, cfg.contains("offer_version: 2"));
        Assert.assertFalse(Lemux.telemetryEnabled(Agents.config(Agents.DEFAULT)));
        // Opting in stays sticky across subsequent healInstalled calls.
        Assert.assertTrue(Lemux.settleTelemetry(Agents.config(Agents.DEFAULT), true, false));
        Lemux.healInstalled(c.get());
        Assert.assertTrue(Lemux.telemetryEnabled(Agents.config(Agents.DEFAULT)));
        Assert.assertTrue("missing .hushlogin", new File(mHome, ".hushlogin").isFile());
        c.pause().stop().destroy();
    }

    /** Regression guard for the 0.4.0 Bob "Invalid gateway API key" bug. */
    @Test
    public void secondaryProfileGetsOwnApiKeyAndAuthHeader() throws Exception {
        signedIn();
        File bobDir = new File(mHome, ".hermes/profiles/bob");
        Assert.assertTrue(bobDir.mkdirs());
        write(new File(bobDir, ".env"), "# cloned without API_SERVER_KEY\n");
        Assert.assertTrue(Lemux.ensureApiConfig());
        String defaultKey = Lemux.apiKey(Agents.DEFAULT);
        String bobKey = Lemux.apiKey("bob");
        Assert.assertNotNull(defaultKey);
        Assert.assertNotNull(bobKey);
        Assert.assertTrue("bob key too short: " + bobKey, bobKey.length() >= 32);
        Assert.assertNotEquals("bob should have its own key", defaultKey, bobKey);
        Hermes.sessions("bob", 10);
        Assert.assertEquals("Bearer " + bobKey, mAuthHeaders.get("/p/bob/api/sessions"));
    }

    /** Regression guard for the 0.4.0 camera "The camera cannot write here" bug. */
    @Test
    public void cameraFileUriResolvesThroughFileProvider() {
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        File photo = Files.newCameraFile();
        android.net.Uri uri = Files.uri(c.get(), photo);
        Assert.assertNotNull(uri);
        Assert.assertEquals("content", uri.getScheme());
        Assert.assertTrue("unexpected authority: " + uri.getAuthority(), uri.getAuthority().endsWith(".fileprovider"));
        c.pause().stop().destroy();
    }

    /** Grouped model picker deduplicates duplicate model entries and shows provider sections. */
    @Test
    public void modelPickerGroupsAndDeduplicates() throws Exception {
        signedIn();
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(2000);
        TestActivity a = c.get();
        Agents.Agent ag = Agents.get(a, Agents.DEFAULT);
        ModelSetup.pickModel(a, ag, "openai-codex", "gpt-6.1-terra", true, null);
        android.app.Dialog sheet = waitForDialog("Switch model", 6000);
        android.view.View root = sheet.getWindow().getDecorView();
        Assert.assertNotNull(find(root, "CHATGPT"));
        Assert.assertNotNull(find(root, "ANTHROPIC"));
        Assert.assertEquals("gpt-6.2-astra should appear once", 1, countText(root, "gpt-6.2-astra"));
        sheet.dismiss();
        c.pause().stop().destroy();
    }

    /** System files keeps Hermes's 3 identity files (no AGENTS.md), expands dropdowns, and renders Artifacts. */
    @Test
    public void filesScreenDropdownsAndArtifacts() throws Exception {
        signedIn();
        write(new File(mHome, "notes/report.md"), "# Report\n");
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(1500);
        TestActivity a = c.get();
        FilesScreen fs = new FilesScreen(a, Agents.DEFAULT);
        a.push(fs);
        idle(300);
        android.view.View decor = a.getWindow().getDecorView();
        Assert.assertNotNull(find(decor, "SOUL.md"));
        Assert.assertNotNull(find(decor, "MEMORY.md"));
        Assert.assertNotNull(find(decor, "USER.md"));
        Assert.assertNull("should not inject AGENTS.md", find(decor, "AGENTS.md"));
        click(decor, "Workspace (~)");
        idle(200);
        Assert.assertNotNull("dropdown should reveal notes folder", find(decor, "notes"));
        a.push(FilesScreen.artifacts(a, Agents.DEFAULT));
        idle(300);
        Assert.assertNotNull("Artifacts should list report.md", find(a.getWindow().getDecorView(), "report.md"));
        c.pause().stop().destroy();
    }

    /** Cron jobs are visible and manageable directly from the agent's profile. */
    @Test
    public void agentProfileShowsCronInline() throws Exception {
        signedIn();
        write(Agents.jobs(Agents.DEFAULT), "{\"jobs\":[{\"id\":\"j1\",\"name\":\"Morning brief\",\"schedule_display\":\"0 8 * * *\",\"enabled\":true,\"state\":\"active\"}]}");
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        idle(1500);
        TestActivity a = c.get();
        a.push(new AgentScreen(a, Agents.DEFAULT));
        idle(500);
        android.view.View decor = a.getWindow().getDecorView();
        Assert.assertNotNull("CRON section missing", find(decor, "CRON"));
        Assert.assertNotNull("cron job missing inline", find(decor, "Morning brief"));
        c.pause().stop().destroy();
    }

    /** Regression guard for the 0.5.0 fresh-install ENOENT when $HOME didn't exist yet. */
    @Test
    public void runCreatesMissingHomeDir() throws Exception {
        rm(mHome);
        Assert.assertFalse("home should start absent", mHome.exists());
        File sh = new File(mPrefix, "bin/sh");
        write(sh, "#!/bin/sh\nexit 0\n");
        Assert.assertTrue(sh.setExecutable(true));
        ActivityController<TestActivity> c = Robolectric.buildActivity(TestActivity.class).setup();
        final java.util.List<String> lines = new java.util.ArrayList<>();
        int code = Lemux.run(c.get(), "true", lines::add, 5000);
        Assert.assertTrue("Lemux.run should create missing $HOME", mHome.isDirectory());
        Assert.assertEquals("unexpected output: " + lines, 0, code);
        c.pause().stop().destroy();
    }

    private static int countText(android.view.View v, String text) {
        int count = 0;
        if (v instanceof android.widget.TextView && text.contentEquals(((android.widget.TextView) v).getText())) count++;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) count += countText(g.getChildAt(i), text);
        }
        return count;
    }

    private static <T extends android.view.View> T findType(android.view.View v, Class<T> cls) {
        if (cls.isInstance(v)) return cls.cast(v);
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                T found = findType(g.getChildAt(i), cls);
                if (found != null) return found;
            }
        }
        return null;
    }

    private boolean called(String call) {
        synchronized (mCalls) { return mCalls.contains(call); }
    }

    private static android.app.Dialog waitForDialog(String text, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            idle(100);
            android.app.Dialog d = org.robolectric.shadows.ShadowDialog.getLatestDialog();
            if (d != null && d.isShowing() && find(d.getWindow().getDecorView(), text) != null) return d;
        }
        Assert.fail("no dialog showing \"" + text + "\"");
        return null;
    }

    private static android.widget.TextView find(android.view.View v, String text) {
        if (v instanceof android.widget.TextView && text.contentEquals(((android.widget.TextView) v).getText())) return (android.widget.TextView) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.TextView t = find(g.getChildAt(i), text);
                if (t != null) return t;
            }
        }
        return null;
    }

    private static android.widget.EditText editText(android.view.View v) {
        if (v instanceof android.widget.EditText) return (android.widget.EditText) v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.widget.EditText t = editText(g.getChildAt(i));
                if (t != null) return t;
            }
        }
        return null;
    }

    private static android.view.View describedAs(android.view.View v, String description) {
        if (v.getContentDescription() != null && description.contentEquals(v.getContentDescription())) return v;
        if (v instanceof android.view.ViewGroup) {
            android.view.ViewGroup g = (android.view.ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) {
                android.view.View t = describedAs(g.getChildAt(i), description);
                if (t != null) return t;
            }
        }
        return null;
    }

    /** Taps the nearest clickable view holding this text, as a finger would. */
    private static void click(android.view.View root, String text) {
        android.view.View v = find(root, text);
        Assert.assertNotNull("nothing says \"" + text + "\"", v);
        while (v != null && !v.hasOnClickListeners()) v = v.getParent() instanceof android.view.View ? (android.view.View) v.getParent() : null;
        Assert.assertNotNull("\"" + text + "\" isn't clickable", v);
        v.performClick();
        idle(100);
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
