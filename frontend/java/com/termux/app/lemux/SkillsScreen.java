package com.termux.app.lemux;

import android.app.Dialog;
import android.content.res.ColorStateList;
import android.os.Build;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Native skills manager and Skills Hub browser. Paints installed skills immediately from disk,
 *  then syncs enable/disable state with `hermes serve`. macOS/iOS-only skills are tucked into a
 *  collapsed section at the bottom on Android. */
final class SkillsScreen extends Screen {

    private static final String[] APPLE_NAMES = {
        "apple-notes", "apple-reminders", "findmy", "imessage", "apple-mail", "apple-calendar",
        "things-mac", "bear-notes", "safari", "shortcuts"
    };

    private final String mId;
    private boolean mDiscover, mShowApple, mLoadingInstalled, mLoadingHub;
    private String mFilter = "", mHubQuery = "";
    private TextView mInstalledTab, mDiscoverTab;
    private EditText mSearch;
    private LinearLayout mBody;
    private List<JSONObject> mInstalled = new ArrayList<>();
    private List<JSONObject> mOfficial = new ArrayList<>();
    private List<JSONObject> mHubResults = new ArrayList<>();
    private final Map<String, File> mDiskPaths = new LinkedHashMap<>();

    SkillsScreen(LemuxActivity a, String agentId) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
    }

    @Override
    View build() {
        Agents.Agent ag = Agents.get(a, mId);
        LinearLayout col = Ui.column(a);
        View plus = iconButton(a, "plus", false, v -> createSkill());
        plus.setContentDescription("New skill");
        col.addView(topBar("Skills", ag.name, plus), new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout tabs = Ui.row(a);
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabs.setBackground(Ui.round(a, Ui.SURFACE, 12, 0));
        mInstalledTab = tab("Installed", false);
        mDiscoverTab = tab("Discover", true);
        tabs.addView(mInstalledTab, Ui.weight());
        tabs.addView(mDiscoverTab, Ui.weight());
        addPadded(col, tabs, 6);

        mSearch = Sheets.field(a, "Filter skills", false);
        mSearch.setTextSize(14);
        mSearch.setPadding(dp(14), dp(10), dp(14), dp(10));
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                String q = s.toString().trim();
                if (mDiscover) mHubQuery = q;
                else mFilter = q.toLowerCase(Locale.ROOT);
                render();
            }
        });
        LinearLayout searchWrap = Ui.row(a);
        searchWrap.setPadding(dp(16), dp(10), dp(16), dp(4));
        searchWrap.addView(mSearch, Ui.weight());
        TextView go = Ui.text(a, 13, Ui.TEXT, "Search");
        go.setTypeface(Ui.MEDIUM);
        go.setPadding(dp(12), dp(10), dp(12), dp(10));
        go.setBackground(Ui.ripple(a, Ui.SURFACE2, 12, Ui.BORDER));
        go.setOnClickListener(v -> {
            if (mDiscover) searchHub();
            else render();
        });
        go.setTag("go");
        searchWrap.addView(go);
        Ui.margins(go, dp(8), 0, 0, 0);
        col.addView(searchWrap, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(a);
        mBody = Ui.column(a);
        mBody.setPadding(0, 0, 0, dp(32));
        scroll.addView(mBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    private TextView tab(String label, final boolean discover) {
        TextView t = Ui.text(a, 14, Ui.MUTED, label);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(8));
        t.setOnClickListener(v -> {
            if (mDiscover == discover) return;
            mDiscover = discover;
            mSearch.setText(mDiscover ? mHubQuery : mFilter);
            mSearch.setHint(mDiscover ? "Search Skills Hub…" : "Filter installed skills");
            render();
            if (mDiscover && mOfficial.isEmpty()) loadOfficial();
        });
        return t;
    }

    @Override
    void onShow() {
        loadDisk();
        render();
        loadInstalled();
    }

    private void loadDisk() {
        mDiskPaths.clear();
        List<File> found = new ArrayList<>();
        collect(Agents.skills(mId), 0, found);
        File bundled = new File(Lemux.prefix(), "lib/hermes-agent/app/skills");
        if (bundled.isDirectory()) collect(bundled, 0, found);
        List<JSONObject> rows = new ArrayList<>();
        for (File md : found) {
            String name = md.getParentFile().getName();
            if (mDiskPaths.containsKey(name)) continue;
            mDiskPaths.put(name, md);
            String cat = md.getParentFile().getParentFile() == null ? "" : md.getParentFile().getParentFile().getName();
            if ("skills".equals(cat)) cat = "general";
            JSONObject row = Json.obj("name", name);
            Json.put(row, "category", cat);
            Json.put(row, "description", frontmatterDesc(md));
            Json.put(row, "enabled", true);
            Json.put(row, "provenance", md.getPath().contains("/app/skills") ? "bundled" : "agent");
            rows.add(row);
        }
        if (mInstalled.isEmpty()) mInstalled = rows;
    }

    private static void collect(File dir, int depth, List<File> out) {
        File[] kids = dir.listFiles();
        if (kids == null || depth > 3) return;
        Arrays.sort(kids, (x, y) -> x.getName().compareToIgnoreCase(y.getName()));
        for (File k : kids) {
            if (!k.isDirectory() || k.getName().startsWith(".")) continue;
            File md = new File(k, "SKILL.md");
            if (md.isFile()) out.add(md);
            else collect(k, depth + 1, out);
        }
    }

    private static String frontmatterDesc(File md) {
        String text = Lemux.readText(md);
        if (text == null) return "";
        String[] lines = text.split("\n", 40);
        for (String l : lines) {
            String t = l.trim();
            if (t.startsWith("description:")) {
                String v = t.substring(12).trim();
                if (v.length() >= 2 && (v.startsWith("\"") && v.endsWith("\"") || v.startsWith("'") && v.endsWith("'")))
                    v = v.substring(1, v.length() - 1);
                return v;
            }
        }
        return "";
    }

    private void loadInstalled() {
        if (mLoadingInstalled) return;
        mLoadingInstalled = true;
        a.work(() -> {
            List<JSONObject> got = new ArrayList<>();
            try {
                Backend.ensure(a);
                JSONObject res = Backend.get("/api/skills", mId);
                JSONArray arr = res.optJSONArray("items");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject s = arr.optJSONObject(i);
                    if (s != null) got.add(s);
                }
            } catch (Exception ignored) {
                try {
                    JSONArray arr = Hermes.skills(mId);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject s = arr.optJSONObject(i);
                        if (s != null) got.add(s);
                    }
                } catch (Exception alsoIgnored) {}
            }
            final List<JSONObject> result = got;
            a.ui(() -> {
                mLoadingInstalled = false;
                if (!result.isEmpty()) mInstalled = result;
                render();
            });
        });
    }

    private void loadOfficial() {
        if (mLoadingHub) return;
        mLoadingHub = true;
        render();
        a.work(() -> {
            List<JSONObject> got = new ArrayList<>();
            String err = null;
            try {
                Backend.ensure(a);
                JSONObject res = Backend.get("/api/skills/hub/official", mId);
                JSONArray arr = res.optJSONArray("skills");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject s = arr.optJSONObject(i);
                    if (s != null) got.add(s);
                }
            } catch (Exception e) { err = e.getMessage(); }
            final List<JSONObject> result = got;
            final String error = err;
            a.ui(() -> {
                mLoadingHub = false;
                mOfficial = result;
                if (error != null) a.toast("Couldn't load catalog: " + error);
                render();
            });
        });
    }

    private void searchHub() {
        final String q = mSearch.getText().toString().trim();
        mHubQuery = q;
        if (q.isEmpty()) { mHubResults.clear(); render(); return; }
        mLoadingHub = true;
        render();
        a.work(() -> {
            List<JSONObject> got = new ArrayList<>();
            String err = null;
            try {
                Backend.ensure(a);
                JSONObject res = Backend.get("/api/skills/hub/search?q=" + Hermes.enc(q) + "&limit=25", mId);
                JSONArray arr = res.optJSONArray("results");
                for (int i = 0; arr != null && i < arr.length(); i++) {
                    JSONObject s = arr.optJSONObject(i);
                    if (s != null) got.add(s);
                }
            } catch (Exception e) { err = e.getMessage(); }
            final List<JSONObject> result = got;
            final String error = err;
            a.ui(() -> {
                mLoadingHub = false;
                mHubResults = result;
                if (error != null) a.toast("Search failed: " + error);
                render();
            });
        });
    }

    private void render() {
        if (mBody == null) return;
        mInstalledTab.setTextColor(mDiscover ? Ui.MUTED : Ui.TEXT);
        mInstalledTab.setTypeface(mDiscover ? Ui.SANS : Ui.SEMI);
        mInstalledTab.setBackground(mDiscover ? null : Ui.round(a, Ui.SURFACE2, 10, 0));
        mDiscoverTab.setTextColor(mDiscover ? Ui.TEXT : Ui.MUTED);
        mDiscoverTab.setTypeface(mDiscover ? Ui.SEMI : Ui.SANS);
        mDiscoverTab.setBackground(mDiscover ? Ui.round(a, Ui.SURFACE2, 10, 0) : null);
        View goBtn = mSearch.getParent() instanceof View ? ((View) mSearch.getParent()).findViewWithTag("go") : null;
        if (goBtn != null) goBtn.setVisibility(mDiscover ? View.VISIBLE : View.GONE);

        mBody.removeAllViews();
        if (mDiscover) renderDiscover();
        else renderInstalled();
    }

    private static boolean isAppleSkill(JSONObject s) {
        String cat = Json.str(s, "category").toLowerCase(Locale.US);
        String name = Json.str(s, "name").toLowerCase(Locale.US);
        if (cat.contains("apple") || cat.contains("macos")) return true;
        for (String a : APPLE_NAMES) if (name.equals(a)) return true;
        return false;
    }

    private void renderInstalled() {
        List<JSONObject> normal = new ArrayList<>(), apple = new ArrayList<>();
        for (JSONObject s : mInstalled) {
            String name = Json.str(s, "name");
            String desc = Json.str(s, "description");
            if (!mFilter.isEmpty()
                && !name.toLowerCase(Locale.ROOT).contains(mFilter)
                && !desc.toLowerCase(Locale.ROOT).contains(mFilter)) continue;
            if (isAppleSkill(s)) apple.add(s);
            else normal.add(s);
        }
        Collections.sort(normal, (x, y) -> Json.str(x, "name").compareToIgnoreCase(Json.str(y, "name")));
        Collections.sort(apple, (x, y) -> Json.str(x, "name").compareToIgnoreCase(Json.str(y, "name")));

        if (normal.isEmpty() && apple.isEmpty()) {
            TextView empty = Ui.text(a, 14, Ui.MUTED, mFilter.isEmpty()
                ? "No skills yet. Tap + to write one, or switch to Discover."
                : "No skills match \"" + mFilter + "\".");
            empty.setPadding(dp(20), dp(24), dp(20), dp(12));
            mBody.addView(empty);
            return;
        }
        if (!normal.isEmpty()) {
            mBody.addView(sectionLabel("INSTALLED (" + normal.size() + ")"));
            LinearLayout g = group();
            for (JSONObject s : normal) addToGroup(g, installedRow(s));
            addPadded(mBody, g, 0);
        }
        if (!apple.isEmpty()) {
            LinearLayout head = Ui.row(a);
            head.setPadding(dp(20), dp(22), dp(20), dp(8));
            head.setBackground(Ui.press(a));
            TextView lbl = Ui.text(a, 13, Ui.FAINT, "MACOS / IOS ONLY (" + apple.size() + ")");
            lbl.setLetterSpacing(0.08f);
            head.addView(lbl, Ui.weight());
            head.addView(icon(a, mShowApple ? "down" : "chevron", Ui.FAINT, 14));
            head.setOnClickListener(v -> { mShowApple = !mShowApple; render(); });
            mBody.addView(head);
            if (mShowApple) {
                LinearLayout g = group();
                for (JSONObject s : apple) addToGroup(g, installedRow(s));
                addPadded(mBody, g, 0);
            }
        }
    }

    private View installedRow(final JSONObject s) {
        final String name = Json.str(s, "name");
        final boolean enabled = s.optBoolean("enabled", true);
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(18), dp(12), dp(14), dp(12));
        row.setMinimumHeight(dp(60));
        row.setBackground(Ui.press(a));

        LinearLayout text = Ui.column(a);
        TextView n = Ui.semi(a, 15, enabled ? Ui.TEXT : Ui.FAINT, name);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(n);
        String sub = Json.str(s, "description");
        if (sub.isEmpty()) sub = Json.str(s, "category");
        if (!sub.isEmpty()) {
            TextView d = Ui.text(a, 12.5f, Ui.MUTED, sub);
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(d);
            Ui.margins(d, 0, dp(2), dp(10), 0);
        }
        row.addView(text, Ui.weight());

        final Switch sw = new Switch(a);
        sw.setChecked(enabled);
        if (Build.VERSION.SDK_INT >= 23) {
            int[][] states = {{android.R.attr.state_checked}, {}};
            sw.setThumbTintList(new ColorStateList(states, new int[]{Ui.ON_ACCENT, Ui.MUTED}));
            sw.setTrackTintList(new ColorStateList(states, new int[]{Ui.GREEN, Ui.SURFACE2}));
        }
        sw.setOnCheckedChangeListener((b, on) -> toggleSkill(s, on));
        row.addView(sw);
        row.setOnClickListener(v -> openSkill(name));
        return row;
    }

    private void toggleSkill(final JSONObject s, final boolean on) {
        final String name = Json.str(s, "name");
        Json.put(s, "enabled", on);
        a.work(() -> {
            String err = null;
            try {
                Backend.ensure(a);
                Backend.call("PUT", "/api/skills/toggle", mId,
                    Json.obj("name", name).put("enabled", on).put("profile", mId), 20_000);
            } catch (Exception e) { err = e.getMessage(); }
            final String error = err;
            if (error != null) a.ui(() -> {
                Json.put(s, "enabled", !on);
                a.toast(error);
                render();
            });
        });
    }

    private void openSkill(final String name) {
        File disk = mDiskPaths.get(name);
        if (disk != null && disk.isFile()) {
            a.push(new FileEditScreen(a, mId, disk, name,
                "The instructions " + Agents.get(a, mId).name + " follows for this skill.", FileEditScreen.OTHER));
            return;
        }
        a.work(() -> {
            String path = null, err = null;
            try {
                Backend.ensure(a);
                JSONObject r = Backend.get("/api/skills/content?name=" + Hermes.enc(name), mId);
                path = Json.str(r, "path");
            } catch (Exception e) { err = e.getMessage(); }
            final String p = path, error = err;
            a.ui(() -> {
                if (p != null && new File(p).isFile()) {
                    a.push(new FileEditScreen(a, mId, new File(p), name,
                        "The instructions " + Agents.get(a, mId).name + " follows for this skill.", FileEditScreen.OTHER));
                } else {
                    a.toast(error == null ? "Skill file not found" : error);
                }
            });
        });
    }

    private void renderDiscover() {
        if (mLoadingHub) {
            LinearLayout wait = Ui.row(a);
            wait.setGravity(Gravity.CENTER);
            wait.setPadding(0, dp(32), 0, dp(32));
            wait.addView(new BotView.Spinner(a, Ui.MUTED), new LinearLayout.LayoutParams(dp(22), dp(22)));
            TextView t = Ui.text(a, 14, Ui.MUTED, mHubQuery.isEmpty() ? "Loading official catalog…" : "Searching Skills Hub…");
            wait.addView(t);
            Ui.margins(t, dp(10), 0, 0, 0);
            mBody.addView(wait);
            return;
        }
        List<JSONObject> list = mHubQuery.isEmpty() ? mOfficial : mHubResults;
        if (list.isEmpty()) {
            TextView empty = Ui.text(a, 14, Ui.MUTED, mHubQuery.isEmpty()
                ? "Type a keyword above and tap Search to browse the Skills Hub."
                : "No skills found for \"" + mHubQuery + "\".");
            empty.setPadding(dp(20), dp(24), dp(20), dp(12));
            mBody.addView(empty);
            return;
        }
        mBody.addView(sectionLabel(mHubQuery.isEmpty() ? "OFFICIAL CATALOG" : "SEARCH RESULTS"));
        LinearLayout g = group();
        for (JSONObject s : list) addToGroup(g, hubRow(s));
        addPadded(mBody, g, 0);
    }

    private View hubRow(final JSONObject s) {
        final String name = Json.str(s, "name");
        final String ident = Json.str(s, "identifier");
        final boolean installed = s.optBoolean("installed", false);
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(18), dp(12), dp(16), dp(12));
        row.setMinimumHeight(dp(60));
        row.setBackground(Ui.press(a));

        LinearLayout text = Ui.column(a);
        text.addView(Ui.semi(a, 15, Ui.TEXT, name.isEmpty() ? ident : name));
        String desc = Json.str(s, "description");
        if (!desc.isEmpty()) {
            TextView d = Ui.text(a, 12.5f, Ui.MUTED, desc);
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            text.addView(d);
            Ui.margins(d, 0, dp(2), dp(10), 0);
        }
        row.addView(text, Ui.weight());

        TextView action = Ui.text(a, 12, installed ? Ui.MUTED : Ui.ON_ACCENT, installed ? "Installed" : "Install");
        action.setTypeface(Ui.MEDIUM);
        action.setPadding(dp(12), dp(6), dp(12), dp(6));
        action.setBackground(Ui.ripple(a, installed ? Ui.SURFACE2 : Ui.ACCENT, 14, installed ? Ui.BORDER : 0));
        action.setOnClickListener(v -> {
            if (installed) hubUninstall(name, s);
            else hubInstall(ident, name, s);
        });
        row.addView(action);
        row.setOnClickListener(v -> previewHub(ident, name, installed, s));
        return row;
    }

    private void previewHub(final String ident, final String name, final boolean installed, final JSONObject s) {
        final ModelSetup.Busy b = new ModelSetup.Busy(a, name, "Loading skill preview…", null);
        a.work(() -> {
            String md = null, err = null;
            try {
                Backend.ensure(a);
                JSONObject r = Backend.get("/api/skills/hub/preview?identifier=" + Hermes.enc(ident), mId);
                md = Json.str(r, "content");
                if (md.isEmpty()) md = Json.str(r, "skill_md");
            } catch (Exception e) { err = e.getMessage(); }
            final String content = md, error = err;
            a.ui(() -> {
                b.close();
                if (error != null) { a.toast(error); return; }
                MaxHeightScroll sc = new MaxHeightScroll(a, dp(360));
                sc.setBackground(Ui.round(a, Ui.CODE_BG, 12, 0));
                TextView t = Ui.mono(a, 12, Ui.TEXT2);
                t.setText(content == null || content.isEmpty() ? "(No SKILL.md preview available)" : content);
                t.setTextIsSelectable(true);
                t.setPadding(dp(12), dp(10), dp(12), dp(10));
                sc.addView(t, new FrameLayout.LayoutParams(MATCH, WRAP));
                Sheets.panel(a, name, ident, sc,
                    installed ? "Uninstall" : "Install",
                    () -> { if (installed) hubUninstall(name, s); else hubInstall(ident, name, s); },
                    "Close", null).show();
            });
        });
    }

    private void hubInstall(final String ident, final String name, final JSONObject s) {
        a.toast("Installing " + name + "…");
        a.work(() -> {
            String err = null;
            try {
                Backend.ensure(a);
                Backend.post("/api/skills/hub/install", mId, Json.obj("identifier", ident).put("profile", mId));
            } catch (Exception e) { err = e.getMessage(); }
            final String error = err;
            a.ui(() -> {
                if (error != null) { a.toast(error); return; }
                Json.put(s, "installed", true);
                a.toast("Installed " + name);
                loadInstalled();
                render();
            });
        });
    }

    private void hubUninstall(final String name, final JSONObject s) {
        Sheets.panel(a, "Remove " + name + "?", "Removes it from " + Agents.get(a, mId).name + "'s skills.",
            null, "Remove", () -> a.work(() -> {
                String err = null;
                try {
                    Backend.ensure(a);
                    Backend.post("/api/skills/hub/uninstall", mId, Json.obj("name", name).put("profile", mId));
                } catch (Exception e) { err = e.getMessage(); }
                final String error = err;
                a.ui(() -> {
                    if (error != null) { a.toast(error); return; }
                    Json.put(s, "installed", false);
                    a.toast("Removed " + name);
                    loadInstalled();
                    render();
                });
            }), null, null).show();
    }

    private void createSkill() {
        final LinearLayout form = Ui.column(a);
        final EditText name = Sheets.field(a, "Skill name (e.g. standup-notes)", false);
        final EditText desc = Sheets.field(a, "What this skill teaches the agent", false);
        desc.setSingleLine(false);
        desc.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        desc.setMinLines(2);
        form.addView(name, Ui.match());
        form.addView(desc, Ui.match());
        Ui.margins(desc, 0, dp(8), 0, 0);
        Sheets.panel(a, "New skill", "Creates a SKILL.md you can edit right away.", form, "Create", () -> {
            final String raw = name.getText().toString().trim();
            final String slug = raw.toLowerCase(Locale.US).replaceAll("[^a-z0-9_-]+", "-").replaceAll("^-+|-+$", "");
            if (slug.isEmpty()) { a.toast("Give the skill a name first"); return; }
            final String dText = desc.getText().toString().trim();
            final String content = "---\nname: " + slug + "\ndescription: " + (dText.isEmpty() ? raw : dText) + "\n---\n\n# " + raw + "\n\n";
            a.work(() -> {
                File out = new File(Agents.skills(mId), slug + "/SKILL.md");
                boolean ok = false;
                try {
                    Backend.ensure(a);
                    Backend.post("/api/skills", mId, Json.obj("name", slug).put("content", content).put("profile", mId));
                    ok = true;
                } catch (Exception ignored) {
                    ok = Lemux.writeText(out, content);
                }
                final boolean created = ok;
                final File target = out;
                a.ui(() -> {
                    if (!created) { a.toast("Couldn't create skill"); return; }
                    loadDisk();
                    loadInstalled();
                    if (target.isFile()) {
                        a.push(new FileEditScreen(a, mId, target, slug,
                            "The instructions " + Agents.get(a, mId).name + " follows for this skill.", FileEditScreen.OTHER));
                    }
                });
            });
        }, null, null).show();
    }
}
