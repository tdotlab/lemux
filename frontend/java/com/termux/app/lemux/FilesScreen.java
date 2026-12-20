package com.termux.app.lemux;

import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** An agent's files: the ones Hermes runs on (System), and what went back and forth in chats
 *  (By month). Everything here is a real file under the Lemux home; nothing is a copy. */
final class FilesScreen extends Screen {

    private String mId;
    private boolean mByMonth;
    private LinearLayout mChips, mBody;
    private TextView mSystemTab, mMonthTab;

    FilesScreen(LemuxActivity a, String agentId) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        col.addView(topBar("Files", null, null), new LinearLayout.LayoutParams(MATCH, WRAP));

        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        mChips = Ui.row(a);
        mChips.setPadding(dp(16), 0, dp(16), 0);
        hs.addView(mChips);
        col.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout tabs = Ui.row(a);
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabs.setBackground(Ui.round(a, Ui.SURFACE, 12, 0));
        mSystemTab = tab("System", false);
        mMonthTab = tab("By month", true);
        tabs.addView(mSystemTab, Ui.weight());
        tabs.addView(mMonthTab, Ui.weight());
        addPadded(col, tabs, 14);

        ScrollView scroll = new ScrollView(a);
        mBody = Ui.column(a);
        mBody.setPadding(0, 0, 0, dp(32));
        scroll.addView(mBody, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    @Override
    void onShow() { refresh(); }

    private TextView tab(String label, final boolean byMonth) {
        TextView t = Ui.text(a, 14, Ui.MUTED, label);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(8));
        t.setOnClickListener(v -> { mByMonth = byMonth; refresh(); });
        return t;
    }

    private void refresh() {
        if (mBody == null) return;
        if (!Agents.home(mId).isDirectory() && !Agents.DEFAULT.equals(mId)) mId = Agents.DEFAULT;
        chips();
        mSystemTab.setTextColor(mByMonth ? Ui.MUTED : Ui.TEXT);
        mSystemTab.setTypeface(mByMonth ? Ui.SANS : Ui.SEMI);
        mSystemTab.setBackground(mByMonth ? null : Ui.round(a, Ui.SURFACE2, 10, 0));
        mMonthTab.setTextColor(mByMonth ? Ui.TEXT : Ui.MUTED);
        mMonthTab.setTypeface(mByMonth ? Ui.SEMI : Ui.SANS);
        mMonthTab.setBackground(mByMonth ? Ui.round(a, Ui.SURFACE2, 10, 0) : null);
        mBody.removeAllViews();
        if (mByMonth) byMonth(); else system();
    }

    private void chips() {
        mChips.removeAllViews();
        List<Agents.Agent> all = Agents.list(a);
        if (all.size() < 2) { ((View) mChips.getParent()).setVisibility(View.GONE); return; }
        ((View) mChips.getParent()).setVisibility(View.VISIBLE);
        for (final Agents.Agent ag : all) {
            boolean on = ag.id.equals(mId);
            TextView c = Ui.chip(a, ag.name);
            c.setCompoundDrawablesRelative(dot(ag.color), null, null, null);
            c.setCompoundDrawablePadding(dp(8));
            if (on) {
                c.setTextColor(Ui.ON_ACCENT);
                c.setTypeface(Ui.SEMI);
                c.setBackground(Ui.ripple(a, Ui.ACCENT, 18, 0));
            }
            c.setOnClickListener(v -> { mId = ag.id; refresh(); });
            mChips.addView(c);
            if (mChips.getChildCount() > 1) Ui.margins(c, dp(8), 0, 0, 0);
        }
        mChips.setPadding(dp(16), dp(4), dp(16), dp(2));
    }

    private android.graphics.drawable.Drawable dot(int color) {
        android.graphics.drawable.GradientDrawable d = new android.graphics.drawable.GradientDrawable();
        d.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        d.setColor(color);
        int s = dp(10);
        d.setBounds(0, 0, s, s);
        return d;
    }

    // ------------------------------------------------------------------ system

