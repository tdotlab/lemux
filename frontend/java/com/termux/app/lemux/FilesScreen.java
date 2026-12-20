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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** An agent's files: identity/config shortcuts with expandable folder dropdowns (System), a real
 *  native file browser (Browse), and saved docs, media, code and cron outputs (Artifacts).
 *  Nothing is a copy. */
final class FilesScreen extends Screen {

    private static final int TAB_SYSTEM = 0, TAB_BROWSE = 1, TAB_ARTIFACTS = 2;
    private static final int REQ_IMPORT = 0x7B01;
    private static final long MAX_EDIT_BYTES = 1024 * 1024;
    private static final int MAX_TREE_DEPTH = 5;

    private static final class Artifact {
        final File file;
        final String source, category, displayName;
        Artifact(File file, String source, String category, String displayName) {
            this.file = file; this.source = source; this.category = category; this.displayName = displayName;
        }
    }

    private String mId;
    private int mTab;
    private File mRootDir, mCurrentDir;
    private boolean mShowHidden = true;
    private String mArtifactFilter = "all";
    private final Set<String> mExpandedDirs = new HashSet<>();
    private LinearLayout mChips, mBody;
    private TextView mSystemTab, mBrowseTab, mArtifactsTab;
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

    /** Opens directly to the Artifacts tab. */
    static FilesScreen artifacts(LemuxActivity a, String agentId) {
        FilesScreen s = new FilesScreen(a, agentId);
        s.mTab = TAB_ARTIFACTS;
        return s;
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
        mArtifactsTab = tab("Artifacts", TAB_ARTIFACTS);
        tabs.addView(mSystemTab, Ui.weight());
        tabs.addView(mBrowseTab, Ui.weight());
        tabs.addView(mArtifactsTab, Ui.weight());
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
        styleTab(mArtifactsTab, mTab == TAB_ARTIFACTS);
        if (mPlusBtn != null) mPlusBtn.setVisibility(mTab == TAB_BROWSE ? View.VISIBLE : View.INVISIBLE);
        mBody.removeAllViews();
        if (mTab == TAB_BROWSE) browse();
        else if (mTab == TAB_ARTIFACTS) artifactsTab();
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
            addToGroup(settings, fileRow("clock", "cron/jobs.json", "Cron jobs", jobs, v -> a.push(new FileEditScreen(a, ag.id,
                jobs, "Cron", "The scheduled jobs Hermes runs on its own. Easier to manage from Cron on "
                + ag.name + "'s page; edit here only if you know the format.", FileEditScreen.OTHER))));
        }
        mBody.addView(sectionLabel("CONFIG"));
        addPadded(mBody, settings, 0);

        LinearLayout foldersHead = Ui.row(a);
        foldersHead.setPadding(dp(20), dp(22), dp(16), dp(8));
        TextView flbl = Ui.text(a, 13, Ui.FAINT, "FOLDERS");
        flbl.setLetterSpacing(0.08f);
        foldersHead.addView(flbl, Ui.weight());
        TextView dotToggle = Ui.text(a, 11.5f, mShowHidden ? Ui.TEXT : Ui.FAINT, ".*");
        dotToggle.setTypeface(Ui.MONO);
        dotToggle.setPadding(dp(10), dp(4), dp(10), dp(4));
        dotToggle.setBackground(Ui.ripple(a, mShowHidden ? Ui.SURFACE2 : Ui.SURFACE, 10, mShowHidden ? Ui.BORDER : 0));
        dotToggle.setContentDescription("Toggle dotfiles");
        dotToggle.setOnClickListener(v -> { mShowHidden = !mShowHidden; refresh(); });
        foldersHead.addView(dotToggle);
        mBody.addView(foldersHead, Ui.match());

        LinearLayout folders = group();
        addFolderDropdown(folders, "Workspace (~)", new File(Lemux.home()), 0);
        addFolderDropdown(folders, ag.isDefault() ? "Hermes home" : ag.name + "'s home", Agents.home(ag.id), 0);
        addFolderDropdown(folders, "Memories", new File(Agents.home(ag.id), "memories"), 0);
        addFolderDropdown(folders, "Skills", Agents.skills(ag.id), 0);
        addFolderDropdown(folders, "Cron outputs", new File(Agents.home(ag.id), "cron/output"), 0);
        addFolderDropdown(folders, "Attachments", Files.attachmentsDir(), 0);
        addPadded(mBody, folders, 0);

