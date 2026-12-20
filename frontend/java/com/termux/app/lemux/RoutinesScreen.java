package com.termux.app.lemux;

import android.app.Dialog;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Native scheduled routines (Hermes cron jobs) and recent run outputs. */
final class RoutinesScreen extends Screen {

    private static final String[][] PRESETS = {
        {"Morning 8:00", "0 8 * * *"},
        {"Evening 8:00", "0 20 * * *"},
        {"Weekdays 9:00", "0 9 * * 1-5"},
        {"Hourly", "1h"},
    };

    private static final class RunDoc {
        final String jobName;
        final File file;
        RunDoc(String jobName, File file) { this.jobName = jobName; this.file = file; }
    }

    private final String mId;
    private LinearLayout mBody;
    private JSONArray mJobs = new JSONArray();
    private boolean mLoading;

    RoutinesScreen(LemuxActivity a, String agentId) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
    }

    @Override
    View build() {
        Agents.Agent ag = Agents.get(a, mId);
        LinearLayout col = Ui.column(a);
        View plus = iconButton(a, "plus", false, v -> openJobEditor(a, mId, null, this::load));
        plus.setContentDescription("New cron job");
        col.addView(topBar("Cron", ag.name, plus), new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(a);
        mBody = Ui.column(a);
        mBody.setPadding(0, 0, 0, dp(32));
        scroll.addView(mBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    @Override
    void onShow() {
        if (mJobs.length() == 0) mJobs = readJobsFromDisk(mId);
        render(null);
        load();
    }

    static JSONArray readJobsFromDisk(String agentId) {
        try {
            String t = Lemux.readText(Agents.jobs(agentId));
            if (t == null || t.trim().isEmpty()) return new JSONArray();
            JSONArray arr = new JSONObject(t).optJSONArray("jobs");
            return arr == null ? new JSONArray() : arr;
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    static int runOutputCount(String agentId) {
        File base = new File(Agents.home(agentId), "cron/output");
        File[] jobDirs = base.listFiles();
        if (jobDirs == null) return 0;
        int n = 0;
        for (File jd : jobDirs) {
            if (!jd.isDirectory()) continue;
            File[] files = jd.listFiles();
            if (files == null) continue;
            for (File f : files) if (f.isFile() && !f.getName().startsWith(".")) n++;
        }
        return n;
    }

    private void load() {
        if (mLoading) return;
        if (!Gateway.get().ready()) {
            render("Hermes isn't answering yet.");
            return;
        }
        mLoading = true;
        a.work(() -> {
            JSONArray jobs = new JSONArray();
            String err = null;
            try { jobs = Hermes.jobs(mId); }
            catch (Exception e) { err = e.getMessage(); }
            final JSONArray result = jobs;
            final String error = err;
            a.ui(() -> {
                mLoading = false;
                mJobs = result;
                render(error);
            });
        });
    }

    private void render(String error) {
        if (mBody == null) return;
        mBody.removeAllViews();

        if (error != null) {
            TextView msg = Ui.text(a, 13, Ui.AMBER, error);
            msg.setPadding(dp(20), dp(6), dp(20), dp(8));
            mBody.addView(msg);
        }

        Map<String, String> names = new HashMap<>();
        for (int i = 0; i < mJobs.length(); i++) {
            JSONObject j = mJobs.optJSONObject(i);
            if (j == null) continue;
            String id = j.optString("id", j.optString("job_id"));
            names.put(id, j.optString("name", id));
        }

        List<RunDoc> runs = collectRuns(names, 12);
        if (!runs.isEmpty()) {
            mBody.addView(sectionLabel("RECENT RUNS"));
            LinearLayout g = group();
            for (final RunDoc rd : runs) {
                LinearLayout row = infoRow(rd.jobName, Ui.ago(rd.file.lastModified() / 1000.0), v ->
                    a.push(new FileEditScreen(a, mId, rd.file, rd.jobName,
                        "Output saved when this cron job ran.", FileEditScreen.OTHER)));
                addToGroup(g, row);
            }
            addPadded(mBody, g, 0);
        }

        mBody.addView(sectionLabel("SCHEDULED"));
        if (mJobs.length() == 0) {
            LinearLayout empty = Ui.column(a);
            empty.setPadding(dp(20), dp(14), dp(20), dp(14));
            empty.setBackground(Ui.round(a, Ui.SURFACE, 18, Ui.BORDER));
            empty.addView(Ui.semi(a, 15, Ui.TEXT, "No cron jobs yet"));
            TextView hint = Ui.text(a, 13.5f, Ui.MUTED,
                "Create a scheduled task with + above, or just ask " + Agents.get(a, mId).name + " in chat.");
            empty.addView(hint);
            Ui.margins(hint, 0, dp(4), 0, dp(12));
            TextView create = Ui.button(a, "New cron job", true);
            create.setOnClickListener(v -> openJobEditor(a, mId, null, this::load));
            empty.addView(create, new LinearLayout.LayoutParams(WRAP, WRAP));
            addPadded(mBody, empty, 0);
            return;
        }

        LinearLayout g = group();
        for (int i = 0; i < mJobs.length(); i++) {
            final JSONObject j = mJobs.optJSONObject(i);
            if (j == null) continue;
            addToGroup(g, jobRow(j));
        }
        addPadded(mBody, g, 0);
    }

    private View jobRow(final JSONObject j) {
        final String id = j.optString("id", j.optString("job_id"));
        final String name = j.optString("name", id);
        final boolean paused = "paused".equals(j.optString("state")) || !j.optBoolean("enabled", true);
        String schedule = j.optString("schedule_display", "");
        if (schedule.isEmpty() && j.opt("schedule") instanceof String) schedule = j.optString("schedule");
        String last = j.optString("last_status", "");
        String sub = schedule + (paused ? " · paused" : "");
        if (!last.isEmpty() && !"null".equals(last)) sub += " · last " + last;

        LinearLayout row = Ui.row(a);
        row.setPadding(dp(18), dp(13), dp(16), dp(13));
        row.setMinimumHeight(dp(60));
        row.setBackground(Ui.press(a));

        LinearLayout text = Ui.column(a);
        text.addView(Ui.semi(a, 15, paused ? Ui.MUTED : Ui.TEXT, name));
        TextView h = Ui.text(a, 12.5f, Ui.MUTED, sub);
        h.setSingleLine(true);
        h.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(h);
        Ui.margins(h, 0, dp(2), dp(8), 0);
        row.addView(text, Ui.weight());

        TextView badge = Ui.text(a, 12, paused ? Ui.FAINT : Ui.GREEN, paused ? "Paused" : "Active");
        row.addView(badge);
        View chev = icon(a, "chevron", Ui.FAINT, 16);
        row.addView(chev);
        Ui.margins(chev, dp(8), 0, 0, 0);
        row.setOnClickListener(v -> openJobActions(a, mId, j, this::load));
        return row;
    }

    static void openJobActions(final LemuxActivity a, final String agentId, final JSONObject j, final Runnable onChanged) {
        final String id = j.optString("id", j.optString("job_id"));
        final String name = j.optString("name", id);
        final boolean paused = "paused".equals(j.optString("state")) || !j.optBoolean("enabled", true);
        LinearLayout body = Sheets.sheetBody(a, name, null);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Run it now", null, false, false, v -> { d[0].dismiss(); runJobAction(a, agentId, id, "run", "Started", onChanged); });
        Sheets.sheetRow(body, "Edit", "Name, schedule or instructions", false, false, v -> { d[0].dismiss(); openJobEditor(a, agentId, j, onChanged); });
        Sheets.sheetRow(body, paused ? "Resume" : "Pause", null, false, false,
            v -> { d[0].dismiss(); runJobAction(a, agentId, id, paused ? "resume" : "pause", paused ? "Resumed" : "Paused", onChanged); });
        File outDir = new File(Agents.home(agentId), "cron/output/" + id);
        if (outDir.isDirectory()) {
            Sheets.sheetRow(body, "View run outputs", null, false, false, v -> {
                d[0].dismiss();
                a.push(new FilesScreen(a, agentId, outDir));
            });
        }
        Sheets.sheetRow(body, "Delete", null, false, true, v -> {
            d[0].dismiss();
            Sheets.panel(a, "Delete this cron job?", "It stops running. Chats and outputs already saved stay.",
                null, "Delete", () -> runJobAction(a, agentId, id, null, "Deleted", onChanged), null, null).show();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static void runJobAction(final LemuxActivity a, final String agentId, final String id,
                                     final String act, final String done, final Runnable onChanged) {
        a.work(() -> {
            String err = null;
            try {
                if (act == null) Hermes.deleteJob(agentId, id);
                else Hermes.jobAction(agentId, id, act);
            } catch (Exception e) { err = e.getMessage(); }
            final String error = err;
            a.ui(() -> {
                a.toast(error == null ? done : error);
                if (onChanged != null) onChanged.run();
            });
        });
    }

    static void openJobEditor(final LemuxActivity a, final String agentId, final JSONObject existing, final Runnable onSaved) {
        final boolean editing = existing != null;
        final String jobId = editing ? existing.optString("id", existing.optString("job_id")) : null;

        LinearLayout form = Ui.column(a);
        final EditText nameField = Sheets.field(a, "Name (e.g. Morning brief)", false);
        if (editing) nameField.setText(existing.optString("name", ""));
        form.addView(nameField, Ui.match());

        TextView whenLabel = Ui.text(a, 12.5f, Ui.TEXT2, "Schedule");
        form.addView(whenLabel);
        Ui.margins(whenLabel, Ui.dp(a, 2), Ui.dp(a, 12), 0, Ui.dp(a, 6));

        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout presets = Ui.row(a);
        final EditText schedField = Sheets.field(a, "0 8 * * * or 1h", false);
        schedField.setText(editing ? existing.optString("schedule", "0 8 * * *") : "0 8 * * *");
        for (final String[] p : PRESETS) {
            TextView chip = Ui.chip(a, p[0]);
            chip.setTextSize(12.5f);
            chip.setPadding(Ui.dp(a, 11), Ui.dp(a, 7), Ui.dp(a, 11), Ui.dp(a, 7));
            chip.setOnClickListener(v -> schedField.setText(p[1]));
            presets.addView(chip);
            if (presets.getChildCount() > 1) Ui.margins(chip, Ui.dp(a, 6), 0, 0, 0);
        }
        hs.addView(presets);
        form.addView(hs, Ui.match());
        form.addView(schedField, Ui.match());
        Ui.margins(schedField, 0, Ui.dp(a, 8), 0, 0);

        TextView promptLabel = Ui.text(a, 12.5f, Ui.TEXT2, "Instructions");
        form.addView(promptLabel);
        Ui.margins(promptLabel, Ui.dp(a, 2), Ui.dp(a, 12), 0, Ui.dp(a, 6));
        final EditText promptField = Sheets.field(a, "What should " + Agents.get(a, agentId).name + " do?", false);
        promptField.setSingleLine(false);
        promptField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        promptField.setMinLines(3);
        promptField.setGravity(Gravity.TOP | Gravity.START);
        if (editing) promptField.setText(existing.optString("prompt", ""));
        form.addView(promptField, Ui.match());

        final String[] deliver = {editing ? existing.optString("deliver", "local") : "local"};
        if (Agents.telegramLinked(agentId)) {
            LinearLayout delRow = Ui.row(a);
            delRow.addView(Ui.text(a, 12.5f, Ui.TEXT2, "Deliver to"), Ui.weight());
            final TextView localChip = Ui.chip(a, "In app");
            final TextView tgChip = Ui.chip(a, "Telegram");
            final Runnable sync = () -> {
                boolean tg = "telegram".equals(deliver[0]);
                localChip.setTextColor(tg ? Ui.TEXT2 : Ui.ON_ACCENT);
                localChip.setBackground(Ui.ripple(a, tg ? Ui.SURFACE : Ui.ACCENT, 18, tg ? Ui.BORDER : 0));
                tgChip.setTextColor(tg ? Ui.ON_ACCENT : Ui.TEXT2);
                tgChip.setBackground(Ui.ripple(a, tg ? Ui.ACCENT : Ui.SURFACE, 18, tg ? 0 : Ui.BORDER));
            };
            localChip.setOnClickListener(v -> { deliver[0] = "local"; sync.run(); });
            tgChip.setOnClickListener(v -> { deliver[0] = "telegram"; sync.run(); });
            delRow.addView(localChip);
            delRow.addView(tgChip);
            Ui.margins(tgChip, Ui.dp(a, 6), 0, 0, 0);
            sync.run();
            form.addView(delRow, Ui.match());
            Ui.margins(delRow, 0, Ui.dp(a, 12), 0, 0);
        }

        Sheets.panel(a, editing ? "Edit cron job" : "New cron job", null, form,
            editing ? "Save" : "Create", () -> {
                final String n = nameField.getText().toString().trim();
                final String s = schedField.getText().toString().trim();
                final String pr = promptField.getText().toString().trim();
                if (n.isEmpty() || s.isEmpty() || pr.isEmpty()) {
                    a.toast("Fill in name, schedule and instructions");
                    return;
                }
                a.work(() -> {
                    String err = null;
                    try {
                        if (editing) {
                            Hermes.updateJob(agentId, jobId, Json.obj("name", n).put("schedule", s)
                                .put("prompt", pr).put("deliver", deliver[0]));
                        } else {
                            Hermes.createJob(agentId, n, s, pr, deliver[0]);
                        }
                    } catch (Exception e) { err = e.getMessage(); }
                    final String error = err;
                    a.ui(() -> {
                        a.toast(error == null ? (editing ? "Saved" : "Cron job created") : error);
                        if (onSaved != null) onSaved.run();
                    });
                });
            }, null, null).show();
    }

    private List<RunDoc> collectRuns(Map<String, String> names, int max) {
        List<RunDoc> out = new ArrayList<>();
        File base = new File(Agents.home(mId), "cron/output");
        File[] jobDirs = base.listFiles();
        if (jobDirs == null) return out;
        for (File jd : jobDirs) {
            if (!jd.isDirectory()) continue;
            String jName = names.containsKey(jd.getName()) ? names.get(jd.getName()) : jd.getName();
            File[] files = jd.listFiles();
            if (files == null) continue;
            for (File f : files) {
                if (f.isFile() && !f.getName().startsWith(".")) out.add(new RunDoc(jName, f));
            }
        }
        Collections.sort(out, (x, y) -> Long.compare(y.file.lastModified(), x.file.lastModified()));
        return out.size() > max ? new ArrayList<>(out.subList(0, max)) : out;
    }
}