    private void system() {
        final Agents.Agent ag = Agents.get(a, mId);
        LinearLayout core = group();
        addToGroup(core, fileRow("spark", "SOUL.md", "Who " + ag.name + " is", Agents.soul(ag.id),
            v -> a.push(FileEditScreen.of(a, ag.id, FileEditScreen.SOUL))));
        addToGroup(core, fileRow("book", "MEMORY.md", "What it keeps for itself", Agents.memory(ag.id),
            v -> a.push(FileEditScreen.of(a, ag.id, FileEditScreen.MEMORY))));
        addToGroup(core, fileRow("user", "USER.md", "What it knows about you", Agents.user(ag.id),
            v -> a.push(FileEditScreen.of(a, ag.id, FileEditScreen.USER))));
        mBody.addView(sectionLabel("WHAT " + ag.name.toUpperCase(Locale.US) + " READS"));
        addPadded(mBody, core, 0);

        LinearLayout settings = group();
        final File config = Agents.config(ag.id);
        addToGroup(settings, fileRow("sliders", "config.yaml", "Model, tools, limits", config, v -> a.push(new FileEditScreen(a, ag.id,
            config, "config.yaml", "Hermes's settings for " + ag.name + ". A typo here can stop Hermes from starting, so change "
            + "one thing at a time. Most of this has a proper switch on " + ag.name + "'s page.", FileEditScreen.OTHER))));
        final File jobs = Agents.jobs(ag.id);
        if (jobs.isFile()) {
            addToGroup(settings, fileRow("list", "cron/jobs.json", "Routines", jobs, v -> a.push(new FileEditScreen(a, ag.id,
                jobs, "Routines", "The scheduled jobs Hermes runs on its own. Easier to manage from Routines on "
                + ag.name + "'s page; edit here only if you know the format.", FileEditScreen.OTHER))));
        }
        mBody.addView(sectionLabel("SETTINGS"));
        addPadded(mBody, settings, 0);

        LinearLayout folders = group();
        folderRow(folders, "Attachments", Files.attachmentsDir());
        folderRow(folders, "Skills", Agents.skills(ag.id));
        folderRow(folders, ag.isDefault() ? "Hermes home" : ag.name + "'s home", Agents.home(ag.id));
        folderRow(folders, "Your home", new File(Lemux.home()));
        mBody.addView(sectionLabel("FOLDERS"));
        addPadded(mBody, folders, 0);

        TextView note = Ui.text(a, 13, Ui.FAINT, "API keys live in .env and stay out of here on purpose. Folders open in the terminal.");
        note.setPadding(dp(20), dp(14), dp(20), 0);
        mBody.addView(note);
    }

    private LinearLayout fileRow(String icon, String name, String hint, File f, View.OnClickListener l) {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(16), dp(12), dp(16), dp(12));
        row.setMinimumHeight(dp(60));
        row.setBackground(Ui.press(a));
        row.setOnClickListener(l);

        FrameLayout badge = new FrameLayout(a);
        badge.setBackground(Ui.round(a, Ui.SURFACE2, 10, 0));
        ImageView i = new ImageView(a);
        i.setImageDrawable(Shapes.icon(a, icon, Ui.TEXT2));
        badge.addView(i, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        row.addView(badge, new LinearLayout.LayoutParams(dp(36), dp(36)));

        LinearLayout text = Ui.column(a);
        text.setPadding(dp(12), 0, dp(8), 0);
        TextView t = Ui.text(a, 15, Ui.TEXT, name);
        t.setTypeface(Ui.MONO);
        text.addView(t);
        String meta = hint;
        if (f.isFile()) meta += " · " + Files.size(f.length()) + " · " + Ui.ago(f.lastModified() / 1000.0);
        else meta += " · empty";
        TextView h = Ui.text(a, 13, Ui.MUTED, meta);
        h.setSingleLine(true);
        h.setEllipsize(android.text.TextUtils.TruncateAt.END);
        text.addView(h);
        row.addView(text, Ui.weight());
        row.addView(icon(a, "chevron", Ui.FAINT, 16));
        return row;
    }

    private void folderRow(LinearLayout group, String label, final File dir) {
        String count;
        String[] names = dir.list();
        count = names == null ? "Not there yet" : names.length == 1 ? "1 item" : names.length + " items";
        LinearLayout row = infoRow(label, count, v -> a.openTerminal("cd " + Lemux.q(dir.getAbsolutePath()) + " && ls -la"));
        addToGroup(group, row);
    }

