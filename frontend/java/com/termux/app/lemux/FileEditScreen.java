package com.termux.app.lemux;

import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.Locale;

/** Reading and editing one of an agent's files. SOUL.md, MEMORY.md and USER.md get their own
 *  explainers, and the two memory files show Hermes's entries one card each. */
final class FileEditScreen extends Screen {

    static final int SOUL = 0, MEMORY = 1, USER = 2, OTHER = 3;
    /** Hermes's memory store splits entries on this. */
    private static final String DELIMITER = "\n§\n";

    static FileEditScreen of(LemuxActivity a, String agentId, int kind) {
        Agents.Agent ag = Agents.get(a, agentId);
        switch (kind) {
            case SOUL:
                return new FileEditScreen(a, agentId, Agents.soul(agentId), "Soul",
                    ag.name + " reads this at the start of every chat. It's who " + ag.name
                        + " is: voice, values, what to care about. Write it like you're briefing a person.", SOUL);
            case MEMORY:
                return new FileEditScreen(a, agentId, Agents.memory(agentId), "Memory",
                    "Notes " + ag.name + " keeps for itself across chats: facts, lessons, how things are set up. "
                        + ag.name + " adds and trims these on its own. You can too.", MEMORY);
            default:
                return new FileEditScreen(a, agentId, Agents.user(agentId), "You",
                    "What " + ag.name + " knows about you: name, preferences, how you like things done. "
                        + "Fix anything it got wrong.", USER);
        }
    }

    private final String mAgentId;
    private final File mFile;
    private final String mTitle, mExplainer;
    private final int mKind;
    private String mText = "";
    private long mLoadedAt;
    private boolean mRaw, mEditing;
    private LinearLayout mContent;
    private TextView mEditButton, mReadTab, mRawTab, mCount;
    private EditText mEditor;
    private ScrollView mScroll;

    FileEditScreen(LemuxActivity a, String agentId, File file, String title, String explainer, int kind) {
        super(a);
        mAgentId = agentId;
        mFile = file;
        mTitle = title;
        mExplainer = explainer;
        mKind = kind;
        mRaw = !isMarkdown();
    }

    private boolean isMarkdown() { return mFile.getName().toLowerCase(Locale.US).endsWith(".md"); }
    private boolean memoryFile() { return mKind == MEMORY || mKind == USER; }

    /** Hermes's cap for the memory files, from its config when set. */
    private int limit() {
        if (!memoryFile()) return 0;
        String key = mKind == MEMORY ? "memory_char_limit" : "user_char_limit";
        String v = Agents.config(mAgentId, "memory", key);
        try { if (v != null) return Integer.parseInt(v.trim()); } catch (NumberFormatException ignored) {}
        return mKind == MEMORY ? 2200 : 1375;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        LinearLayout right = Ui.row(a);
        View share = iconButton(a, "share", false, v -> {
            if (mFile.isFile()) Files.share(a, mFile.getAbsolutePath());
            else a.toast("Save the file first to share it");
        });
        share.setContentDescription("Share");
        right.addView(share);
        mEditButton = Ui.text(a, 15, Ui.TEXT, "Edit");
        mEditButton.setTypeface(Ui.SEMI);
        mEditButton.setPadding(dp(14), dp(10), dp(14), dp(10));
        mEditButton.setBackground(Ui.ripple(a, Ui.SURFACE, 18, 0));
        mEditButton.setOnClickListener(v -> { if (mEditing) save(); else edit(); });
        right.addView(mEditButton);
        Ui.margins(mEditButton, dp(4), 0, 0, 0);
        Agents.Agent ag = Agents.get(a, mAgentId);
        col.addView(topBar(mTitle, ag.name + " · " + Ui.shortPath(mFile.getPath()), right), new LinearLayout.LayoutParams(MATCH, WRAP));

        mScroll = new ScrollView(a);
        mScroll.setFillViewport(true);
        LinearLayout body = Ui.column(a);
        body.setPadding(0, 0, 0, dp(32));
        mScroll.addView(body, new FrameLayout.LayoutParams(MATCH, WRAP));

        if (mExplainer != null) {
            TextView ex = Ui.text(a, 14, Ui.MUTED, mExplainer);
            ex.setLineSpacing(0, 1.3f);
            addPadded(body, ex, 4);
        }

        if (isMarkdown()) {
            LinearLayout tabs = Ui.row(a);
            tabs.setPadding(dp(3), dp(3), dp(3), dp(3));
            tabs.setBackground(Ui.round(a, Ui.SURFACE, 12, 0));
            mReadTab = tab("Read", false);
            mRawTab = tab("Raw", true);
            tabs.addView(mReadTab, Ui.weight());
            tabs.addView(mRawTab, Ui.weight());
            addPadded(body, tabs, 16);
        }

        mContent = Ui.column(a);
        addPadded(body, mContent, 14);

        mCount = Ui.text(a, 12, Ui.FAINT, "");
        addPadded(body, mCount, 10);

        col.addView(mScroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        return col;
    }

    private TextView tab(String label, final boolean raw) {
        TextView t = Ui.text(a, 14, Ui.MUTED, label);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(8), 0, dp(8));
        t.setOnClickListener(v -> {
            if (mEditing) return;
            mRaw = raw;
            render();
        });
        return t;
    }

