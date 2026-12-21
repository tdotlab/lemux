package com.termux.app.lemux;

import android.app.Dialog;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.List;

/** One agent's page: its bot, its three files (soul, memory, what it knows about you), its cron
 *  jobs, and the settings that belong to it. The small bots either side step to the neighbouring agents. */
final class AgentScreen extends Screen implements Gateway.Listener {

    private String mId;
    private LinearLayout mBody;
    private boolean mTelegram;
    private JSONArray mJobs = new JSONArray();

    AgentScreen(LemuxActivity a, String agentId) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        col.addView(topBar(null, null, iconButton(a, "dots", false, v -> menu())), new LinearLayout.LayoutParams(MATCH, WRAP));
        ScrollView scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        mBody = Ui.column(a);
        mBody.setPadding(0, 0, 0, dp(32));
        scroll.addView(mBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    @Override
    void onShow() {
        Gateway.get().listen(this);
        // Telegram linked in the terminal since we last looked: the gateway has to restart to see it.
        boolean linked = Agents.telegramLinked(mId);
        if (linked && !mTelegram && mBody != null && mBody.getChildCount() > 0) Gateway.get().ensure(a, true);
        mTelegram = linked;
        mJobs = RoutinesScreen.readJobsFromDisk(mId);
        refresh();
        loadJobs();
    }

    private void loadJobs() {
        if (!Gateway.get().ready()) return;
        final String id = mId;
        a.work(() -> {
            try {
                final JSONArray jobs = Hermes.jobs(id);
                a.ui(() -> {
                    if (id.equals(mId)) {
                        mJobs = jobs;
                        refresh();
                    }
                });
            } catch (Exception ignored) {}
        });
    }

    @Override
    void onHide() { Gateway.get().unlisten(this); }

    @Override
    public void gateway(Gateway.State state, String detail) { refresh(); }

    private Agents.Agent agent() { return Agents.get(a, mId); }

    private void show(String id) {
        mId = id;
        mTelegram = Agents.telegramLinked(id);
        mJobs = RoutinesScreen.readJobsFromDisk(id);
        refresh();
        loadJobs();
    }

    void refresh() {
        if (mBody == null) return;
        mBody.removeAllViews();
        final Agents.Agent ag = agent();
        if (!Agents.home(ag.id).isDirectory() && !ag.isDefault()) { a.pop(); return; }
        mBody.addView(hero(ag), new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout buttons = Ui.row(a);
        TextView chat = Ui.button(a, "Chat with " + ag.name, true);
        chat.setCompoundDrawablesRelative(iconDrawable(a, "chat", Ui.ON_ACCENT, 18), null, null, null);
        chat.setCompoundDrawablePadding(dp(8));
        chat.setOnClickListener(v -> a.openChat(ag.id, Agents.mainChat(a, ag.id)));
        TextView files = Ui.button(a, "Files", false);
        files.setCompoundDrawablesRelative(iconDrawable(a, "folder", Ui.TEXT, 18), null, null, null);
        files.setCompoundDrawablePadding(dp(8));
        files.setOnClickListener(v -> a.push(new FilesScreen(a, ag.id)));
        buttons.addView(chat, Ui.weight());
        buttons.addView(files, Ui.weight());
        Ui.margins(files, dp(10), 0, 0, 0);
        addPadded(mBody, buttons, 20);

        LinearLayout cards = Ui.row(a);
        cards.setGravity(Gravity.TOP);
        cards.addView(fileCard(ag, "spark", "Soul", Agents.soul(ag.id), FileEditScreen.SOUL), Ui.weight());
        cards.addView(fileCard(ag, "book", "Memory", Agents.memory(ag.id), FileEditScreen.MEMORY), Ui.weight());
        cards.addView(fileCard(ag, "user", "You", Agents.user(ag.id), FileEditScreen.USER), Ui.weight());
        for (int i = 1; i < cards.getChildCount(); i++) Ui.margins(cards.getChildAt(i), dp(10), 0, 0, 0);
        addPadded(mBody, cards, 12);

        String model = Agents.model(ag.id);
        String provider = Agents.provider(ag.id);
        LinearLayout brain = group();
        addToGroup(brain, infoRow("Model", model == null ? "Not set" : model,
            v -> ModelSetup.pickModel(a, ag, provider, model, false,
                (p, m) -> ModelSetup.applyAgentDefault(a, ag, p, m, this::refresh))));
        addToGroup(brain, infoRow("Provider", Agents.providerLabel(provider), v -> ModelSetup.show(a, ag, this::refresh)));
        int skills = Agents.skillCount(ag.id);
        addToGroup(brain, infoRow("Skills", skills == 0 ? "Browse & manage" : String.valueOf(skills),
            v -> a.push(new SkillsScreen(a, ag.id))));
        mBody.addView(sectionLabel("BRAIN"));
        addPadded(mBody, brain, 0);

        cronSection(ag);

        LinearLayout work = group();
        addToGroup(work, infoRow("Artifacts", "Docs, media & outputs",
            v -> a.push(FilesScreen.artifacts(a, ag.id))));
        addToGroup(work, infoRow("Channels", Agents.telegramLinked(ag.id) ? "Telegram linked" : "Telegram, Discord, Slack…",
            v -> a.push(new ChannelsScreen(a, ag.id))));
        mBody.addView(sectionLabel("LIBRARY & CHANNELS"));
        addPadded(mBody, work, 0);

        LinearLayout safety = group();
        addToGroup(safety, infoRow("Approvals", Agents.approvalsLabel(Agents.approvals(ag.id)), v -> approvals(ag)));
        addToGroup(safety, infoRow("Terminal", "A real shell on this phone", v -> a.openTerminal(null)));
        mBody.addView(sectionLabel("SAFETY"));
        addPadded(mBody, safety, 0);

        if (!ag.isDefault()) {
            TextView del = Ui.text(a, 15, Ui.RED, "Delete " + ag.name);
            del.setGravity(Gravity.CENTER);
            del.setPadding(dp(16), dp(14), dp(16), dp(14));
            del.setBackground(Ui.ripple(a, Ui.SURFACE, 18, 0));
            del.setOnClickListener(v -> delete(ag));
            addPadded(mBody, del, 28);
        }
    }

    // ------------------------------------------------------------------ the top of the page

    private View hero(final Agents.Agent ag) {
        LinearLayout col = Ui.column(a);
        col.setGravity(Gravity.CENTER_HORIZONTAL);
        col.setPadding(dp(16), dp(4), dp(16), 0);

        final List<Agents.Agent> all = Agents.list(a);
        int at = 0;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id.equals(ag.id)) at = i;

        LinearLayout row = Ui.row(a);
        row.setGravity(Gravity.CENTER);
        row.addView(neighbour(all, at, -1));
        BotView big = new BotView(a);
        big.set(ag.shape, ag.color);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(120), dp(120));
        bl.setMargins(dp(18), 0, dp(18), 0);
        row.addView(big, bl);
        row.addView(neighbour(all, at, 1));
        col.addView(row);

        if (all.size() > 1) {
            LinearLayout dots = Ui.row(a);
            dots.setGravity(Gravity.CENTER);
            for (int i = 0; i < all.size() && i < 12; i++) {
                View d = new View(a);
                d.setBackground(Ui.round(a, i == at ? Ui.TEXT : Ui.DASH, 3, 0));
                LinearLayout.LayoutParams dl = new LinearLayout.LayoutParams(dp(i == at ? 14 : 6), dp(6));
                dl.setMargins(dp(3), 0, dp(3), 0);
                dots.addView(d, dl);
            }
            col.addView(dots);
            Ui.margins(dots, 0, dp(14), 0, 0);
        }

        TextView name = Ui.semi(a, 28, Ui.TEXT, ag.name);
        name.setGravity(Gravity.CENTER);
        name.setOnClickListener(v -> a.push(new CreateScreen(a, ag.id)));
        col.addView(name);
        Ui.margins(name, 0, dp(14), 0, 0);

        TextView status = Ui.text(a, 14, Ui.MUTED, status(ag));
        status.setGravity(Gravity.CENTER);
        col.addView(status);
        Ui.margins(status, 0, dp(6), 0, 0);
        return col;
    }

