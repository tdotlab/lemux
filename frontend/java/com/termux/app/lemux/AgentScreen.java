package com.termux.app.lemux;

import android.app.Dialog;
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
import java.util.ArrayList;
import java.util.List;

/** One agent's page: its bot, its three files (soul, memory, what it knows about you), and the
 *  settings that belong to it. The small bots either side step to the neighbouring agents. */
final class AgentScreen extends Screen implements Gateway.Listener {

    private String mId;
    private LinearLayout mBody;
    private boolean mTelegram;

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
        refresh();
    }

    @Override
    void onHide() { Gateway.get().unlisten(this); }

    @Override
    public void gateway(Gateway.State state, String detail) { refresh(); }

    private Agents.Agent agent() { return Agents.get(a, mId); }

    private void show(String id) {
        mId = id;
        mTelegram = Agents.telegramLinked(id);
        refresh();
    }

    void refresh() {
        if (mBody == null) return;
        mBody.removeAllViews();
        final Agents.Agent ag = agent();
        if (!Agents.home(ag.id).isDirectory() && !ag.isDefault()) { a.pop(); return; }
        mBody.addView(hero(ag), new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout buttons = Ui.row(a);
        TextView chat = Ui.button(a, "Main chat", true);
        chat.setCompoundDrawablesRelative(iconDrawable(a, "chat", Ui.ON_ACCENT, 18), null, null, null);
        chat.setCompoundDrawablePadding(dp(8));
        chat.setOnClickListener(v -> a.push(new ChatScreen(a, ag.id, Agents.mainChat(a, ag.id), null)));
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
        addToGroup(brain, infoRow("Model", model == null ? "Not set" : model, v -> ModelSetup.show(a, ag, this::refresh)));
        addToGroup(brain, infoRow("Provider", Agents.providerLabel(provider), v -> ModelSetup.show(a, ag, this::refresh)));
        int skills = Agents.skillCount(ag.id);
        addToGroup(brain, infoRow("Skills", skills == 0 ? "None yet" : String.valueOf(skills), v -> skills(ag)));
        mBody.addView(sectionLabel("BRAIN"));
        addPadded(mBody, brain, 0);

        LinearLayout work = group();
        int routines = Agents.routineCount(ag.id);
        addToGroup(work, infoRow("Routines", routines == 0 ? "None" : String.valueOf(routines), v -> routines(ag)));
        addToGroup(work, infoRow("Telegram", Agents.telegramLinked(ag.id) ? "Linked" : "Not linked", v -> {
            a.toast("Hermes asks for the bot token in the terminal");
            a.openTerminal(ag.cli() + " gateway setup");
        }));
        mBody.addView(sectionLabel("WORK"));
        addPadded(mBody, work, 0);

        LinearLayout safety = group();
        addToGroup(safety, infoRow("Approvals", Agents.approvalsLabel(Agents.approvals(ag.id)), v -> approvals(ag)));
        addToGroup(safety, infoRow("Terminal", ag.cli(), v -> a.openTerminal(ag.cli())));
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
        row.addView(neighbour(all, at - 1));
        BotView big = new BotView(a);
        big.set(ag.shape, ag.color);
        LinearLayout.LayoutParams bl = new LinearLayout.LayoutParams(dp(120), dp(120));
        bl.setMargins(dp(18), 0, dp(18), 0);
        row.addView(big, bl);
        row.addView(neighbour(all, at + 1));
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

    private View neighbour(final List<Agents.Agent> all, int i) {
        FrameLayout f = new FrameLayout(a);
        int s = dp(48);
        if (all.size() < 2) {
            f.setLayoutParams(new LinearLayout.LayoutParams(s, s));
            return f;
        }
        final Agents.Agent n = all.get((i + all.size()) % all.size());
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

    private void skills(final Agents.Agent ag) {
        final List<File> found = new ArrayList<>();
        collectSkills(Agents.skills(ag.id), 0, found);
        LinearLayout body = Sheets.sheetBody(a, ag.name + "'s skills", found.isEmpty()
            ? "None yet. Ask " + ag.name + " to learn one, or browse them in the terminal." : null);
        final Dialog[] d = new Dialog[1];
        ScrollView sv = new MaxHeightScroll(a, dp(420));
        LinearLayout list = Ui.column(a);
        sv.addView(list);
        for (final File s : found) {
            String hint = Ui.shortPath(s.getParentFile().getParent());
            Sheets.sheetRow(list, s.getParentFile().getName(), hint, false, false, v -> {
                d[0].dismiss();
                a.push(new FileEditScreen(a, ag.id, s, s.getParentFile().getName(),
                    "The instructions " + ag.name + " follows for this skill.", FileEditScreen.OTHER));
            });
        }
        body.addView(sv, new LinearLayout.LayoutParams(MATCH, WRAP));
        Sheets.sheetRow(body, "Browse in the terminal", ag.cli() + " skills", false, false, v -> {
            d[0].dismiss();
            a.openTerminal(ag.cli() + " skills list");
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static void collectSkills(File dir, int depth, List<File> out) {
        File[] kids = dir.listFiles();
        if (kids == null || depth > 3) return;
        java.util.Arrays.sort(kids, (x, y) -> x.getName().compareToIgnoreCase(y.getName()));
        for (File k : kids) {
            if (!k.isDirectory() || k.getName().startsWith(".")) continue;
            File md = new File(k, "SKILL.md");
            if (md.isFile()) out.add(md);
            else collectSkills(k, depth + 1, out);
        }
    }

    private void routines(final Agents.Agent ag) {
        if (!Gateway.get().ready()) {
            a.toast("Hermes isn't answering yet");
            return;
        }
        a.work(() -> {
            JSONArray jobs;
            String err = null;
            try { jobs = Hermes.jobs(ag.id); } catch (Exception e) { jobs = new JSONArray(); err = e.getMessage(); }
            final JSONArray list = jobs;
            final String error = err;
            a.ui(() -> showRoutines(ag, list, error));
        });
    }

    private void showRoutines(final Agents.Agent ag, JSONArray jobs, String error) {
        String msg = error != null ? error : jobs.length() == 0
            ? "Nothing scheduled. Ask " + ag.name + " in a chat, like \"every morning at 8, check the weather\"." : null;
        LinearLayout body = Sheets.sheetBody(a, "Routines", msg);
        final Dialog[] d = new Dialog[1];
        ScrollView sv = new MaxHeightScroll(a, dp(420));
        LinearLayout list = Ui.column(a);
        sv.addView(list);
        for (int i = 0; i < jobs.length(); i++) {
            final JSONObject j = jobs.optJSONObject(i);
            if (j == null) continue;
            final String id = j.optString("id", j.optString("job_id"));
            final boolean paused = "paused".equals(j.optString("state")) || !j.optBoolean("enabled", true);
            String schedule = j.optString("schedule_display", "");
            if (schedule.isEmpty() && j.opt("schedule") instanceof String) schedule = j.optString("schedule");
            String hint = schedule + (paused ? " · paused" : "");
            String last = j.optString("last_status", "");
            if (!last.isEmpty() && !"null".equals(last)) hint += " · last " + last;
            Sheets.sheetRow(list, j.optString("name", id), hint, false, false, v -> {
                d[0].dismiss();
                routine(ag, id, j.optString("name", id), paused);
            });
        }
        body.addView(sv, new LinearLayout.LayoutParams(MATCH, WRAP));
        Sheets.sheetRow(body, "Open in the terminal", ag.cli() + " cron list", false, false, v -> {
            d[0].dismiss();
            a.openTerminal(ag.cli() + " cron list");
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void routine(final Agents.Agent ag, final String id, String name, boolean paused) {
        LinearLayout body = Sheets.sheetBody(a, name, null);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Run it now", null, false, false, v -> { d[0].dismiss(); jobAction(ag, id, "run", "Started"); });
        Sheets.sheetRow(body, paused ? "Resume" : "Pause", null, false, false,
            v -> { d[0].dismiss(); jobAction(ag, id, paused ? "resume" : "pause", paused ? "Resumed" : "Paused"); });
        Sheets.sheetRow(body, "Delete", null, false, true, v -> {
            d[0].dismiss();
            Sheets.panel(a, "Delete this routine?", "It stops running. The chats it already made stay.", null,
                "Delete", () -> jobAction(ag, id, null, "Deleted"), null, null).show();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void jobAction(final Agents.Agent ag, final String id, final String action, final String done) {
        a.work(() -> {
            String err = null;
            try {
                if (action == null) Hermes.deleteJob(ag.id, id);
                else Hermes.jobAction(ag.id, id, action);
            } catch (Exception e) { err = e.getMessage(); }
            final String error = err;
            a.ui(() -> {
                a.toast(error == null ? done : error);
                refresh();
            });
        });
    }

    // ------------------------------------------------------------------ menu, delete

    private void menu() {
        final Agents.Agent ag = agent();
        LinearLayout body = Sheets.sheetBody(a, ag.name, null);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Rename", null, false, false, v -> { d[0].dismiss(); rename(ag); });
        Sheets.sheetRow(body, "Change look", "Shape and colour", false, false, v -> { d[0].dismiss(); a.push(new CreateScreen(a, ag.id)); });
        Sheets.sheetRow(body, "Open in the terminal", ag.cli(), false, false, v -> { d[0].dismiss(); a.openTerminal(ag.cli()); });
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
            "Its soul, memory, chats and routines go with it. Hermes and the other agents stay.", null,
            "Delete", () -> {
                a.toast("Deleting " + ag.name);
                a.work(() -> {
                    final String err = Agents.delete(a, ag.id);
                    a.ui(() -> {
                        if (err != null) { a.toast(err); return; }
                        a.popTo(HomeScreen.class);
                    });
                });
            }, null, null).show();
    }

}
