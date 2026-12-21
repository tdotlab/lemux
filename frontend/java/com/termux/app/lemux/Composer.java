package com.termux.app.lemux;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.provider.MediaStore;
import android.speech.SpeechRecognizer;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** The message box: the attachment tray and strip, the input, the mic and the send or stop
 *  button, and the dictation row that replaces them while listening. */
final class Composer {

    /** What the composer needs from the chat it sits in. */
    interface Host {
        /** A turn is running: send becomes stop when the box is empty. */
        boolean working();
        /** True when the running turn can accept mid-turn steering. */
        boolean canSteer();
        void send();
        void steer();
        void stop();
        /** A slash command picked from the popup (without args). */
        void slash(String cmd);
        /** The input or the attachments changed. */
        void changed();
        String hint();
        /** Where "Agent files" looks: the agent's working folder. */
        File agentFolder();
        /** Current chat model label shown in the compact composer pill. */
        String modelLabel();
        /** Opens the grouped per-chat model picker sheet. */
        void pickModel();
        /** How long this chat's model thinks, and what that model allows. */
        Reasoning.Level level();
        Reasoning.Can can();
        void pickLevel(Reasoning.Level level);
        /** The "Always show thinking" switch changed. */
        void thinkingShown();
    }

    private static final String[][] SLASH_COMMANDS = {
        {"/model", "Switch model"},
        {"/reasoning", "How long it thinks before answering"},
        {"/side", "Start a focused side chat"},
        {"/fork", "Branch this chat into a side chat"},
        {"/new", "Start fresh, keep soul and memory"},
        {"/files", "Browse system and workspace files"},
        {"/artifacts", "View saved docs, media and outputs"},
        {"/soul", "Edit soul and personality"},
        {"/memory", "View or edit memory"},
        {"/cron", "Scheduled cron jobs and runs"},
        {"/skills", "Skills and Skills Hub"},
        {"/channels", "Telegram, Discord, Slack and more"},
        {"/terminal", "Open integrated terminal"},
    };

    private final LemuxActivity mActivity;
    private final Host mHost;
    final View mView;
    EditText mInput;
    private SendView mSend;
    private View mMic;
    private LinearLayout mModelPill, mLevelPill;
    private TextView mModelText, mLevelText;
    private Reasoning.Bars mLevelBars;
    private MaxHeightScroll mLevelScroll;
    private LinearLayout mLevelList;
    private LinearLayout mTray;
    private MaxHeightScroll mSlashScroll;
    private LinearLayout mSlashList;
    private TextView mDictTime;
    private long mDictStarted;
    Dictation mDictation;

    // Attachments: copied into ~/attachments as soon as they are picked, sent as paths.
    private static final int REQ_MEDIA = 0x7A01, REQ_CAMERA = 0x7A02, REQ_FILES = 0x7A03;
    private final List<String> mAttachments = new ArrayList<>();
    private int mCopying;
    private HorizontalScrollView mStripScroll;
    private LinearLayout mStrip;

    Composer(LemuxActivity activity, Host host) {
        mActivity = activity;
        mHost = host;
        mView = buildComposer();
    }

    private int dp(float v) { return Ui.dp(mActivity, v); }

    String text() { return mInput.getText().toString().trim(); }

    /** Text shared from another app goes after whatever is typed already. */
    void insert(String text) {
        String now = text();
        mInput.setText(now.isEmpty() ? text : now + "\n" + text);
        mInput.setSelection(mInput.length());
    }

    boolean hasContent() { return text().length() > 0 || !mAttachments.isEmpty(); }