    private String status(Agents.Agent ag) {
        Gateway.State s = Gateway.get().state();
        String state = s == Gateway.State.READY ? "Ready" : s == Gateway.State.STARTING ? "Starting" : s == Gateway.State.FAILED
            ? "Hermes isn't answering" : "Asleep";
        int running = Runs.running(ag.id);
        if (running > 0) state = running == 1 ? "Working on a chat" : "Working on " + running + " chats";
        return ag.isDefault() ? state + " · the original" : state;
    }

    private void cronSection(final Agents.Agent ag) {
        LinearLayout head = Ui.row(a);
        head.setPadding(dp(20), dp(22), dp(16), dp(8));
        TextView lbl = Ui.text(a, 13, Ui.FAINT, "CRON");
        lbl.setLetterSpacing(0.08f);
        head.addView(lbl, Ui.weight());
        TextView addBtn = Ui.text(a, 12, Ui.TEXT2, "+ New");
        addBtn.setTypeface(Ui.MEDIUM);
        addBtn.setPadding(dp(11), dp(5), dp(11), dp(5));
        addBtn.setBackground(Ui.ripple(a, Ui.SURFACE, 12, Ui.BORDER));
        addBtn.setOnClickListener(v -> RoutinesScreen.openJobEditor(a, ag.id, null, () -> {
            mJobs = RoutinesScreen.readJobsFromDisk(ag.id);
            refresh();
            loadJobs();
        }));
        head.addView(addBtn);
        mBody.addView(head, Ui.match());

        LinearLayout cron = group();
        int total = mJobs == null ? 0 : mJobs.length();
        int runs = RoutinesScreen.runOutputCount(ag.id);
        if (total == 0) {
            addToGroup(cron, infoRow("No cron jobs yet", runs > 0 ? runs + " past runs" : "Schedule a task",
                v -> RoutinesScreen.openJobEditor(a, ag.id, null, () -> {
                    mJobs = RoutinesScreen.readJobsFromDisk(ag.id);
                    refresh();
                    loadJobs();
                })));
            if (runs > 0) {
                addToGroup(cron, infoRow("Run history", runs == 1 ? "1 output" : runs + " outputs",
                    v -> a.push(new RoutinesScreen(a, ag.id))));
            }
        } else {
            int shown = Math.min(5, total);
            for (int i = 0; i < shown; i++) {
                final JSONObject j = mJobs.optJSONObject(i);
                if (j == null) continue;
                final String jid = j.optString("id", j.optString("job_id"));
                final String name = j.optString("name", jid);
                final boolean paused = "paused".equals(j.optString("state")) || !j.optBoolean("enabled", true);
                String sched = j.optString("schedule_display", "");
                if (sched.isEmpty() && j.opt("schedule") instanceof String) sched = j.optString("schedule");
                String last = j.optString("last_status", "");
                String sub = sched + (paused ? " · paused" : "");
                if (!last.isEmpty() && !"null".equals(last)) sub += " · last " + last;

                LinearLayout row = Ui.row(a);
                row.setPadding(dp(20), dp(12), dp(16), dp(12));
                row.setMinimumHeight(dp(56));
                row.setBackground(Ui.press(a));
                LinearLayout text = Ui.column(a);
                text.addView(Ui.text(a, 15, paused ? Ui.MUTED : Ui.TEXT, name));
                TextView s = Ui.text(a, 12.5f, Ui.MUTED, sub);
                s.setSingleLine(true);
                s.setEllipsize(TextUtils.TruncateAt.END);
                text.addView(s);
                Ui.margins(s, 0, dp(2), dp(8), 0);
                row.addView(text, Ui.weight());
                row.addView(Ui.text(a, 12, paused ? Ui.FAINT : Ui.GREEN, paused ? "Paused" : "Active"));
                View chev = icon(a, "chevron", Ui.FAINT, 16);
                row.addView(chev);
                Ui.margins(chev, dp(8), 0, 0, 0);
                row.setOnClickListener(v -> RoutinesScreen.openJobActions(a, ag.id, j, () -> {
                    mJobs = RoutinesScreen.readJobsFromDisk(ag.id);
                    refresh();
                    loadJobs();
                }));
                addToGroup(cron, row);
            }
            String footerVal = total + (total == 1 ? " job" : " jobs")
                + (runs > 0 ? " · " + runs + (runs == 1 ? " run" : " runs") : "");
            addToGroup(cron, infoRow("All cron jobs & run history", footerVal,
                v -> a.push(new RoutinesScreen(a, ag.id))));
        }
        addPadded(mBody, cron, 0);
    }