    @Override
    void onShow() {
        if (mEditing) return;
        load();
    }

    private void load() {
        String t = Lemux.readText(mFile);
        mText = t == null ? "" : t;
        mLoadedAt = mFile.lastModified();
        render();
    }

    private void render() {
        if (mContent == null) return;
        mContent.removeAllViews();
        if (mReadTab != null) {
            mReadTab.setTextColor(mRaw ? Ui.MUTED : Ui.TEXT);
            mReadTab.setTypeface(mRaw ? Ui.SANS : Ui.SEMI);
            mReadTab.setBackground(mRaw ? null : Ui.round(a, Ui.SURFACE2, 10, 0));
            mRawTab.setTextColor(mRaw ? Ui.TEXT : Ui.MUTED);
            mRawTab.setTypeface(mRaw ? Ui.SEMI : Ui.SANS);
            mRawTab.setBackground(mRaw ? Ui.round(a, Ui.SURFACE2, 10, 0) : null);
        }
        mEditButton.setText(mEditing ? "Save" : "Edit");
        mEditButton.setTextColor(mEditing ? Ui.ON_ACCENT : Ui.TEXT);
        mEditButton.setBackground(Ui.ripple(a, mEditing ? Ui.ACCENT : Ui.SURFACE, 18, 0));

        if (mEditing) {
            mContent.addView(mEditor, new LinearLayout.LayoutParams(MATCH, WRAP));
            updateCount(mEditor.getText().toString());
            return;
        }
        updateCount(mText);
        if (mText.trim().isEmpty()) {
            TextView empty = Ui.text(a, 15, Ui.FAINT, mFile.exists() ? "Empty. Tap Edit to write something." : "Not written yet. Tap Edit to start it.");
            empty.setPadding(dp(4), dp(20), dp(4), dp(20));
            mContent.addView(empty);
            return;
        }
        if (mRaw) {
            TextView t = Ui.mono(a, 13, Ui.TEXT2);
            t.setText(mText);
            t.setTextIsSelectable(true);
            t.setPadding(dp(14), dp(14), dp(14), dp(14));
            t.setBackground(Ui.round(a, Ui.CODE_BG, 14, Ui.BORDER));
            mContent.addView(t, new LinearLayout.LayoutParams(MATCH, WRAP));
            return;
        }
        if (memoryFile()) {
            String[] parts = mText.split("\\n?§\\n?");
            int n = 0;
            for (String p : parts) {
                if (p.trim().isEmpty()) continue;
                TextView t = markdown(p.trim());
                t.setPadding(dp(16), dp(14), dp(16), dp(14));
                t.setBackground(Ui.round(a, Ui.SURFACE, 16, 0));
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
                lp.topMargin = n++ == 0 ? 0 : dp(10);
                mContent.addView(t, lp);
            }
            return;
        }
        TextView t = markdown(mText);
        t.setPadding(dp(4), 0, dp(4), 0);
        mContent.addView(t, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private TextView markdown(String md) {
        TextView t = Ui.text(a, 15, Ui.TEXT);
        t.setLineSpacing(0, 1.3f);
        t.setTextIsSelectable(true);
        ChatScreen.markwon(a).setMarkdown(t, md);
        return t;
    }

    private void updateCount(String text) {
        if (mCount == null) return;
        int n = text.length();
        int limit = limit();
        if (limit > 0) {
            int entries = 0;
            for (String p : text.split("\\n?§\\n?")) if (!p.trim().isEmpty()) entries++;
            String s = String.format(Locale.US, "%,d of %,d characters · %d %s", n, limit, entries, entries == 1 ? "entry" : "entries");
            if (n > limit) s += ". Over Hermes's cap, so it can't add more until this is shorter.";
            mCount.setText(s);
            mCount.setTextColor(n > limit ? Ui.AMBER : Ui.FAINT);
        } else {
            mCount.setText(String.format(Locale.US, "%,d characters", n));
            mCount.setTextColor(Ui.FAINT);
        }
    }

    // ------------------------------------------------------------------ editing

    private void edit() {
        mEditing = true;
        mEditor = new EditText(a);
        mEditor.setTypeface(Ui.MONO);
        mEditor.setTextSize(14);
        mEditor.setTextColor(Ui.TEXT);
        mEditor.setHintTextColor(Ui.FAINT);
        mEditor.setGravity(Gravity.TOP | Gravity.START);
        mEditor.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        mEditor.setSingleLine(false);
        mEditor.setHorizontallyScrolling(false);
        mEditor.setMinLines(12);
        mEditor.setLineSpacing(0, 1.2f);
        mEditor.setPadding(dp(14), dp(14), dp(14), dp(14));
        mEditor.setBackground(Ui.round(a, Ui.CODE_BG, 14, Ui.BORDER));
        if (memoryFile()) mEditor.setHint("One entry per block. Put a line with only § between entries.");
        mEditor.setText(mText);
        mEditor.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) { updateCount(s.toString()); }
        });
        render();
        mEditor.requestFocus();
        mEditor.setSelection(mEditor.getText().length());
        android.view.inputmethod.InputMethodManager imm =
            (android.view.inputmethod.InputMethodManager) a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
        if (imm != null) imm.showSoftInput(mEditor, 0);
    }

    private boolean dirty() { return mEditing && mEditor != null && !mEditor.getText().toString().equals(mText); }

    private void save() {
        if (!dirty()) { stopEditing(); return; }
        if (mFile.exists() && mFile.lastModified() != mLoadedAt) {
            Agents.Agent ag = Agents.get(a, mAgentId);
            Sheets.panel(a, ag.name + " changed this file",
                "It was updated while you were editing. Save yours over it, or throw yours away and see the new one.", null,
                "Save mine", this::write, "See theirs", () -> { stopEditing(); load(); }).show();
            return;
        }
        write();
    }

    private void write() {
        String text = mEditor.getText().toString();
        if (!text.isEmpty() && !text.endsWith("\n")) text += "\n";
        if (!Lemux.writeText(mFile, text)) {
            a.toast("Couldn't save " + mFile.getName());
            return;
        }
        mText = text;
        mLoadedAt = mFile.lastModified();
        a.toast("Saved. New chats use it.");
        stopEditing();
    }

    private void stopEditing() {
        mEditing = false;
        mEditor = null;
        a.hideKeyboard();
        render();
    }

    @Override
    boolean onBack() {
        if (!mEditing) return false;
        if (!dirty()) { stopEditing(); return true; }
        Sheets.panel(a, "Throw away your changes?", null, null, "Discard", () -> { stopEditing(); a.pop(); }, "Keep editing", null).show();
        return true;
    }

}
