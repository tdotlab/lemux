package com.termux.app.lemux;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/** Left slide-in drawer for a chat: switch agents, jump to the agent's primary chat,
 *  quick surfaces (Profile, Files, Artifacts, Terminal), and searchable side chats. */
final class ChatDrawer {

    interface Host {
        void openPrimary(String agentId);
        void openSide(String agentId, String sessionId);
        void newSide(String agentId);
        void branchCurrent();
        void refreshSessions();
        boolean canBranch();
    }

    private ChatDrawer() {}

    static void show(final LemuxActivity a, final String agentId, final String currentSession,
                     final boolean isMain, final List<JSONObject> recent, final Host host) {
        final Agents.Agent currentAgent = Agents.get(a, agentId);
        final String mainId = Agents.mainChat(a, agentId);
        final int drawerBg = 0xFF111113;

        LinearLayout root = Ui.column(a);
        root.setBackgroundColor(drawerBg);
        root.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 12));
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0, Ui.dp(a, 10) + insets.getSystemWindowInsetTop(), 0, Ui.dp(a, 12) + insets.getSystemWindowInsetBottom());
            return insets;
        });

        final Dialog[] d = new Dialog[1];

        // Top row: agent switcher chips + "All agents" home button.
        LinearLayout top = Ui.row(a);
        top.setPadding(Ui.dp(a, 14), Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 8));
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        hs.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout agentsRow = Ui.row(a);
        List<Agents.Agent> all = Agents.list(a);
        for (final Agents.Agent ag : all) {
            boolean active = ag.id.equals(agentId);
            LinearLayout pill = Ui.row(a);
            pill.setPadding(Ui.dp(a, 6), Ui.dp(a, 4), Ui.dp(a, 12), Ui.dp(a, 4));
            pill.setBackground(active
                ? Ui.round(a, Ui.SURFACE2, 18, Ui.BORDER)
                : Ui.ripple(a, 0, 18, 0));
            BotView b = new BotView(a);
            b.set(ag.shape, ag.color);
            b.setHops(false);
            pill.addView(b, new LinearLayout.LayoutParams(Ui.dp(a, 24), Ui.dp(a, 24)));
            TextView n = Ui.text(a, 13, active ? Ui.TEXT : Ui.MUTED, ag.name);
            if (active) n.setTypeface(Ui.SEMI);
            n.setSingleLine(true);
            pill.addView(n);
            Ui.margins(n, Ui.dp(a, 6), 0, 0, 0);
            if (!active && (Runs.running(ag.id) > 0 || hasUnread(a, ag.id))) {
                View dot = new View(a);
                dot.setBackground(Ui.round(a, ag.color, 3, 0));
                pill.addView(dot, new LinearLayout.LayoutParams(Ui.dp(a, 6), Ui.dp(a, 6)));
                Ui.margins(dot, Ui.dp(a, 6), 0, 0, 0);
            }
            pill.setOnClickListener(v -> {
                d[0].dismiss();
                if (!active) host.openPrimary(ag.id);
            });
            agentsRow.addView(pill);
            Ui.margins(pill, 0, 0, Ui.dp(a, 6), 0);
        }
        TextView addAgent = Ui.text(a, 14, Ui.MUTED, "+");
        addAgent.setGravity(Gravity.CENTER);
        addAgent.setBackground(Ui.dashed(a, 16));
        addAgent.setContentDescription("New agent");
        addAgent.setOnClickListener(v -> { d[0].dismiss(); a.push(new CreateScreen(a)); });
        agentsRow.addView(addAgent, new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 32)));
        hs.addView(agentsRow);
        top.addView(hs, Ui.weight());

        View settingsBtn = Screen.iconButton(a, "sliders", false, v -> {
            d[0].dismiss();
            a.push(new SettingsScreen(a));
        });
        settingsBtn.setContentDescription("Settings");
        top.addView(settingsBtn);
        root.addView(top, Ui.match());

        View div = new View(a);
        div.setBackgroundColor(Ui.BORDER);
        root.addView(div, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Ui.dp(a, 1)));

        // Scrollable content.
        ScrollView scroll = new ScrollView(a);
        LinearLayout body = Ui.column(a);
        body.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 16));
        scroll.addView(body, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        final String homeId = Agents.homeAgent(a);
        final boolean isHomeAgent = agentId.equals(homeId);
        if (!isHomeAgent) {
            final Agents.Agent homeAgent = Agents.get(a, homeId);
            LinearLayout goHomeRow = Ui.row(a);
            goHomeRow.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
            goHomeRow.setBackground(Ui.ripple(a, Ui.SURFACE, 12, Ui.BORDER));
            goHomeRow.addView(Screen.icon(a, "back", Ui.TEXT2, 15));
            TextView gh = Ui.text(a, 13, Ui.TEXT, "Back to Home · " + homeAgent.name);
            gh.setTypeface(Ui.MEDIUM);
            goHomeRow.addView(gh, Ui.weight());
            Ui.margins(gh, dp(a, 6), 0, 0, 0);
            goHomeRow.setOnClickListener(v -> { d[0].dismiss(); host.openPrimary(homeId); });
            body.addView(goHomeRow, Ui.match());
            Ui.margins(goHomeRow, 0, 0, 0, Ui.dp(a, 10));
        }

        // Primary conversation card.
        LinearLayout primary = Ui.row(a);
        primary.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 14), Ui.dp(a, 12));
        primary.setBackground(isMain
            ? Ui.round(a, Ui.SURFACE2, 16, Ui.BORDER)
            : Ui.ripple(a, Ui.SURFACE, 16, Ui.BORDER));
        BotView pBot = new BotView(a);
        pBot.set(currentAgent.shape, currentAgent.color);
        pBot.setHops(false);
        primary.addView(pBot, new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 34)));
        LinearLayout pCol = Ui.column(a);
        LinearLayout pTitleRow = Ui.row(a);
        TextView pTitle = Ui.semi(a, 15, Ui.TEXT, "Chat with " + currentAgent.name);
        pTitle.setSingleLine(true);
        pTitle.setEllipsize(TextUtils.TruncateAt.END);
        pTitleRow.addView(pTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (isHomeAgent) {
            TextView homeTag = Ui.text(a, 10, Ui.FAINT, "HOME");
            homeTag.setLetterSpacing(0.08f);
            homeTag.setPadding(Ui.dp(a, 6), Ui.dp(a, 2), Ui.dp(a, 6), Ui.dp(a, 2));
            homeTag.setBackground(Ui.round(a, Ui.BG, 6, Ui.BORDER));
            pTitleRow.addView(homeTag);
            Ui.margins(homeTag, Ui.dp(a, 8), 0, 0, 0);
        }
        pCol.addView(pTitleRow);
        boolean mainLive = Runs.isRunning(agentId, mainId);
        TextView pSub = Ui.text(a, 12, mainLive ? currentAgent.color : Ui.MUTED,
            mainLive ? "Working right now…" : "Main chat · ongoing memory");
        pSub.setSingleLine(true);
        pCol.addView(pSub);
        Ui.margins(pSub, 0, Ui.dp(a, 2), 0, 0);
        primary.addView(pCol, Ui.weight());
        Ui.margins(pCol, Ui.dp(a, 10), 0, Ui.dp(a, 6), 0);
        if (!isMain && Runs.unread(a, agentId, mainId)) {
            View dot = new View(a);
            dot.setBackground(Ui.round(a, currentAgent.color, 4, 0));
            primary.addView(dot, new LinearLayout.LayoutParams(Ui.dp(a, 8), Ui.dp(a, 8)));
        }
        primary.setOnClickListener(v -> { d[0].dismiss(); host.openPrimary(agentId); });
        body.addView(primary, Ui.match());

        // 4 quick agent surfaces.
        LinearLayout quick = Ui.row(a);
        quick.addView(quickTile(a, "sliders", "Profile", v -> { d[0].dismiss(); a.push(new AgentScreen(a, agentId)); }),
            new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        quick.addView(quickTile(a, "folder", "Files", v -> { d[0].dismiss(); a.push(new FilesScreen(a, agentId)); }),
            gapParams(a));
        quick.addView(quickTile(a, "file", "Artifacts", v -> { d[0].dismiss(); a.push(FilesScreen.artifacts(a, agentId)); }),
            gapParams(a));
        quick.addView(quickTile(a, "terminal", "Terminal", v -> { d[0].dismiss(); a.openTerminal(null); }),
            gapParams(a));
        body.addView(quick, Ui.match());
        Ui.margins(quick, 0, Ui.dp(a, 10), 0, 0);

        // Side chats header.
        LinearLayout sideHead = Ui.row(a);
        sideHead.setPadding(Ui.dp(a, 4), Ui.dp(a, 18), Ui.dp(a, 2), Ui.dp(a, 8));
        TextView sideLabel = Ui.text(a, 12, Ui.FAINT, "SIDE CHATS");
        sideLabel.setLetterSpacing(0.08f);
        sideHead.addView(sideLabel, Ui.weight());
        TextView newSide = Ui.text(a, 12, Ui.TEXT2, "+ Side chat");
        newSide.setTypeface(Ui.MEDIUM);
        newSide.setPadding(Ui.dp(a, 10), Ui.dp(a, 5), Ui.dp(a, 10), Ui.dp(a, 5));
        newSide.setBackground(Ui.ripple(a, Ui.SURFACE, 12, Ui.BORDER));
        newSide.setOnClickListener(v -> { d[0].dismiss(); host.newSide(agentId); });
        sideHead.addView(newSide);
        body.addView(sideHead, Ui.match());

        // Separate and sort side chats (pinned first, then most active).
        final List<JSONObject> sides = new ArrayList<>();
        for (JSONObject s : recent) {
            String id = Json.str(s, "id");
            if (id.isEmpty() || id.equals(mainId)) continue;
            sides.add(s);
        }
        Collections.sort(sides, (x, y) -> {
            boolean px = x.optBoolean("pinned", false), py = y.optBoolean("pinned", false);
            if (px != py) return px ? -1 : 1;
            return Double.compare(active(y), active(x));
        });

        final LinearLayout list = Ui.column(a);
        final String[] filter = {""};
        if (sides.size() > 3) {
            EditText search = Sheets.field(a, "Search side chats", false);
            search.setTextSize(14);
            search.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
            search.addTextChangedListener(new TextWatcher() {
                @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
                @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
                @Override public void afterTextChanged(Editable s) {
                    filter[0] = s.toString().trim().toLowerCase(Locale.ROOT);
                    renderSides(a, list, currentAgent, currentSession, sides, filter[0], d, host);
                }
            });
            body.addView(search, Ui.match());
            Ui.margins(search, 0, 0, 0, Ui.dp(a, 8));
        }
        body.addView(list, Ui.match());
        renderSides(a, list, currentAgent, currentSession, sides, "", d, host);

        // Wrap root with a right 1dp border.
        FrameLayout frame = new FrameLayout(a);
        frame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View edge = new View(a);
        edge.setBackgroundColor(Ui.BORDER);
        frame.addView(edge, new FrameLayout.LayoutParams(Ui.dp(a, 1), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));

        Dialog dlg = new Dialog(a, android.R.style.Theme_Material_Dialog_NoActionBar);
        dlg.setContentView(frame);
        dlg.setCanceledOnTouchOutside(true);
        Window w = dlg.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            int screenW = a.getResources().getDisplayMetrics().widthPixels;
            int width = Math.min(Ui.dp(a, 320), (int) (screenW * 0.86f));
            w.setLayout(width, ViewGroup.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.START);
            w.setDimAmount(0.58f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        d[0] = dlg;
        dlg.show();
    }

    private static void renderSides(final LemuxActivity a, LinearLayout list, final Agents.Agent ag,
                                    final String currentSession, List<JSONObject> sides, String filter,
                                    final Dialog[] d, final Host host) {
        list.removeAllViews();
        int shown = 0;
        for (final JSONObject s : sides) {
            final String id = Json.str(s, "id");
            String title = HomeScreen.title(s);
            String preview = Json.str(s, "preview");
            if (!filter.isEmpty()
                && !title.toLowerCase(Locale.ROOT).contains(filter)
                && !preview.toLowerCase(Locale.ROOT).contains(filter)) continue;
            shown++;
            boolean active = id.equals(currentSession);
            boolean running = Runs.isRunning(ag.id, id);
            boolean unread = !active && Runs.unread(a, ag.id, id);
            boolean pinned = s.optBoolean("pinned", false);

            LinearLayout row = Ui.row(a);
            row.setPadding(Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10), Ui.dp(a, 10));
            row.setBackground(active
                ? Ui.round(a, Ui.SURFACE2, 12, Ui.BORDER)
                : Ui.ripple(a, 0, 12, 0));
            if (pinned) {
                ImageView pin = Screen.icon(a, "pin", Ui.FAINT, 13);
                row.addView(pin);
                Ui.margins(pin, 0, 0, Ui.dp(a, 8), 0);
            } else if ("telegram".equals(Json.str(s, "source"))) {
                ImageView plane = Screen.icon(a, "plane", Ui.MUTED, 13);
                row.addView(plane);
                Ui.margins(plane, 0, 0, Ui.dp(a, 8), 0);
            }
            TextView t = Ui.text(a, 14, active || unread ? Ui.TEXT : Ui.TEXT2, title);
            t.setSingleLine(true);
            t.setEllipsize(TextUtils.TruncateAt.END);
            if (active || unread) t.setTypeface(Ui.MEDIUM);
            row.addView(t, Ui.weight());
            if (unread) {
                View dot = new View(a);
                dot.setBackground(Ui.round(a, ag.color, 3, 0));
                row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(a, 6), Ui.dp(a, 6)));
                Ui.margins(dot, Ui.dp(a, 6), 0, Ui.dp(a, 4), 0);
            }
            TextView when = Ui.text(a, 12, running ? ag.color : Ui.FAINT, running ? "live" : Ui.ago(active(s)));
            row.addView(when);
            Ui.margins(when, Ui.dp(a, 6), 0, 0, 0);
            row.setOnClickListener(v -> { d[0].dismiss(); host.openSide(ag.id, id); });
            row.setOnLongClickListener(v -> { sideMenu(a, ag, s, currentSession, d, host); return true; });
            list.addView(row, Ui.match());
            Ui.margins(row, 0, 0, 0, Ui.dp(a, 2));
        }
        if (shown == 0) {
            TextView empty = Ui.text(a, 13, Ui.FAINT, filter.isEmpty()
                ? "No side chats yet. Spin one off for a focused task."
                : "No side chats match \"" + filter + "\".");
            empty.setPadding(Ui.dp(a, 6), Ui.dp(a, 10), Ui.dp(a, 6), Ui.dp(a, 10));
            list.addView(empty);
        }
    }

    private static void sideMenu(final LemuxActivity a, final Agents.Agent ag, final JSONObject s,
                                 final String currentSession, final Dialog[] drawer, final Host host) {
        final String id = Json.str(s, "id");
        final boolean pinned = s.optBoolean("pinned", false);
        LinearLayout body = Sheets.sheetBody(a, HomeScreen.title(s), ag.name);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Rename", null, false, false, v -> {
            d[0].dismiss();
            HomeScreen.rename(a, ag.id, id, HomeScreen.title(s), host::refreshSessions);
        });
        Sheets.sheetRow(body, pinned ? "Unpin" : "Pin", null, false, false, v -> {
            d[0].dismiss();
            a.work(() -> {
                try { Hermes.patchSession(ag.id, id, Json.obj("pinned", !pinned)); a.ui(host::refreshSessions); }
                catch (Exception e) { a.ui(() -> a.toast(e.getMessage())); }
            });
        });
        if (id.equals(currentSession) && host.canBranch()) {
            Sheets.sheetRow(body, "Branch into side chat", "Copies this thread to a new chat", false, false, v -> {
                d[0].dismiss();
                if (drawer[0] != null) drawer[0].dismiss();
                host.branchCurrent();
            });
        }
        Sheets.sheetRow(body, "Archive", "Hidden from this list, kept in Hermes", false, false, v -> {
            d[0].dismiss();
            a.work(() -> {
                try { Hermes.patchSession(ag.id, id, Json.obj("archived", true)); a.ui(host::refreshSessions); }
                catch (Exception e) { a.ui(() -> a.toast(e.getMessage())); }
            });
        });
        Sheets.sheetRow(body, "Delete", null, false, true, v -> {
            d[0].dismiss();
            HomeScreen.delete(a, ag.id, id, () -> {
                host.refreshSessions();
                if (id.equals(currentSession)) {
                    if (drawer[0] != null) drawer[0].dismiss();
                    host.openPrimary(ag.id);
                }
            });
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static View quickTile(LemuxActivity a, String icon, String label, View.OnClickListener l) {
        LinearLayout t = Ui.column(a);
        t.setGravity(Gravity.CENTER);
        t.setPadding(Ui.dp(a, 4), Ui.dp(a, 10), Ui.dp(a, 4), Ui.dp(a, 10));
        t.setBackground(Ui.ripple(a, Ui.SURFACE, 12, Ui.BORDER));
        t.addView(Screen.icon(a, icon, Ui.TEXT2, 17));
        TextView lbl = Ui.text(a, 11, Ui.MUTED, label);
        lbl.setSingleLine(true);
        t.addView(lbl);
        Ui.margins(lbl, 0, Ui.dp(a, 5), 0, 0);
        t.setOnClickListener(l);
        t.setContentDescription(label);
        return t;
    }

    private static LinearLayout.LayoutParams gapParams(LemuxActivity a) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.leftMargin = Ui.dp(a, 6);
        return lp;
    }

    static boolean hasUnread(LemuxActivity a, String agentId) {
        String p = (agentId == null ? Agents.DEFAULT : agentId) + "/";
        java.util.Set<String> set = a.mPrefs.getStringSet("unread", new java.util.HashSet<String>());
        for (String k : set) if (k.startsWith(p)) return true;
        return false;
    }

    private static int dp(LemuxActivity a, float v) { return Ui.dp(a, v); }

    private static double active(JSONObject s) {
        double t = s.optDouble("last_active", 0);
        if (Double.isNaN(t) || t <= 0) t = s.optDouble("started_at", 0);
        return Double.isNaN(t) ? 0 : t;
    }
}