    private View neighbour(final List<Agents.Agent> all, int at, int delta) {
        FrameLayout f = new FrameLayout(a);
        int s = dp(48);
        if (all.size() < 2) {
            f.setLayoutParams(new LinearLayout.LayoutParams(s, s));
            return f;
        }
        if (all.size() == 2) {
            int otherIdx = at == 0 ? 1 : 0;
            boolean showHere = (at == 0 && delta > 0) || (at == 1 && delta < 0);
            if (!showHere) {
                f.setLayoutParams(new LinearLayout.LayoutParams(s, s));
                return f;
            }
            final Agents.Agent n = all.get(otherIdx);
            BotView b = new BotView(a);
            b.set(n.shape, n.color);
            b.setHops(false);
            b.setAlpha(0.45f);
            f.addView(b, new FrameLayout.LayoutParams(s, s));
            f.setContentDescription(n.name);
            f.setOnClickListener(v -> show(n.id));
            f.setLayoutParams(new LinearLayout.LayoutParams(s, s));
            return f;
        }
        final Agents.Agent n = all.get((at + delta + all.size()) % all.size());
        BotView b = new BotView(a);
        b.set(n.shape, n.color);
        b.setHops(false);
        b.setAlpha(0.45f);
        f.addView(b, new FrameLayout.LayoutParams(s, s));
        f.setContentDescription(n.name);
        f.setOnClickListener(v -> show(n.id));
        f.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return f;
    }

