package com.termux.app.lemux;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** An agent's files: identity/config shortcuts (System), a real native file browser (Browse),
 *  and chat attachments/media sorted by month (By month). Nothing is a copy. */
final class FilesScreen extends Screen {

    private static final int TAB_SYSTEM = 0, TAB_BROWSE = 1, TAB_MONTH = 2;
    private static final int REQ_IMPORT = 0x7B01;
    private static final long MAX_EDIT_BYTES = 1024 * 1024;

    private String mId;
    private int mTab;
    private File mRootDir, mCurrentDir;
    private boolean mShowHidden = true;
    private LinearLayout mChips, mBody;
    private TextView mSystemTab, mBrowseTab, mMonthTab;
    private View mPlusBtn;

    FilesScreen(LemuxActivity a, String agentId) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
        mTab = TAB_SYSTEM;
        mRootDir = new File(Lemux.home());
        mCurrentDir = mRootDir;
    }

    /** Opens the Browse tab directly at {@code startDir}. */
    FilesScreen(LemuxActivity a, String agentId, File startDir) {
        super(a);
        mId = agentId == null ? Agents.DEFAULT : agentId;
        mTab = TAB_BROWSE;
        mRootDir = new File(Lemux.home());
        mCurrentDir = startDir != null && startDir.isDirectory() ? startDir : mRootDir;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        mPlusBtn = iconButton(a, "plus", false, v -> createMenu());
        mPlusBtn.setContentDescription("Import or create");
        col.addView(topBar("Files", null, mPlusBtn), new LinearLayout.LayoutParams(MATCH, WRAP));

        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        mChips = Ui.row(a);
        mChips.setPadding(dp(16), 0, dp(16), 0);
        hs.addView(mChips);
        col.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));

        LinearLayout tabs = Ui.row(a);
        tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
        tabs.setBackground(Ui.round(a, Ui.SURFACE, 12, 0));
        mSystemTab = tab("System", TAB_SYSTEM);
        mBrowseTab = tab("Browse", TAB_BROWSE);
        mMonthTab = tab("By month", TAB_MONTH);
        tabs.addView(mSystemTab, Ui.weight());
        tabs.addView(mBrowseTab, Ui.weight());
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

    @Override
    boolean onBack() {
        if (mTab == TAB_BROWSE && mCurrentDir != null && !mCurrentDir.equals(mRootDir)) {
            File parent = mCurrentDir.getParentFile();
            if (parent != null && parent.canRead()) {
                mCurrentDir = parent;
                refresh();
                return true;
            }
        }
        return false;
    }

    @Override
    boolean onActivityResult(int requestCode, int resultCode, Intent data) {
        if (requestCode != REQ_IMPORT || resultCode != Activity.RESULT_OK || data == null) return false;
        final Uri u = data.getData();
        if (u == null) return false;
        final File destDir = mCurrentDir != null && mCurrentDir.isDirectory() ? mCurrentDir : new File(Lemux.home());
        a.work(() -> {
            String err = null;
            String name = null;
            try {
                File tmp = Files.copyIn(a, u);
                String clean = tmp.getName().replaceFirst("^\\d{8}-\\d{6}-(\\d+-)?", "");
                if (clean.isEmpty()) clean = tmp.getName();
                File target = new File(destDir, clean);
                if (!tmp.equals(target) && !tmp.renameTo(target)) {
                    target = tmp;
                }
                name = target.getName();
            } catch (Exception e) { err = e.getMessage(); }
            final String fileName = name, error = err;
            a.ui(() -> {
                if (error != null) a.toast("Import failed: " + error);
                else a.toast("Imported " + fileName);
                refresh();
            });
        });
        return true;
    }

    private TextView tab(String label, final int tab) {
        TextView t = Ui.text(a, 14, Ui.MUTED, label);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(8));
        t.setOnClickListener(v -> { mTab = tab; refresh(); });
        return t;
    }

    private void openDir(File dir) {
        if (dir == null) return;
        if (!dir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            dir.mkdirs();
        }
        mCurrentDir = dir;
        mTab = TAB_BROWSE;
        refresh();
    }

    private void refresh() {
        if (mBody == null) return;
        if (!Agents.home(mId).isDirectory() && !Agents.DEFAULT.equals(mId)) mId = Agents.DEFAULT;
        chips();
        styleTab(mSystemTab, mTab == TAB_SYSTEM);
        styleTab(mBrowseTab, mTab == TAB_BROWSE);
        styleTab(mMonthTab, mTab == TAB_MONTH);
        if (mPlusBtn != null) mPlusBtn.setVisibility(mTab == TAB_BROWSE ? View.VISIBLE : View.INVISIBLE);
        mBody.removeAllViews();
        if (mTab == TAB_BROWSE) browse();
        else if (mTab == TAB_MONTH) byMonth();
        else system();
    }

    private void styleTab(TextView t, boolean active) {
        t.setTextColor(active ? Ui.TEXT : Ui.MUTED);
        t.setTypeface(active ? Ui.SEMI : Ui.SANS);
        t.setBackground(active ? Ui.round(a, Ui.SURFACE2, 10, 0) : null);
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
        mBody.addView(sectionLabel("IDENTITY & MEMORY"));
        addPadded(mBody, core, 0);

        LinearLayout settings = group();
        final File config = Agents.config(ag.id);
        addToGroup(settings, fileRow("sliders", "config.yaml", "Model, tools, limits", config, v -> a.push(new FileEditScreen(a, ag.id,
            config, "config.yaml", "Hermes's settings for " + ag.name + ". A typo here can stop Hermes from starting, so change "
            + "one thing at a time. Most of this has a proper switch on " + ag.name + "'s page.", FileEditScreen.OTHER))));
        final File jobs = Agents.jobs(ag.id);
        if (jobs.isFile()) {
            addToGroup(settings, fileRow("clock", "cron/jobs.json", "Routines", jobs, v -> a.push(new FileEditScreen(a, ag.id,
                jobs, "Routines", "The scheduled jobs Hermes runs on its own. Easier to manage from Routines on "
                + ag.name + "'s page; edit here only if you know the format.", FileEditScreen.OTHER))));
        }
        mBody.addView(sectionLabel("CONFIG"));
        addPadded(mBody, settings, 0);

        LinearLayout folders = group();
        folderRow(folders, "Workspace (~)", new File(Lemux.home()));
        folderRow(folders, ag.isDefault() ? "Hermes home" : ag.name + "'s home", Agents.home(ag.id));
        folderRow(folders, "Memories", new File(Agents.home(ag.id), "memories"));
        folderRow(folders, "Skills", Agents.skills(ag.id));
        folderRow(folders, "Routine outputs", new File(Agents.home(ag.id), "cron/output"));
        folderRow(folders, "Attachments", Files.attachmentsDir());
        mBody.addView(sectionLabel("FOLDERS"));
        addPadded(mBody, folders, 0);

        TextView note = Ui.text(a, 13, Ui.FAINT, "API keys live in .env and stay masked here on purpose.");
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
        h.setEllipsize(TextUtils.TruncateAt.END);
        text.addView(h);
        row.addView(text, Ui.weight());
        row.addView(icon(a, "chevron", Ui.FAINT, 16));
        return row;
    }

    private void folderRow(LinearLayout group, String label, final File dir) {
        String[] names = dir.list();
        String count = names == null ? "Empty" : names.length == 1 ? "1 item" : names.length + " items";
        LinearLayout row = infoRow(label, count, v -> openDir(dir));
        addToGroup(group, row);
    }

    // ------------------------------------------------------------------ browse

    private void browse() {
        if (mCurrentDir == null || !mCurrentDir.isDirectory()) mCurrentDir = new File(Lemux.home());
        LinearLayout bar = Ui.row(a);
        bar.setPadding(dp(16), dp(14), dp(16), dp(6));

        HorizontalScrollView crumbs = new HorizontalScrollView(a);
        crumbs.setHorizontalScrollBarEnabled(false);
        LinearLayout crumbRow = Ui.row(a);
        List<File> chain = breadcrumbChain(mCurrentDir);
        for (int i = 0; i < chain.size(); i++) {
            final File dir = chain.get(i);
            boolean last = i == chain.size() - 1;
            String label = dir.getPath().equals(Lemux.home()) ? "~" : dir.getName();
            if (label.isEmpty()) label = "/";
            TextView c = Ui.text(a, 13, last ? Ui.TEXT : Ui.MUTED, label);
            if (last) c.setTypeface(Ui.SEMI);
            c.setPadding(dp(8), dp(6), dp(8), dp(6));
            c.setBackground(Ui.ripple(a, last ? Ui.SURFACE2 : Ui.SURFACE, 10, last ? Ui.BORDER : 0));
            c.setOnClickListener(v -> { mCurrentDir = dir; refresh(); });
            crumbRow.addView(c);
            if (!last) {
                TextView sep = Ui.text(a, 13, Ui.FAINT, "/");
                sep.setPadding(dp(2), 0, dp(2), 0);
                crumbRow.addView(sep);
            }
        }
        crumbs.addView(crumbRow);
        crumbs.post(() -> crumbs.fullScroll(View.FOCUS_RIGHT));
        bar.addView(crumbs, Ui.weight());

        TextView dotfiles = Ui.text(a, 11.5f, mShowHidden ? Ui.TEXT : Ui.FAINT, ".*");
        dotfiles.setTypeface(Ui.MONO);
        dotfiles.setPadding(dp(10), dp(6), dp(10), dp(6));
        dotfiles.setBackground(Ui.ripple(a, mShowHidden ? Ui.SURFACE2 : Ui.SURFACE, 10, mShowHidden ? Ui.BORDER : 0));
        dotfiles.setContentDescription("Toggle dotfiles");
        dotfiles.setOnClickListener(v -> { mShowHidden = !mShowHidden; refresh(); });
        bar.addView(dotfiles);
        Ui.margins(dotfiles, dp(8), 0, 0, 0);
        mBody.addView(bar, Ui.match());

        File[] raw = mCurrentDir.listFiles();
        List<File> dirs = new ArrayList<>(), files = new ArrayList<>();
        if (raw != null) {
            for (File f : raw) {
                if (!mShowHidden && f.getName().startsWith(".")) continue;
                if (f.isDirectory()) dirs.add(f);
                else files.add(f);
            }
        }
        java.util.Comparator<File> byName = (x, y) -> x.getName().compareToIgnoreCase(y.getName());
        java.util.Collections.sort(dirs, byName);
        java.util.Collections.sort(files, byName);

        if (dirs.isEmpty() && files.isEmpty()) {
            TextView empty = Ui.text(a, 14, Ui.FAINT, "This folder is empty.");
            empty.setPadding(dp(20), dp(28), dp(20), dp(12));
            mBody.addView(empty);
            return;
        }

        LinearLayout g = group();
        for (File d : dirs) addToGroup(g, entryRow(d, true));
        for (File f : files) addToGroup(g, entryRow(f, false));
        addPadded(mBody, g, 6);
    }

    private List<File> breadcrumbChain(File dir) {
        List<File> out = new ArrayList<>();
        String home = Lemux.home();
        File cur = dir;
        int guard = 0;
        while (cur != null && guard++ < 16) {
            out.add(0, cur);
            if (cur.getPath().equals(home)) break;
            cur = cur.getParentFile();
        }
        return out;
    }

    private View entryRow(final File f, final boolean isDir) {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(14), dp(11), dp(14), dp(11));
        row.setMinimumHeight(dp(56));
        row.setBackground(Ui.press(a));

        FrameLayout badge = new FrameLayout(a);
        badge.setBackground(Ui.round(a, Ui.SURFACE2, 10, 0));
        if (isDir) {
            ImageView i = new ImageView(a);
            i.setImageDrawable(Shapes.icon(a, "folder", Ui.TEXT2));
            badge.addView(i, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        } else {
            TextView ext = Ui.mono(a, 9.5f, isSecret(f) ? Ui.AMBER : Ui.MUTED);
            ext.setText(badgeLabel(f));
            ext.setGravity(Gravity.CENTER);
            badge.addView(ext, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        row.addView(badge, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout text = Ui.column(a);
        text.setPadding(dp(12), 0, dp(8), 0);
        TextView name = Ui.text(a, 14.5f, Ui.TEXT, f.getName());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        if (!isDir) name.setTypeface(Ui.MONO);
        text.addView(name);
        String meta;
        if (isDir) {
            String[] kids = f.list();
            meta = kids == null ? "Folder" : kids.length == 1 ? "1 item" : kids.length + " items";
        } else {
            meta = Files.size(f.length()) + " · " + Ui.ago(f.lastModified() / 1000.0);
        }
        TextView m = Ui.text(a, 12, Ui.MUTED, meta);
        m.setSingleLine(true);
        text.addView(m);
        row.addView(text, Ui.weight());
        if (isDir) row.addView(icon(a, "chevron", Ui.FAINT, 15));

        row.setOnClickListener(v -> {
            if (isDir) { mCurrentDir = f; refresh(); }
            else openFile(f);
        });
        row.setOnLongClickListener(v -> { entryMenu(f, isDir); return true; });
        return row;
    }

    private static boolean isSecret(File f) {
        String n = f.getName().toLowerCase(Locale.US);
        return n.equals(".env") || n.endsWith(".env") || n.endsWith(".token");
    }

    private static String badgeLabel(File f) {
        if (isSecret(f)) return "KEY";
        String e = Files.ext(f.getName()).toUpperCase(Locale.US);
        if (e.isEmpty()) return "FILE";
        return e.length() > 4 ? e.substring(0, 4) : e;
    }

    private void openFile(final File f) {
        if (isSecret(f)) {
            showSecretSheet(f);
            return;
        }
        String path = f.getAbsolutePath();
        if (Files.isImage(path)) {
            ImageViewer.show(a, path, null);
            return;
        }
        if (f.length() <= MAX_EDIT_BYTES && isTextFile(f)) {
            a.push(new FileEditScreen(a, mId, f, f.getName(), Ui.shortPath(path), FileEditScreen.OTHER));
            return;
        }
        Files.open(a, path);
    }

    private void showSecretSheet(File f) {
        Map<String, String> env = Lemux.readEnv(f);
        LinearLayout body = Sheets.sheetBody(a, f.getName(),
            "Values stay hidden here on purpose. Manage keys and tokens from the native setup screens.");
        final Dialog[] d = new Dialog[1];
        if (f.getName().endsWith(".token")) {
            Sheets.sheetRow(body, "Session token", "Managed internally by Lemux", false, false, v -> d[0].dismiss());
        } else if (env.isEmpty()) {
            Sheets.sheetRow(body, "No keys set yet", null, false, false, v -> d[0].dismiss());
        } else {
            MaxHeightScroll sc = new MaxHeightScroll(a, dp(260));
            LinearLayout list = Ui.column(a);
            for (Map.Entry<String, String> e : env.entrySet()) {
                Sheets.sheetRow(list, e.getKey(), e.getValue().isEmpty() ? "empty" : "set (hidden)", false, false, null);
            }
            sc.addView(list);
            body.addView(sc, Ui.match());
        }
        Sheets.sheetSection(body, "MANAGE IN");
        Sheets.sheetRow(body, "Model & API keys", "Open provider setup", false, false, v -> {
            d[0].dismiss();
            ModelSetup.show(a, Agents.get(a, mId), null);
        });
        Sheets.sheetRow(body, "Messaging channels", "Telegram, Discord, Slack and more", false, false, v -> {
            d[0].dismiss();
            a.push(new ChannelsScreen(a, mId));
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static boolean isTextFile(File f) {
        String ext = Files.ext(f.getName());
        if (ext.equals("md") || ext.equals("txt") || ext.equals("json") || ext.equals("yaml") || ext.equals("yml")
            || ext.equals("py") || ext.equals("sh") || ext.equals("java") || ext.equals("js") || ext.equals("ts")
            || ext.equals("toml") || ext.equals("xml") || ext.equals("html") || ext.equals("css") || ext.equals("log")
            || ext.equals("csv") || ext.equals("ini") || ext.equals("conf")) return true;
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[4096];
            int n = in.read(buf);
            for (int i = 0; i < n; i++) if (buf[i] == 0) return false;
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void createMenu() {
        LinearLayout body = Sheets.sheetBody(a, "In " + Ui.shortPath(mCurrentDir.getPath()), null);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Import file here", "Pick from your phone", false, false, v -> {
            d[0].dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
            try { a.startActivityForResult(i, REQ_IMPORT); }
            catch (Exception e) { a.toast("No file picker available"); }
        });
        Sheets.sheetRow(body, "New file", null, false, false, v -> {
            d[0].dismiss();
            final EditText f = Sheets.field(a, "notes.md", false);
            Sheets.panel(a, "New file", null, f, "Create", () -> {
                String n = f.getText().toString().trim();
                if (n.isEmpty() || n.contains("/")) { a.toast("Enter a simple file name"); return; }
                File out = new File(mCurrentDir, n);
                if (!out.exists() && !Lemux.writeText(out, "")) { a.toast("Couldn't create file"); return; }
                refresh();
                a.push(new FileEditScreen(a, mId, out, n, Ui.shortPath(out.getPath()), FileEditScreen.OTHER));
            }, null, null).show();
        });
        Sheets.sheetRow(body, "New folder", null, false, false, v -> {
            d[0].dismiss();
            final EditText f = Sheets.field(a, "Folder name", false);
            Sheets.panel(a, "New folder", null, f, "Create", () -> {
                String n = f.getText().toString().trim();
                if (n.isEmpty() || n.contains("/")) { a.toast("Enter a simple folder name"); return; }
                File dir = new File(mCurrentDir, n);
                if (!dir.mkdirs() && !dir.isDirectory()) { a.toast("Couldn't create folder"); return; }
                refresh();
            }, null, null).show();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void entryMenu(final File f, final boolean isDir) {
        final String path = f.getAbsolutePath();
        LinearLayout body = Sheets.sheetBody(a, f.getName(), Ui.shortPath(path));
        final Dialog[] d = new Dialog[1];
        if (!isDir && !isSecret(f)) {
            Sheets.sheetRow(body, "Send in chat", "Start a note with this file path", false, false, v -> {
                d[0].dismiss();
                a.push(new ChatScreen(a, mId, Agents.mainChat(a, mId), "Look at " + Ui.shortPath(path) + " "));
            });
            Sheets.sheetRow(body, "Share / Export", null, false, false, v -> {
                d[0].dismiss();
                Files.share(a, path);
            });
        }
        Sheets.sheetRow(body, "Rename", null, false, false, v -> {
            d[0].dismiss();
            final EditText input = Sheets.field(a, "New name", false);
            input.setText(f.getName());
            input.selectAll();
            input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
            Sheets.panel(a, "Rename", null, input, "Rename", () -> {
                String n = input.getText().toString().trim();
                if (n.isEmpty() || n.contains("/")) return;
                if (!f.renameTo(new File(f.getParentFile(), n))) a.toast("Couldn't rename");
                refresh();
            }, null, null).show();
        });
        Sheets.sheetRow(body, "Copy path", null, false, false, v -> {
            d[0].dismiss();
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("path", path));
            a.toast("Copied path");
        });
        Sheets.sheetRow(body, "Open folder in terminal", "Power-user shell", false, false, v -> {
            d[0].dismiss();
            File dir = isDir ? f : f.getParentFile();
            a.openTerminal("cd " + Lemux.q(dir.getAbsolutePath()) + " && ls -la");
        });
        Sheets.sheetRow(body, "Delete", null, false, true, v -> {
            d[0].dismiss();
            Sheets.panel(a, "Delete " + f.getName() + "?",
                isDir ? "Deletes this folder and everything inside it." : "Removes this file for good.",
                null, "Delete", () -> {
                    deleteTree(f);
                    refresh();
                }, null, null).show();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static void deleteTree(File f) {
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) for (File k : kids) deleteTree(k);
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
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
        n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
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