        TextView note = Ui.text(a, 13, Ui.FAINT, "Tap a folder to expand it inline. Hold any item for actions. API keys stay masked here on purpose.");
        note.setLineSpacing(0, 1.2f);
        note.setPadding(dp(20), dp(14), dp(20), 0);
        mBody.addView(note);
    }

    private void addFolderDropdown(LinearLayout container, String label, final File dir, int depth) {
        final String key = dir.getAbsolutePath();
        final boolean expanded = mExpandedDirs.contains(key);
        File[] kids = dir.listFiles();
        List<File> dirs = new ArrayList<>(), files = new ArrayList<>();
        if (kids != null) {
            for (File f : kids) {
                if (!mShowHidden && f.getName().startsWith(".")) continue;
                if (f.isDirectory()) dirs.add(f);
                else files.add(f);
            }
        }
        java.util.Comparator<File> byName = (x, y) -> x.getName().compareToIgnoreCase(y.getName());
        java.util.Collections.sort(dirs, byName);
        java.util.Collections.sort(files, byName);
        int total = dirs.size() + files.size();
        String count = total == 0 ? "Empty" : total == 1 ? "1 item" : total + " items";

        LinearLayout row = Ui.row(a);
        int leftPad = depth == 0 ? dp(16) : dp(16 + depth * 18);
        row.setPadding(leftPad, dp(11), dp(14), dp(11));
        row.setMinimumHeight(dp(depth == 0 ? 52 : 46));
        row.setBackground(Ui.press(a));

        if (depth > 0) {
            View guide = new View(a);
            guide.setBackgroundColor(Ui.BORDER);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(1), dp(22));
            glp.rightMargin = dp(10);
            row.addView(guide, glp);
        }

        ImageView chev = icon(a, expanded ? "down" : "chevron", expanded ? Ui.TEXT2 : Ui.FAINT, 14);
        row.addView(chev);
        Ui.margins(chev, 0, 0, dp(8), 0);

        ImageView folderIc = icon(a, "folder", depth == 0 ? Ui.TEXT2 : Ui.MUTED, 16);
        row.addView(folderIc);
        Ui.margins(folderIc, 0, 0, dp(10), 0);

        TextView name = Ui.text(a, depth == 0 ? 15 : 14, Ui.TEXT, label);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        if (depth == 0) name.setTypeface(Ui.MEDIUM);
        row.addView(name, Ui.weight());

        TextView meta = Ui.text(a, 12.5f, Ui.FAINT, count);
        row.addView(meta);
        Ui.margins(meta, dp(8), 0, 0, 0);

        row.setOnClickListener(v -> {
            if (depth >= MAX_TREE_DEPTH && !expanded) {
                openDir(dir);
                return;
            }
            if (mExpandedDirs.contains(key)) mExpandedDirs.remove(key);
            else mExpandedDirs.add(key);
            refresh();
        });
        row.setOnLongClickListener(v -> {
            folderDropdownMenu(dir);
            return true;
        });
        addToGroup(container, row);

        if (expanded) {
            if (total == 0) {
                LinearLayout empty = Ui.row(a);
                empty.setPadding(dp(16 + (depth + 1) * 18), dp(8), dp(16), dp(10));
                empty.addView(Ui.text(a, 12.5f, Ui.FAINT, "Empty folder"));
                addToGroup(container, empty);
                return;
            }
            int limit = 80;
            int shown = 0;
            for (File d : dirs) {
                if (shown++ >= limit) break;
                addFolderDropdown(container, d.getName(), d, depth + 1);
            }
            for (File f : files) {
                if (shown++ >= limit) break;
                addTreeFileRow(container, f, depth + 1);
            }
            if (total > limit) {
                LinearLayout more = Ui.row(a);
                more.setPadding(dp(16 + (depth + 1) * 18), dp(9), dp(16), dp(10));
                more.setBackground(Ui.press(a));
                more.addView(Ui.text(a, 12.5f, Ui.TEXT2, "Open all " + total + " items in Browse →"));
                more.setOnClickListener(v -> openDir(dir));
                addToGroup(container, more);
            }
        }
    }

    private void addTreeFileRow(LinearLayout container, final File f, int depth) {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(16 + depth * 18), dp(9), dp(14), dp(9));
        row.setMinimumHeight(dp(44));
        row.setBackground(Ui.press(a));

        View guide = new View(a);
        guide.setBackgroundColor(Ui.BORDER);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(dp(1), dp(22));
        glp.rightMargin = dp(10);
        row.addView(guide, glp);

        TextView ext = Ui.mono(a, 9f, isSecret(f) ? Ui.AMBER : Ui.FAINT);
        ext.setText(badgeLabel(f));
        ext.setGravity(Gravity.CENTER);
        ext.setBackground(Ui.round(a, Ui.SURFACE2, 6, 0));
        row.addView(ext, new LinearLayout.LayoutParams(dp(34), dp(24)));
        Ui.margins(ext, 0, 0, dp(10), 0);

        TextView name = Ui.mono(a, 13, isSecret(f) ? Ui.AMBER : Ui.TEXT2);
        name.setText(f.getName());
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        row.addView(name, Ui.weight());

        TextView meta = Ui.text(a, 11.5f, Ui.FAINT, Files.size(f.length()));
        row.addView(meta);
        Ui.margins(meta, dp(8), 0, 0, 0);

        row.setOnClickListener(v -> openFile(f));
        row.setOnLongClickListener(v -> { entryMenu(f, false); return true; });
        addToGroup(container, row);
    }

    private void folderDropdownMenu(final File dir) {
        LinearLayout body = Sheets.sheetBody(a, dir.getName().isEmpty() ? "~" : dir.getName(), Ui.shortPath(dir.getAbsolutePath()));
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Open in Browse", "Full-screen explorer with breadcrumbs", false, false, v -> {
            d[0].dismiss();
            openDir(dir);
        });
        Sheets.sheetRow(body, "New file here", null, false, false, v -> {
            d[0].dismiss();
            mCurrentDir = dir;
            promptNewFile();
        });
        Sheets.sheetRow(body, "New folder here", null, false, false, v -> {
            d[0].dismiss();
            mCurrentDir = dir;
            promptNewFolder();
        });
        Sheets.sheetRow(body, "Import file here", "Pick from your phone", false, false, v -> {
            d[0].dismiss();
            mCurrentDir = dir;
            launchImport();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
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
            launchImport();
        });
        Sheets.sheetRow(body, "New file", null, false, false, v -> {
            d[0].dismiss();
            promptNewFile();
        });
        Sheets.sheetRow(body, "New folder", null, false, false, v -> {
            d[0].dismiss();
            promptNewFolder();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void launchImport() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        try { a.startActivityForResult(i, REQ_IMPORT); }
        catch (Exception e) { a.toast("No file picker available"); }
    }

    private void promptNewFile() {
        final EditText f = Sheets.field(a, "notes.md", false);
        Sheets.panel(a, "New file", null, f, "Create", () -> {
            String n = f.getText().toString().trim();
            if (n.isEmpty() || n.contains("/")) { a.toast("Enter a simple file name"); return; }
            File out = new File(mCurrentDir, n);
            if (!out.exists() && !Lemux.writeText(out, "")) { a.toast("Couldn't create file"); return; }
            refresh();
            a.push(new FileEditScreen(a, mId, out, n, Ui.shortPath(out.getPath()), FileEditScreen.OTHER));
        }, null, null).show();
    }

    private void promptNewFolder() {
        final EditText f = Sheets.field(a, "Folder name", false);
        Sheets.panel(a, "New folder", null, f, "Create", () -> {
            String n = f.getText().toString().trim();
            if (n.isEmpty() || n.contains("/")) { a.toast("Enter a simple folder name"); return; }
            File dir = new File(mCurrentDir, n);
            if (!dir.mkdirs() && !dir.isDirectory()) { a.toast("Couldn't create folder"); return; }
            refresh();
        }, null, null).show();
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

    // ------------------------------------------------------------------ artifacts

    private void artifactsTab() {
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout filterRow = Ui.row(a);
        filterRow.setPadding(dp(16), dp(14), dp(16), dp(4));
        String[][] filters = {
            {"all", "All"},
            {"docs", "Docs"},
            {"media", "Media"},
            {"code", "Code"},
            {"cron", "Cron"},
        };
        for (final String[] f : filters) {
            boolean on = f[0].equals(mArtifactFilter);
            TextView c = Ui.chip(a, f[1]);
            c.setTextSize(13);
            c.setPadding(dp(13), dp(7), dp(13), dp(7));
            if (on) {
                c.setTextColor(Ui.ON_ACCENT);
                c.setTypeface(Ui.SEMI);
                c.setBackground(Ui.ripple(a, Ui.ACCENT, 18, 0));
            }
            c.setOnClickListener(v -> { mArtifactFilter = f[0]; refresh(); });
            filterRow.addView(c);
            if (filterRow.getChildCount() > 1) Ui.margins(c, dp(8), 0, 0, 0);
        }
        hs.addView(filterRow);
        mBody.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));

        List<Artifact> all = collectArtifacts();
        List<Artifact> filtered = new ArrayList<>();
        for (Artifact art : all) {
            if ("all".equals(mArtifactFilter) || mArtifactFilter.equals(art.category)) filtered.add(art);
        }
        if (filtered.isEmpty()) {
            LinearLayout empty = Ui.column(a);
            empty.setGravity(Gravity.CENTER_HORIZONTAL);
            empty.setPadding(dp(32), dp(56), dp(32), 0);
            empty.addView(icon(a, "file", Ui.FAINT, 28));
            String msg = all.isEmpty()
                ? "Docs, images, code, plans and cron outputs you create or share with "
                    + Agents.get(a, mId).name + " show up here."
                : "No " + mArtifactFilter + " artifacts yet.";
            TextView t = Ui.text(a, 14.5f, Ui.MUTED, msg);
            t.setGravity(Gravity.CENTER);
            t.setLineSpacing(0, 1.25f);
            t.setPadding(0, dp(12), 0, 0);
            empty.addView(t);
            mBody.addView(empty, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        java.util.Collections.sort(filtered, (x, y) -> Long.compare(y.file.lastModified(), x.file.lastModified()));
        SimpleDateFormat month = new SimpleDateFormat("MMMM yyyy", Locale.getDefault());
        Map<String, List<Artifact>> groups = new LinkedHashMap<>();
        for (Artifact art : filtered) {
            String k = month.format(new Date(art.file.lastModified()));
            List<Artifact> g = groups.get(k);
            if (g == null) { g = new ArrayList<>(); groups.put(k, g); }
            g.add(art);
        }
        for (Map.Entry<String, List<Artifact>> e : groups.entrySet()) {
            long bytes = 0;
            for (Artifact art : e.getValue()) bytes += art.file.length();
            int n = e.getValue().size();
            LinearLayout head = Ui.row(a);
            head.setPadding(dp(20), dp(18), dp(20), dp(8));
            TextView m = Ui.semi(a, 14, Ui.TEXT, e.getKey());
            head.addView(m, Ui.weight());
            head.addView(Ui.text(a, 13, Ui.FAINT, (n == 1 ? "1 item" : n + " items") + " · " + Files.size(bytes)));
            mBody.addView(head);
            LinearLayout g = group();
            for (Artifact art : e.getValue()) addToGroup(g, artifactRow(art));
            addPadded(mBody, g, 0);
        }
        TextView note = Ui.text(a, 13, Ui.FAINT, "Tap to open. Hold for chat, share or delete.");
        note.setPadding(dp(20), dp(14), dp(20), 0);
        mBody.addView(note);
    }

    private List<Artifact> collectArtifacts() {
        List<Artifact> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        File agentHome = Agents.home(mId);
        scanArtifactTree(new File(agentHome, "cron/output"), "Cron", "cron", 0, 2, out, seen);
        scanArtifactTree(new File(agentHome, "plans"), "Plans", null, 0, 2, out, seen);
        scanArtifactTree(new File(agentHome, "workspace"), "Workspace", null, 0, 2, out, seen);
        scanArtifactTree(Files.attachmentsDir(), "Chat", null, 0, 1, out, seen);

        File home = new File(Lemux.home());
        File[] top = home.listFiles();
        if (top != null) {
            for (File f : top) {
                String n = f.getName();
                if (n.startsWith(".")) continue;
                if (f.isFile()) {
                    addArtifact(f, "Workspace", null, out, seen);
                } else if (f.isDirectory() && !"tmp".equals(n) && !"attachments".equals(n)) {
                    scanArtifactTree(f, n, null, 0, 1, out, seen);
                }
            }
        }
        return out;
    }

    private void scanArtifactTree(File dir, String source, String forcedCat, int depth, int maxDepth,
                                  List<Artifact> out, Set<String> seen) {
        if (dir == null || !dir.isDirectory() || depth > maxDepth || out.size() >= 300) return;
        File[] kids = dir.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) scanArtifactTree(f, source, forcedCat, depth + 1, maxDepth, out, seen);
            else if (f.isFile()) addArtifact(f, source, forcedCat, out, seen);
            if (out.size() >= 300) return;
        }
    }

    private static void addArtifact(File f, String source, String forcedCat, List<Artifact> out, Set<String> seen) {
        if (isSecret(f)) return;
        String key;
        try { key = f.getCanonicalPath(); } catch (Exception e) { key = f.getAbsolutePath(); }
        if (!seen.add(key)) return;
        String name = f.getName();
        if ("Chat".equals(source)) name = name.replaceFirst("^\\d{8}-\\d{6}-(\\d+-)?", "");
        String cat = forcedCat != null ? forcedCat : classifyArtifact(f.getName());
        out.add(new Artifact(f, source, cat, name.isEmpty() ? f.getName() : name));
    }

    private static String classifyArtifact(String name) {
        if (Files.isImage(name) || Files.isVideo(name)) return "media";
        switch (Files.ext(name)) {
            case "mp3": case "wav": case "m4a": case "ogg": case "flac": case "opus":
                return "media";
            case "py": case "js": case "ts": case "java": case "sh": case "html": case "css":
            case "json": case "yaml": case "yml": case "toml": case "xml": case "sql": case "c": case "cpp":
                return "code";
            default:
                return "docs";
        }
    }

    private View artifactRow(final Artifact art) {
        final File f = art.file;
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(16), dp(10), dp(16), dp(10));
        row.setMinimumHeight(dp(58));
        row.setBackground(Ui.press(a));
        row.setOnClickListener(v -> openFile(f));
        row.setOnLongClickListener(v -> { entryMenu(f, false); return true; });

        FrameLayout thumb = new FrameLayout(a);
        thumb.setBackground(Ui.round(a, Ui.SURFACE2, 10, 0));
        thumb.setClipToOutline(true);
        if (Files.isImage(f.getName())) {
            ImageView i = new ImageView(a);
            i.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.addView(i, new FrameLayout.LayoutParams(MATCH, MATCH));
            Thumbs.load(a, i, f.getAbsolutePath(), dp(42));
        } else {
            TextView ext = Ui.mono(a, 9.5f, "cron".equals(art.category) ? Ui.TEXT2 : Ui.MUTED);
            ext.setText("cron".equals(art.category) ? "CRON" : badgeLabel(f));
            ext.setGravity(Gravity.CENTER);
            thumb.addView(ext, new FrameLayout.LayoutParams(MATCH, MATCH));
        }
        row.addView(thumb, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout text = Ui.column(a);
        text.setPadding(dp(12), 0, dp(8), 0);
        TextView n = Ui.text(a, 14.5f, Ui.TEXT, art.displayName);
        n.setSingleLine(true);
        n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        text.addView(n);
        text.addView(Ui.text(a, 12.5f, Ui.MUTED,
            art.source + " · " + Files.size(f.length()) + " · " + Ui.ago(f.lastModified() / 1000.0)));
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