    // ------------------------------------------------------------------ by month

    private void byMonth() {
        File[] all = Files.attachmentsDir().listFiles();
        List<File> files = new ArrayList<>();
        if (all != null) for (File f : all) if (f.isFile() && !f.getName().startsWith(".")) files.add(f);
        if (files.isEmpty()) {
            LinearLayout empty = Ui.column(a);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(dp(32), dp(56), dp(32), 0);
            empty.addView(icon(a, "file", Ui.FAINT, 28));
            TextView t = Ui.text(a, 15, Ui.MUTED, "Photos and files you send in chats land here, sorted by month.");
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, dp(12), 0, 0);
            empty.addView(t);
            mBody.addView(empty, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        File[] sorted = files.toArray(new File[0]);
        Arrays.sort(sorted, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        SimpleDateFormat month = new SimpleDateFormat("MMMM yyyy", Locale.getDefault());
        Map<String, List<File>> groups = new LinkedHashMap<>();
        for (File f : sorted) {
            String k = month.format(new Date(f.lastModified()));
            List<File> g = groups.get(k);
            if (g == null) { g = new ArrayList<>(); groups.put(k, g); }
            g.add(f);
        }
        for (Map.Entry<String, List<File>> e : groups.entrySet()) {
            long bytes = 0;
            for (File f : e.getValue()) bytes += f.length();
            int n = e.getValue().size();
            LinearLayout head = Ui.row(a);
            head.setPadding(dp(20), dp(22), dp(20), dp(8));
            TextView m = Ui.semi(a, 14, Ui.TEXT, e.getKey());
            head.addView(m, Ui.weight());
            head.addView(Ui.text(a, 13, Ui.FAINT, (n == 1 ? "1 file" : n + " files") + " · " + Files.size(bytes)));
            mBody.addView(head);
            LinearLayout g = group();
            for (File f : e.getValue()) addToGroup(g, attachmentRow(f));
            addPadded(mBody, g, 0);
        }
        TextView note = Ui.text(a, 13, Ui.FAINT, "Tap to open. Hold to share.");
        note.setPadding(dp(20), dp(14), dp(20), 0);
        mBody.addView(note);
    }

    private View attachmentRow(final File f) {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.setMinimumHeight(dp(56));
        row.setBackground(Ui.press(a));
        final String path = f.getAbsolutePath();
        row.setOnClickListener(v -> Files.open(a, path));
        row.setOnLongClickListener(v -> { Files.share(a, path); return true; });

        FrameLayout thumb = new FrameLayout(a);
        thumb.setBackground(Ui.round(a, Ui.SURFACE2, 8, 0));
        thumb.setClipToOutline(true);
        final ImageView i = new ImageView(a);
        if (Files.isImage(f.getName())) {
            i.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.addView(i, new FrameLayout.LayoutParams(MATCH, MATCH));
            final int px = dp(40);
            Thumbs.load(a, i, path, px);
        } else {
            i.setImageDrawable(Shapes.icon(a, "file", Ui.TEXT2));
            thumb.addView(i, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        }
        row.addView(thumb, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout text = Ui.column(a);
        text.setPadding(dp(12), 0, 0, 0);
        TextView n = Ui.text(a, 15, Ui.TEXT, f.getName());
        n.setSingleLine(true);
        n.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        text.addView(n);
        text.addView(Ui.text(a, 13, Ui.MUTED, Files.size(f.length()) + " · " + Ui.ago(f.lastModified() / 1000.0)));
        row.addView(text, Ui.weight());
        return row;
    }

    /** Decodes small thumbnails off the main thread, through Files' bitmap cache. */
    static final class Thumbs {
        static void load(final LemuxActivity a, final ImageView into, final String path, final int px) {
            String key = Files.cacheKey(path, null, px);
            android.graphics.Bitmap hit = Files.cached(key);
            if (hit != null) { into.setImageBitmap(hit); return; }
            into.setTag(path);
            a.work(() -> {
                final android.graphics.Bitmap b = Files.decode(path, null, px);
                a.ui(() -> { if (b != null && path.equals(into.getTag())) into.setImageBitmap(b); });
            });
        }
    }
}