    /** The send button and the hint, for a turn that is running or not. */
    void update() {
        boolean w = mHost.working();
        boolean typed = hasContent();
        boolean canSteer = w && mHost.canSteer();
        mSend.setStop(w && !typed);
        mSend.setContentDescription(w && !typed ? "Stop" : canSteer ? "Steer" : "Send");
        mSend.setAlpha(w || typed ? 1f : 0.35f);
        mInput.setHint(canSteer ? "Steer this turn…" : mHost.hint());
        if (mModelText != null) {
            String label = mHost.modelLabel();
            if (label == null || label.isEmpty()) label = "Model";
            if (!label.contentEquals(mModelText.getText())) {
                mModelText.setText(label);
                mModelText.requestLayout(); // a weighted text doesn't ask for its new width itself
            }
        }
        if (mLevelPill != null) {
            Reasoning.Level l = mHost.level();
            boolean can = mHost.can().think;
            mLevelText.setText(can ? l.name : "Fixed");
            mLevelBars.set(can ? l.bars : 0);
            mLevelPill.setAlpha(can ? 1f : 0.5f);
            mLevelPill.setContentDescription(can ? "Thinking: " + l.name : "Thinking can't be changed for this model");
        }
    }

    /** The tray of attach sources, then the input in a rounded box with its tools under it. */
    private View buildComposer() {
        LinearLayout outer = Ui.column(mActivity);
        outer.setPadding(dp(12), dp(4), dp(12), dp(12));

        mSlashScroll = new MaxHeightScroll(mActivity, dp(220));
        mSlashScroll.setBackground(Ui.round(mActivity, Ui.SURFACE, 16, Ui.BORDER));
        mSlashList = Ui.column(mActivity);
        mSlashList.setPadding(0, dp(4), 0, dp(4));
        mSlashScroll.addView(mSlashList);
        mSlashScroll.setVisibility(View.GONE);
        outer.addView(mSlashScroll, Ui.match());
        Ui.margins(mSlashScroll, 0, 0, 0, dp(8));

        mLevelScroll = new MaxHeightScroll(mActivity,
            Math.min(dp(400), (int) (mActivity.getResources().getDisplayMetrics().heightPixels * 0.5f)));
        mLevelScroll.setBackground(Ui.round(mActivity, Ui.SURFACE, 16, Ui.BORDER));
        mLevelScroll.setClipToOutline(true);
        mLevelList = Ui.column(mActivity);
        mLevelList.setPadding(0, dp(4), 0, dp(4));
        mLevelScroll.addView(mLevelList);
        mLevelScroll.setVisibility(View.GONE);
        outer.addView(mLevelScroll, Ui.match());
        Ui.margins(mLevelScroll, 0, 0, 0, dp(8));

        mTray = Ui.row(mActivity);
        mTray.setVisibility(View.GONE);
        trayTile("Camera", "◉", v -> { hideTray(); takePhoto(); });
        trayTile("Photos", "▦", v -> { hideTray(); pickMedia(); });
        trayTile("Files", "▤", v -> { hideTray(); pickFiles(); });
        trayTile("Agent files", "◇", v -> { hideTray(); pickAgentFile(); });
        outer.addView(mTray, Ui.match());
        Ui.margins(mTray, 0, 0, 0, dp(8));

        LinearLayout box = Ui.column(mActivity);
        box.setBackground(Ui.round(mActivity, Ui.SURFACE, 24, Ui.BORDER));
        outer.addView(box, Ui.match());

        mStripScroll = new HorizontalScrollView(mActivity);
        mStripScroll.setHorizontalScrollBarEnabled(false);
        mStripScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        mStrip = Ui.row(mActivity);
        mStrip.setPadding(dp(12), dp(12), dp(12), 0);
        mStripScroll.addView(mStrip);
        mStripScroll.setVisibility(View.GONE);
        box.addView(mStripScroll, Ui.match());

        mInput = new EditText(mActivity);
        mInput.setTextColor(Ui.TEXT);
        mInput.setHintTextColor(Ui.FAINT);
        mInput.setTypeface(Ui.SANS);
        mInput.setTextSize(16);
        mInput.setMaxLines(6);
        mInput.setMinHeight(dp(40));
        mInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        mInput.setBackground(null);
        mInput.setPadding(dp(16), dp(12), dp(16), dp(4));
        mInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                update();
                updateSlash(s.toString());
                mHost.changed();
            }
        });
        box.addView(mInput, Ui.match());

        LinearLayout tools = Ui.row(mActivity);
        tools.setPadding(dp(8), dp(2), dp(8), dp(8));
        TextView attach = roundButton("+", Ui.SURFACE2, Ui.TEXT, "Attach photos or files");
        attach.setTextSize(20);
        attach.setTypeface(Ui.SANS);
        attach.setOnClickListener(v -> {
            if (mTray.getVisibility() == View.VISIBLE) hideTray();
            else { hideLevels(); mTray.setVisibility(View.VISIBLE); mActivity.hideKeyboard(); }
        });
        tools.addView(attach, new LinearLayout.LayoutParams(dp(34), dp(34)));

        mModelPill = Ui.row(mActivity);
        mModelPill.setPadding(dp(10), 0, dp(8), 0);
        mModelPill.setBackground(Ui.ripple(mActivity, Ui.SURFACE2, 16, Ui.BORDER));
        mModelPill.setMinimumHeight(dp(32));
        mModelText = Ui.text(mActivity, 12.5f, Ui.TEXT2, "");
        mModelText.setSingleLine(true);
        mModelText.setEllipsize(TextUtils.TruncateAt.END);
        mModelText.setMaxWidth(dp(168));
        mModelPill.addView(mModelText, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        ImageView mChev = Screen.icon(mActivity, "down", Ui.FAINT, 13);
        mModelPill.addView(mChev);
        Ui.margins(mChev, dp(4), 0, 0, 0);
        mModelPill.setContentDescription("Switch model");
        mModelPill.setOnClickListener(v -> { hideTray(); hideLevels(); mHost.pickModel(); });

        mLevelPill = Ui.row(mActivity);
        mLevelPill.setPadding(dp(10), 0, dp(10), 0);
        mLevelPill.setBackground(Ui.ripple(mActivity, Ui.SURFACE2, 16, Ui.BORDER));
        mLevelPill.setMinimumHeight(dp(32));
        mLevelBars = new Reasoning.Bars(mActivity);
        mLevelPill.addView(mLevelBars, new LinearLayout.LayoutParams(dp(14), dp(12)));
        mLevelText = Ui.text(mActivity, 12.5f, Ui.TEXT2, "");
        mLevelText.setSingleLine(true);
        mLevelPill.addView(mLevelText);
        Ui.margins(mLevelText, dp(6), 0, 0, 0);
        mLevelPill.setOnClickListener(v -> toggleLevels());

        PillRow pills = new PillRow(mActivity, dp(6));
        pills.addView(mModelPill, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        pills.addView(mLevelPill, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(32)));
        tools.addView(pills, new LinearLayout.LayoutParams(0, dp(34), 1f));
        Ui.margins(pills, dp(8), 0, dp(6), 0);
        mMic = new MicView(mActivity);
        mMic.setContentDescription("Dictate");
        mMic.setBackground(Ui.ripple(mActivity, Ui.SURFACE, 18, 0));
        mMic.setOnClickListener(v -> { hideTray(); startDictation(); });
        tools.addView(mMic, new LinearLayout.LayoutParams(dp(36), dp(36)));
        Ui.margins(mMic, dp(4), 0, dp(6), 0);
        // Phones without a speech recognition service get no mic at all.
        if (!SpeechRecognizer.isRecognitionAvailable(mActivity)) mMic.setVisibility(View.GONE);
        mSend = new SendView(mActivity);
        mSend.setBackground(Ui.ripple(mActivity, Ui.ACCENT, 18, 0));
        mSend.setOnClickListener(v -> {
            hideTray();
            if (mHost.working() && !hasContent()) mHost.stop();
            else if (mHost.working() && mHost.canSteer() && hasContent()) mHost.steer();
            else if (hasContent()) mHost.send();
        });
        tools.addView(mSend, new LinearLayout.LayoutParams(dp(36), dp(36)));
        box.addView(tools, Ui.match());

        LinearLayout dict = Ui.row(mActivity);
        dict.setPadding(dp(14), dp(2), dp(8), dp(8));
        mDictTime = Ui.mono(mActivity, 13, Ui.TEXT2);
        mDictTime.setText("0:00");
        dict.addView(mDictTime);
        Ui.margins(mDictTime, 0, 0, dp(10), 0);
        WaveView wave = new WaveView(mActivity);
        dict.addView(wave, new LinearLayout.LayoutParams(0, dp(32), 1f));
        TextView cancel = roundButton("✕", Ui.SURFACE2, Ui.TEXT, "Cancel dictation");
        cancel.setOnClickListener(v -> mDictation.stopDictation(false));
        TextView done = roundButton("✓", Ui.ACCENT, Ui.ON_ACCENT, "Done");
        done.setOnClickListener(v -> mDictation.finishDictation());
        dict.addView(cancel, new LinearLayout.LayoutParams(dp(36), dp(36)));
        dict.addView(done, new LinearLayout.LayoutParams(dp(36), dp(36)));
        Ui.margins(cancel, dp(10), 0, dp(6), 0);
        dict.setVisibility(View.GONE);
        box.addView(dict, Ui.match());
        mDictation = new Dictation(mActivity, mInput, tools, dict, wave);
        update();
        return outer;
    }

    void startDictation() {
        mDictation.startDictation();
        mDictStarted = System.currentTimeMillis();
        mActivity.mMain.removeCallbacks(mTick);
        mActivity.mMain.post(mTick);
    }

    private final Runnable mTick = new Runnable() {
        @Override
        public void run() {
            if (!mDictation.listening()) return;
            long s = (System.currentTimeMillis() - mDictStarted) / 1000;
            mDictTime.setText(String.format(Locale.US, "%d:%02d", s / 60, s % 60));
            mActivity.mMain.postDelayed(this, 500);
        }
    };

    private void hideTray() { mTray.setVisibility(View.GONE); }

    // ---------------------------------------------------------------- how long it thinks

    boolean levelsOpen() { return mLevelScroll.getVisibility() == View.VISIBLE; }
    void hideLevels() { mLevelScroll.setVisibility(View.GONE); }

    void toggleLevels() {
        if (levelsOpen()) { hideLevels(); return; }
        hideTray();
        mSlashScroll.setVisibility(View.GONE);
        mActivity.hideKeyboard();
        renderLevels();
        mLevelScroll.setVisibility(View.VISIBLE);
    }

    /** The levels with what each is for, over the message box, and whether thinking stays open. */
    private void renderLevels() {
        mLevelList.removeAllViews();
        Reasoning.Can can = mHost.can();
        Reasoning.Level now = mHost.level();
        if (!can.think) {
            TextView t = Ui.text(mActivity, 13, Ui.MUTED, "This model doesn't let you change how long it thinks.");
            t.setPadding(dp(16), dp(12), dp(16), dp(12));
            mLevelList.addView(t, Ui.match());
        } else for (final Reasoning.Level l : Reasoning.LEVELS) {
            if (l.bars == 0 && !can.stop) continue;
            boolean on = l == now;
            LinearLayout row = Ui.row(mActivity);
            row.setPadding(dp(16), 0, dp(16), 0);
            row.setMinimumHeight(dp(40));
            row.setBackground(Ui.ripple(mActivity, on ? Ui.SURFACE2 : 0, 0, 0));
            Reasoning.Bars bars = new Reasoning.Bars(mActivity);
            bars.set(l.bars);
            row.addView(bars, new LinearLayout.LayoutParams(dp(16), dp(13)));
            TextView name = Ui.text(mActivity, 14, Ui.TEXT, l.name);
            name.setTypeface(on ? Ui.SEMI : Ui.MEDIUM);
            row.addView(name);
            Ui.margins(name, dp(12), 0, dp(10), 0);
            TextView hint = Ui.text(mActivity, 13, Ui.MUTED, l.hint);
            hint.setSingleLine(true);
            hint.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(hint, Ui.weight());
            if (on) row.addView(Screen.icon(mActivity, "check", Ui.TEXT, 15));
            row.setOnClickListener(v -> { mHost.pickLevel(l); hideLevels(); update(); });
            mLevelList.addView(row, Ui.match());
        }
        View line = Sheets.divider(mActivity);
        mLevelList.addView(line);
        Ui.margins(line, 0, dp(4), 0, 0);
        View show = Sheets.switchRow(mActivity, "Always show thinking", null, Reasoning.alwaysShown(mActivity),
            on -> { Reasoning.alwaysShow(mActivity, on); mHost.thinkingShown(); });
        mLevelList.addView(show, Ui.match());
    }

    private void updateSlash(String raw) {
        if (mSlashScroll == null) return;
        if (!raw.isEmpty()) hideLevels();
        if (!raw.startsWith("/") || raw.contains(" ") || raw.contains("\n")) {
            mSlashScroll.setVisibility(View.GONE);
            return;
        }
        String q = raw.toLowerCase(Locale.US);
        mSlashList.removeAllViews();
        int shown = 0;
        for (final String[] item : SLASH_COMMANDS) {
            if (!item[0].startsWith(q)) continue;
            LinearLayout row = Ui.row(mActivity);
            row.setPadding(dp(14), dp(10), dp(14), dp(10));
            row.setBackground(Ui.press(mActivity));
            TextView cmd = Ui.mono(mActivity, 13, Ui.TEXT);
            cmd.setText(item[0]);
            cmd.setMinWidth(dp(86));
            row.addView(cmd);
            TextView desc = Ui.text(mActivity, 13, Ui.MUTED, item[1]);
            desc.setSingleLine(true);
            desc.setEllipsize(TextUtils.TruncateAt.END);
            row.addView(desc, Ui.weight());
            row.setOnClickListener(v -> {
                mInput.setText("");
                mSlashScroll.setVisibility(View.GONE);
                mHost.slash(item[0]);
            });
            mSlashList.addView(row, Ui.match());
            shown++;
        }
        mSlashScroll.setVisibility(shown > 0 ? View.VISIBLE : View.GONE);
    }

    /** One square of the attach tray: a glyph over its label. */
    private void trayTile(String label, String glyph, View.OnClickListener l) {
        LinearLayout t = Ui.column(mActivity);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, dp(12), 0, dp(10));
        t.setBackground(Ui.ripple(mActivity, Ui.SURFACE, 16, Ui.BORDER));
        TextView g = Ui.text(mActivity, 20, Ui.TEXT, glyph);
        g.setGravity(Gravity.CENTER);
        TextView n = Ui.text(mActivity, 12, Ui.MUTED, label);
        n.setGravity(Gravity.CENTER);
        n.setSingleLine(true);
        t.addView(g);
        t.addView(n);
        Ui.margins(n, 0, dp(6), 0, 0);
        t.setOnClickListener(l);
        t.setContentDescription(label);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        if (mTray.getChildCount() > 0) lp.leftMargin = dp(8);
        mTray.addView(t, lp);
    }

    /** Files the agent has in its folder, newest first; tapping one attaches its path. */
    private void pickAgentFile() {
        File dir = mHost.agentFolder();
        List<File> found = new ArrayList<>();
        collect(dir, found, 0);
        java.util.Collections.sort(found, (a, b) -> Long.compare(b.lastModified(), a.lastModified()));
        LinearLayout body = Sheets.sheetBody(mActivity, "Agent files", found.isEmpty()
            ? "Nothing in " + Ui.shortPath(dir.getAbsolutePath()) + " yet." : Ui.shortPath(dir.getAbsolutePath()));
        final Dialog[] d = new Dialog[1];
        int n = 0;
        for (final File f : found) {
            if (n++ >= 40) break;
            String rel = f.getAbsolutePath().substring(dir.getAbsolutePath().length() + 1);
            Sheets.sheetRow(body, rel, Files.size(f.length()) + "  ·  " + Ui.ago(f.lastModified() / 1000.0), false, false,
                v -> { d[0].dismiss(); add(f.getAbsolutePath()); });
        }
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private static void collect(File dir, List<File> out, int depth) {
        File[] list = dir == null ? null : dir.listFiles();
        if (list == null) return;
        for (File f : list) {
            if (f.getName().startsWith(".")) continue;
            if (f.isDirectory()) { if (depth < 2) collect(f, out, depth + 1); }
            else if (f.isFile()) out.add(f);
            if (out.size() > 400) return;
        }
    }

    // ---------------------------------------------------------------- attachments

    List<String> attachments() { return new ArrayList<>(mAttachments); }

    boolean copying() { return mCopying > 0; }

    void clearAttachments() {
        mAttachments.clear();
        refreshStrip();
    }

    /** A message that did not go out: its files come back, ahead of anything picked since. */
    void restoreAttachments(List<String> paths) {
        List<String> back = new ArrayList<>(paths);
        for (String p : mAttachments) if (!back.contains(p)) back.add(p);
        mAttachments.clear();
        mAttachments.addAll(back);
        refreshStrip();
    }

    private void pickMedia() {
        // The system photo picker where there is one (Android 13, or newer Play system updates).
        Intent pick = new Intent("android.provider.action.PICK_IMAGES")
            .putExtra("android.provider.extra.PICK_IMAGES_MAX", 10);
        if (Build.VERSION.SDK_INT >= 33 && launch(pick, REQ_MEDIA)) return;
        Intent i = new Intent(Intent.ACTION_GET_CONTENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"image/*", "video/*"})
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (!launch(Intent.createChooser(i, "Photos and videos"), REQ_MEDIA)) toast("No gallery app found");
    }

    private void pickFiles() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
            .addCategory(Intent.CATEGORY_OPENABLE)
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
        if (!launch(i, REQ_FILES)) toast("No file picker found");
    }

    private void takePhoto() {
        File f = Files.newCameraFile();
        Uri u;
        try {
            u = Files.uri(mActivity, f);
        } catch (IllegalArgumentException e) {
            toast("The camera cannot write here");
            return;
        }
        Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE).putExtra(MediaStore.EXTRA_OUTPUT, u)
            .addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri("photo", u));
        // The camera can outlive us on a small phone: keep the path where a new activity finds it.
        prefs().edit().putString("cameraFile", f.getAbsolutePath()).apply();
        if (!launch(i, REQ_CAMERA)) toast("No camera app found");
    }

    private boolean launch(Intent i, int req) {
        try {
            mActivity.startActivityForResult(i, req);
            return true;
        } catch (android.content.ActivityNotFoundException | SecurityException e) {
            return false;
        }
    }

    private SharedPreferences prefs() { return mActivity.getSharedPreferences("composer", 0); }

    /** The activity's result, if it is one of ours. */
    boolean onActivityResult(int req, int res, Intent data) {
        if (req == REQ_CAMERA) {
            String path = prefs().getString("cameraFile", null);
            prefs().edit().remove("cameraFile").apply();
            if (path == null) return true;
            File f = new File(path);
            if (res == Activity.RESULT_OK && f.length() > 0) add(path);
            else //noinspection ResultOfMethodCallIgnored
                f.delete();
            return true;
        }
        if (req != REQ_MEDIA && req != REQ_FILES) return false;
        if (res != Activity.RESULT_OK || data == null) return true;
        final List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) {
            Uri u = clip.getItemAt(i).getUri();
            if (u != null) uris.add(u);
        }
        if (uris.isEmpty() && data.getData() != null) uris.add(data.getData());
        attach(uris);
        return true;
    }

    /** Copies picked or shared files in and adds them to the message. */
    void attach(final List<Uri> uris) {
        if (uris.isEmpty()) return;
        mCopying += uris.size();
        refreshStrip();
        final android.content.Context app = mActivity.getApplicationContext();
        new Thread(() -> {
            for (Uri u : uris) {
                String path = null, err = null;
                try {
                    path = Files.copyIn(app, u).getAbsolutePath();
                } catch (Exception e) {
                    err = e.getMessage();
                }
                final String p = path, m = err;
                mActivity.runOnUiThread(() -> {
                    mCopying--;
                    if (p != null) add(p);
                    else { refreshStrip(); toast("Could not attach: " + (m == null ? "unreadable file" : m)); }
                });
            }
        }, "attach-copy").start();
    }

    private void add(String path) {
        if (!mAttachments.contains(path)) mAttachments.add(path);
        refreshStrip();
    }

    /** Thumbnails for pictures and videos, a chip for anything else, each with a remove button. */
    private void refreshStrip() {
        mStrip.removeAllViews();
        final int size = dp(64);
        for (final String p : mAttachments) {
            View v;
            boolean video = Files.isVideo(p);
            if (Files.isImage(p) || video) {
                FrameLayout f = new FrameLayout(mActivity);
                ImageView iv = new ImageView(mActivity);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                iv.setBackground(Ui.round(mActivity, Ui.SURFACE2, 12, Ui.BORDER));
                iv.setClipToOutline(true);
                f.addView(iv, new FrameLayout.LayoutParams(size, size));
                if (video) {
                    TextView play = Ui.text(mActivity, 16, 0xFFFFFFFF);
                    play.setText("▶");
                    play.setShadowLayer(6, 0, 0, 0xFF000000);
                    f.addView(play, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
                }
                ImageViewer.load(iv, p, null, size, null);
                f.addView(removeButton(p), new FrameLayout.LayoutParams(dp(22), dp(22), Gravity.TOP | Gravity.END));
                f.setContentDescription(Files.name(p));
                v = f;
                mStrip.addView(v, new LinearLayout.LayoutParams(size, size));
            } else {
                LinearLayout chip = Ui.row(mActivity);
                chip.setPadding(dp(12), 0, dp(4), 0);
                chip.setBackground(Ui.round(mActivity, Ui.SURFACE2, 12, Ui.BORDER));
                LinearLayout col = Ui.column(mActivity);
                TextView name = Ui.text(mActivity, 13, Ui.TEXT);
                name.setSingleLine(true);
                name.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                name.setMaxWidth(dp(180));
                name.setText(Files.name(p).replaceFirst("^\\d{8}-\\d{6}-(\\d+-)?", ""));
                TextView meta = Ui.text(mActivity, 11, Ui.MUTED);
                meta.setText(Files.size(new File(p).length()));
                col.addView(name);
                col.addView(meta);
                chip.addView(col);
                chip.addView(removeButton(p), new LinearLayout.LayoutParams(dp(28), dp(28)));
                Ui.margins(chip.getChildAt(1), dp(6), 0, 0, 0);
                v = chip;
                mStrip.addView(v, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, size));
            }
            Ui.margins(v, 0, 0, dp(8), 0);
        }
        if (mCopying > 0) {
            TextView t = Ui.text(mActivity, 12, Ui.MUTED);
            t.setGravity(Gravity.CENTER);
            t.setPadding(dp(12), 0, dp(12), 0);
            t.setText(mCopying == 1 ? "Copying…" : "Copying " + mCopying + "…");
            t.setBackground(Ui.round(mActivity, Ui.SURFACE2, 12, Ui.BORDER));
            mStrip.addView(t, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, size));
        }
        mStripScroll.setVisibility(mAttachments.isEmpty() && mCopying == 0 ? View.GONE : View.VISIBLE);
        update();
        mHost.changed();
    }

    private TextView removeButton(final String path) {
        TextView x = Ui.text(mActivity, 11, Ui.TEXT);
        x.setText("✕");
        x.setGravity(Gravity.CENTER);
        x.setBackground(Ui.round(mActivity, 0xCC000000, 11, 0));
        x.setContentDescription("Remove " + Files.name(path));
        x.setOnClickListener(v -> {
            mAttachments.remove(path);
            refreshStrip();
        });
        return x;
    }

    private void toast(String s) { Toast.makeText(mActivity, s, Toast.LENGTH_SHORT).show(); }

    private TextView roundButton(String glyph, int fill, int color, String description) {
        TextView t = Ui.text(mActivity, 16, color);
        t.setText(glyph);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(Ui.SEMI);
        t.setContentDescription(description);
        t.setBackground(Ui.ripple(mActivity, fill, 18, 0));
        return t;
    }
}
