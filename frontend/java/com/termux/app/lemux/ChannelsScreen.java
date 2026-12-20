package com.termux.app.lemux;

import android.app.Dialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.os.Build;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Native messaging gateway setup (Telegram, Discord, Slack, Matrix, Signal, Email, ...).
 *  Driven through `hermes serve` (/api/messaging/platforms); installs missing Python extras
 *  with `hermes-extra` without compiling and restarts the gateway on save. */
final class ChannelsScreen extends Screen {

    private final String mId;
    private LinearLayout mBody;
    private TextView mStatus;
    private List<JSONObject> mPlatforms = new ArrayList<>();
    private boolean mLoading;

    ChannelsScreen(LemuxActivity a, String agentId) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
    }

    @Override
    View build() {
        Agents.Agent ag = Agents.get(a, mId);
        LinearLayout col = Ui.column(a);
        View refresh = iconButton(a, "refresh", false, v -> load());
        refresh.setContentDescription("Refresh");
        col.addView(topBar("Channels", ag.name, refresh), new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(a);
        mBody = Ui.column(a);
        mBody.setPadding(0, 0, 0, dp(32));
        scroll.addView(mBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    @Override
    void onShow() {
        if (mPlatforms.isEmpty()) mPlatforms = fallbackPlatforms();
        render(null);
        load();
    }

    private List<JSONObject> fallbackPlatforms() {
        Map<String, String> env = Lemux.readEnv(Agents.env(mId));
        List<JSONObject> out = new ArrayList<>();
        out.add(fallback("telegram", "Telegram", "Bot token from @BotFather", env,
            "TELEGRAM_BOT_TOKEN", "TELEGRAM_ALLOWED_USERS", "https://t.me/BotFather"));
        out.add(fallback("discord", "Discord", "Discord bot token", env,
            "DISCORD_BOT_TOKEN", "DISCORD_ALLOWED_USERS", "https://discord.com/developers/applications"));
        out.add(fallback("slack", "Slack", "Slack bot and app tokens", env,
            "SLACK_BOT_TOKEN", "SLACK_ALLOWED_USERS", "https://api.slack.com/apps"));
        return out;
    }

    private static JSONObject fallback(String id, String name, String desc, Map<String, String> env,
                                       String tokenKey, String allowKey, String docsUrl) {
        boolean set = env.get(tokenKey) != null && !env.get(tokenKey).isEmpty();
        try {
            JSONArray vars = new JSONArray();
            vars.put(Json.obj("key", tokenKey).put("prompt", name + " bot token").put("description", desc)
                .put("required", true).put("is_set", set).put("is_password", true).put("is_list", false)
                .put("redacted_value", set ? "••••••" : "").put("url", docsUrl));
            String allow = env.get(allowKey);
            vars.put(Json.obj("key", allowKey).put("prompt", "Allowed user IDs").put("description", "Comma-separated user IDs allowed to message the bot")
                .put("required", false).put("is_set", allow != null && !allow.isEmpty()).put("is_password", false)
                .put("is_list", true).put("value", allow == null ? "" : allow));
            return Json.obj("id", id).put("name", name).put("description", desc)
                .put("docs_url", docsUrl).put("enabled", set).put("configured", set)
                .put("state", set ? "configured" : "not_configured").put("env_vars", vars);
        } catch (JSONException e) {
            throw new RuntimeException(e);
        }
    }

    private void load() {
        if (mLoading) return;
        mLoading = true;
        if (mStatus != null) mStatus.setText("Loading channels from Hermes…");
        a.work(() -> {
            List<JSONObject> got = new ArrayList<>();
            String err = null;
            try {
                Backend.ensure(a);
                JSONObject res = Backend.get("/api/messaging/platforms", mId);
                JSONArray arr = res.optJSONArray("platforms");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject p = arr.optJSONObject(i);
                    if (p == null) continue;
                    String pid = Json.str(p, "id");
                    if (pid.isEmpty() || "api_server".equals(pid) || "webhook".equals(pid)) continue;
                    got.add(p);
                }
            } catch (Exception e) {
                err = e.getMessage();
            }
            final List<JSONObject> result = got;
            final String error = err;
            a.ui(() -> {
                mLoading = false;
                if (!result.isEmpty()) mPlatforms = result;
                render(error);
            });
        });
    }

    private void render(String error) {
        if (mBody == null) return;
        mBody.removeAllViews();

        mStatus = Ui.text(a, 13, error != null ? Ui.AMBER : Ui.MUTED,
            error != null ? "Showing saved status (" + error + ")"
                : mLoading ? "Syncing with Hermes…" : "Connect messaging apps so you can reach " + Agents.get(a, mId).name + " anywhere.");
        mStatus.setPadding(dp(20), dp(4), dp(20), dp(6));
        mBody.addView(mStatus);

        List<JSONObject> connected = new ArrayList<>(), available = new ArrayList<>();
        for (JSONObject p : mPlatforms) {
            if (p.optBoolean("configured") || p.optBoolean("enabled")) connected.add(p);
            else available.add(p);
        }

        if (!connected.isEmpty()) {
            mBody.addView(sectionLabel("CONFIGURED"));
            LinearLayout g = group();
            for (JSONObject p : connected) addToGroup(g, platformRow(p));
            addPadded(mBody, g, 0);
        }
        if (!available.isEmpty()) {
            mBody.addView(sectionLabel("AVAILABLE"));
            LinearLayout g = group();
            for (JSONObject p : available) addToGroup(g, platformRow(p));
            addPadded(mBody, g, 0);
        }

        TextView note = Ui.text(a, 13, Ui.FAINT,
            "Tokens stay in this agent's .env on the phone. Lemux installs Telegram, Discord or Slack support automatically without compiling.");
        note.setLineSpacing(0, 1.25f);
        note.setPadding(dp(20), dp(16), dp(20), 0);
        mBody.addView(note);
    }

    private View platformRow(final JSONObject p) {
        String id = Json.str(p, "id");
        String name = Json.str(p, "name").isEmpty() ? id : Json.str(p, "name");
        String state = Json.str(p, "state");
        String badge;
        int badgeColor;
        if ("connected".equals(state) || "running".equals(state) || "ready".equals(state)) {
            badge = "Connected";
            badgeColor = Ui.GREEN;
        } else if ("startup_failed".equals(state) || "error".equals(state) || "fatal".equals(state)) {
            badge = "Error";
            badgeColor = Ui.RED;
        } else if ("pending_restart".equals(state)) {
            badge = "Restarting";
            badgeColor = Ui.AMBER;
        } else if (p.optBoolean("configured")) {
            badge = p.optBoolean("enabled") ? "Configured" : "Disabled";
            badgeColor = p.optBoolean("enabled") ? Ui.TEXT2 : Ui.FAINT;
        } else {
            badge = "Not linked";
            badgeColor = Ui.FAINT;
        }

        LinearLayout row = Ui.row(a);
        row.setPadding(dp(18), dp(13), dp(16), dp(13));
        row.setMinimumHeight(dp(60));
        row.setBackground(Ui.press(a));

        LinearLayout text = Ui.column(a);
        text.addView(Ui.semi(a, 15, Ui.TEXT, name));
        String desc = Json.str(p, "error_message");
        if (desc.isEmpty()) desc = Json.str(p, "description");
        if (!desc.isEmpty()) {
            TextView d = Ui.text(a, 12.5f, !Json.str(p, "error_message").isEmpty() ? Ui.RED : Ui.MUTED, desc);
            d.setSingleLine(true);
            d.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(d);
            Ui.margins(d, 0, dp(2), dp(8), 0);
        }
        row.addView(text, Ui.weight());

        TextView b = Ui.text(a, 12.5f, badgeColor, badge);
        row.addView(b);
        View chev = icon(a, "chevron", Ui.FAINT, 16);
        row.addView(chev);
        Ui.margins(chev, dp(8), 0, 0, 0);
        row.setOnClickListener(v -> edit(p));
        return row;
    }

    private void edit(final JSONObject p) {
        final String id = Json.str(p, "id");
        final String name = Json.str(p, "name").isEmpty() ? id : Json.str(p, "name");
        final JSONArray envVars = p.optJSONArray("env_vars");
        final String docsUrl = Json.str(p, "docs_url");

        LinearLayout body = Sheets.sheetBody(a, name, Json.str(p, "description").isEmpty() ? null : Json.str(p, "description"));
        final Dialog[] dlg = new Dialog[1];

        LinearLayout form = Ui.column(a);
        form.setPadding(dp(20), dp(4), dp(20), dp(8));

        // Enable switch.
        LinearLayout enableRow = Ui.row(a);
        enableRow.setPadding(dp(14), dp(10), dp(12), dp(10));
        enableRow.setBackground(Ui.round(a, Ui.SURFACE2, 12, Ui.BORDER));
        enableRow.addView(Ui.text(a, 15, Ui.TEXT, "Enabled"), Ui.weight());
        final Switch enabledSwitch = new Switch(a);
        boolean startOn = p.optBoolean("enabled") || !p.optBoolean("configured");
        enabledSwitch.setChecked(startOn);
        if (Build.VERSION.SDK_INT >= 23) {
            int[][] states = {{android.R.attr.state_checked}, {}};
            enabledSwitch.setThumbTintList(new ColorStateList(states, new int[]{Ui.ON_ACCENT, Ui.MUTED}));
            enabledSwitch.setTrackTintList(new ColorStateList(states, new int[]{Ui.GREEN, Ui.BG}));
        }
        enableRow.addView(enabledSwitch);
        enableRow.setOnClickListener(v -> enabledSwitch.toggle());
        form.addView(enableRow, Ui.match());

        final Map<String, EditText> inputs = new LinkedHashMap<>();
        final Map<String, Boolean> isListMap = new LinkedHashMap<>();
        String linkUrl = docsUrl;
        for (int i = 0; envVars != null && i < envVars.length(); i++) {
            JSONObject v = envVars.optJSONObject(i);
            if (v == null) continue;
            if (v.optBoolean("advanced", false) && !v.optBoolean("required", false)) continue;
            String key = Json.str(v, "key");
            if (key.isEmpty()) continue;
            if (linkUrl.isEmpty() && !Json.str(v, "url").isEmpty()) linkUrl = Json.str(v, "url");
            String prompt = Json.str(v, "prompt").isEmpty() ? key : Json.str(v, "prompt");
            boolean isPassword = v.optBoolean("is_password", false);
            boolean isSet = v.optBoolean("is_set", false);
            boolean isList = v.optBoolean("is_list", false);

            TextView lbl = Ui.text(a, 12.5f, Ui.TEXT2, prompt + (v.optBoolean("required") ? " *" : ""));
            form.addView(lbl);
            Ui.margins(lbl, dp(2), dp(14), 0, dp(4));

            String hint = isPassword && isSet ? "Saved (" + Json.str(v, "redacted_value") + ") — leave blank to keep"
                : Json.str(v, "description").isEmpty() ? key : Json.str(v, "description");
            EditText f = Sheets.field(a, hint, isPassword);
            if (!isPassword) f.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            if (isList && !Json.str(v, "value").isEmpty()) f.setText(Json.str(v, "value"));
            form.addView(f, Ui.match());
            inputs.put(key, f);
            isListMap.put(key, isList);
        }

        if (!linkUrl.isEmpty()) {
            final String url = linkUrl;
            TextView guide = Ui.text(a, 13, Ui.TEXT2, "Open " + name + " setup guide ↗");
            guide.setPadding(dp(2), dp(14), dp(2), dp(4));
            guide.setOnClickListener(v -> {
                try {
                    a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                } catch (Exception e) {
                    a.toast("Couldn't open link: " + url);
                }
            });
            form.addView(guide);
        }

        MaxHeightScroll scroll = new MaxHeightScroll(a, 0.58f);
        scroll.addView(form);
        body.addView(scroll, Ui.match());

        LinearLayout buttons = Ui.row(a);
        buttons.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        buttons.setPadding(dp(20), dp(12), dp(20), dp(6));
        TextView testBtn = Ui.button(a, "Save & test", false);
        TextView saveBtn = Ui.button(a, "Save", true);
        testBtn.setOnClickListener(v -> {
            dlg[0].dismiss();
            save(id, name, enabledSwitch.isChecked(), inputs, isListMap, true);
        });
        saveBtn.setOnClickListener(v -> {
            dlg[0].dismiss();
            save(id, name, enabledSwitch.isChecked(), inputs, isListMap, false);
        });
        buttons.addView(testBtn);
        buttons.addView(saveBtn);
        Ui.margins(saveBtn, dp(10), 0, 0, 0);
        body.addView(buttons, Ui.match());

        dlg[0] = Sheets.sheet(body);
        dlg[0].show();
    }

    private void save(final String id, final String name, final boolean enabled,
                      final Map<String, EditText> inputs, final Map<String, Boolean> isListMap, final boolean testAfter) {
        final JSONObject envUpdates = new JSONObject();
        final JSONArray clearEnv = new JSONArray();
        for (Map.Entry<String, EditText> e : inputs.entrySet()) {
            String key = e.getKey();
            String val = e.getValue().getText().toString().trim();
            boolean isList = Boolean.TRUE.equals(isListMap.get(key));
            if (!val.isEmpty()) Json.put(envUpdates, key, val);
            else if (isList) clearEnv.put(key);
        }
        final ModelSetup.Busy busy = new ModelSetup.Busy(a, "Saving " + name,
            enabled ? "Configuring channel and checking runtime support…" : "Saving changes…", null);
        a.work(() -> {
            String err = null, info = null;
            try {
                if (enabled && ("telegram".equals(id) || "discord".equals(id) || "slack".equals(id))) {
                    String extraCheck = extraImport(id);
                    if (extraCheck != null && Lemux.installed()) {
                        int has = Lemux.run(a,
                            "\"$PREFIX/lib/hermes-agent/venv/bin/python\" -c \"import " + extraCheck + "\"",
                            null, 20_000);
                        if (has != 0) {
                            a.ui(() -> a.toast("Installing " + name + " support…"));
                            Lemux.run(a, "hermes-extra " + Lemux.q(id), null, 8 * 60_000);
                        }
                    }
                }
                Backend.ensure(a);
                JSONObject body = new JSONObject();
                body.put("enabled", enabled);
                body.put("env", envUpdates);
                if (clearEnv.length() > 0) body.put("clear_env", clearEnv);
                body.put("profile", mId);
                Backend.call("PUT", "/api/messaging/platforms/" + Hermes.enc(id), mId, body, 45_000);
                if (testAfter) {
                    try {
                        JSONObject t = Backend.post("/api/messaging/platforms/" + Hermes.enc(id) + "/test", mId, new JSONObject());
                        info = t.optBoolean("ok", true)
                            ? Json.str(t, "message").isEmpty() ? name + " test passed" : Json.str(t, "message")
                            : Json.str(t, "error").isEmpty() ? name + " test failed" : Json.str(t, "error");
                    } catch (Exception te) {
                        info = "Saved, but test failed: " + te.getMessage();
                    }
                } else {
                    info = name + " saved. Restarting Hermes…";
                }
                Gateway.get().ensure(a, true);
            } catch (Exception e) {
                err = e.getMessage();
            }
            final String error = err, msg = info;
            a.ui(() -> {
                busy.close();
                if (error != null) a.toast(error);
                else if (msg != null) a.toast(msg);
                load();
            });
        });
    }

    private static String extraImport(String id) {
        String low = id.toLowerCase(Locale.US);
        if ("telegram".equals(low)) return "telegram";
        if ("discord".equals(low)) return "discord";
        if ("slack".equals(low)) return "slack_bolt";
        return null;
    }
}