    private View fileCard(final Agents.Agent ag, String icon, final String title, final File f, final int kind) {
        LinearLayout c = Ui.column(a);
        c.setPadding(dp(14), dp(14), dp(12), dp(14));
        c.setBackground(Ui.ripple(a, Ui.SURFACE, 18, 0));
        c.addView(icon(a, icon, ag.color, 20));
        TextView t = Ui.semi(a, 15, Ui.TEXT, title);
        c.addView(t);
        Ui.margins(t, 0, dp(12), 0, 0);
        TextView n = Ui.text(a, 12, Ui.MUTED, count(f, kind));
        n.setSingleLine(true);
        c.addView(n);
        Ui.margins(n, 0, dp(4), 0, 0);
        c.setOnClickListener(v -> a.push(FileEditScreen.of(a, ag.id, kind)));
        return c;
    }

    private static String count(File f, int kind) {
        if (!f.isFile()) return "Empty";
        if (kind == FileEditScreen.SOUL) {
            String t = Lemux.readText(f);
            int words = t == null || t.trim().isEmpty() ? 0 : t.trim().split("\\s+").length;
            return words == 0 ? "Empty" : words + (words == 1 ? " word" : " words");
        }
        int n = Agents.entries(f);
        return n == 0 ? "Empty" : n + (n == 1 ? " entry" : " entries");
    }

    // ------------------------------------------------------------------ settings rows

    private void approvals(final Agents.Agent ag) {
        final String current = Agents.approvals(ag.id);
        LinearLayout body = Sheets.sheetBody(a, "When should " + ag.name + " ask?",
            "Commands that change things on this phone. You answer in the chat.");
        final Dialog[] d = new Dialog[1];
        String[][] modes = {
            {"manual", "Ask first", "Every risky command waits for you"},
            {"smart", "Smart", "A quick model check waves through the obviously safe ones"},
            {"off", "Never ask", "Runs everything. Only for agents you trust with the phone"},
        };
        for (final String[] m : modes) {
            Sheets.sheetRow(body, m[1], m[2], m[0].equals(current), m[0].equals("off"), v -> {
                d[0].dismiss();
                if (m[0].equals(current)) return;
                a.work(() -> {
                    final StringBuilder log = new StringBuilder();
                    int code = Lemux.run(a, ag.cli() + " config set approvals.mode " + m[0],
                        s -> { synchronized (log) { log.append(s).append('\n'); } }, 60_000);
                    a.ui(() -> {
                        if (code != 0) a.toast(Agents.last(log.toString().trim(), 2));
                        refresh();
                    });
                });
            });
        }
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    // ------------------------------------------------------------------ menu, delete

    private void menu() {
        final Agents.Agent ag = agent();
        LinearLayout body = Sheets.sheetBody(a, ag.name, null);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Rename", null, false, false, v -> { d[0].dismiss(); rename(ag); });
        Sheets.sheetRow(body, "Change look", "Shape and colour", false, false, v -> { d[0].dismiss(); a.push(new CreateScreen(a, ag.id)); });
        Sheets.sheetRow(body, "Open in the terminal", "A real shell on this phone", false, false, v -> { d[0].dismiss(); a.openTerminal(null); });
        if (!ag.isDefault()) Sheets.sheetRow(body, "Delete " + ag.name, null, false, true, v -> { d[0].dismiss(); delete(ag); });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void rename(final Agents.Agent ag) {
        final EditText f = Sheets.field(a, "Name", false);
        f.setText(ag.name);
        f.selectAll();
        Sheets.panel(a, "Rename " + ag.name, "Only the name you see changes. Its files stay where they are.", f, "Rename", () -> {
            String n = f.getText().toString().trim();
            if (n.isEmpty()) return;
            ag.name = n.length() > 40 ? n.substring(0, 40) : n;
            Agents.save(a, ag);
            refresh();
        }, null, null).show();
    }

    private void delete(final Agents.Agent ag) {
        Sheets.panel(a, "Delete " + ag.name + "?",
            "Its soul, memory, chats and cron jobs go with it. Hermes and the other agents stay.", null,
            "Delete", () -> {
                a.toast("Deleting " + ag.name);
                a.work(() -> {
                    final String err = Agents.delete(a, ag.id);
                    a.ui(() -> {
                        if (err != null) { a.toast(err); return; }
                        a.goHome();
                    });
                });
            }, null, null).show();
    }

}
