package com.termux.app.lemux;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.Base64;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.noties.markwon.AbstractMarkwonPlugin;
import io.noties.markwon.LinkResolverDef;
import io.noties.markwon.Markwon;
import io.noties.markwon.MarkwonConfiguration;
import io.noties.markwon.core.MarkwonTheme;
import io.noties.markwon.ext.strikethrough.StrikethroughPlugin;
import io.noties.markwon.linkify.LinkifyPlugin;

/** One chat with one agent: its history from Hermes, the turn in flight from Runs, and the
 *  composer. New chats get their id on the first send. */
final class ChatScreen extends Screen implements Runs.Listener, Composer.Host, Gateway.Listener, ChatDrawer.Host {

    private static final int USER = 0, ASSISTANT = 1, WORK = 2, NOTE = 3, APPROVAL = 4;
    private static final int HISTORY = 400, MAX_IMAGES = 6, IMAGE_PX = 1600;

    /** One row of the chat. */
    static final class Item {
        final int type;
        String text = "";
        List<String> files = new ArrayList<>();
        double time;
        List<Runs.Step> steps = new ArrayList<>();
        long workMs;
        /** Opened or closed by hand; null follows "Always show thinking". */
        Boolean open;
        boolean failed;
        Runs.Run run;
        Item(int type) { this.type = type; }
    }

    private String mAgentId;
    private Agents.Agent mAgent;
    private String mSession;
    private String mChatProvider, mChatModel;
    /** The thinking level picked for a chat that has no id yet. */
    private String mNewLevel;
    private boolean mMain, mExists, mLoaded, mLoading, mReload, mVisible;
    private String mDraft, mTitle = "New chat", mError;

    private List<Item> mHistory = new ArrayList<>();
    private final List<Item> mLive = new ArrayList<>();
    private Boolean mLiveOpen;
    private String mListening;

    private BotView mBot, mEmptyBot;
    private TextView mTitleView, mSubView, mBanner;
    private View mDrawerDot;
    private RecyclerView mRecycler;
    private LinearLayoutManager mLayout;
    private Adapter mAdapter;
    private View mEmpty;
    private BotView.Spinner mSpinner;
    private TextView mEmptyTitle, mEmptyHint;
    private View mStarters;
    private Composer mComposer;
    private List<JSONObject> mRecent = new ArrayList<>();
    private ChatDrawer mDrawer;
    private Markwon mMarkwon;

    private final Runnable mTick = new Runnable() {
        @Override public void run() {
            if (!mVisible || a.mMain == null) return;
            Runs.Run r = ChatScreen.this.run();
            if (r != null && !r.done) {
                rebuildLive(false);
                a.mMain.postDelayed(this, 1000);
            }
        }
    };

    ChatScreen(LemuxActivity a, String agentId, String session, String draft) {
        super(a);
        mAgentId = agentId == null ? Agents.DEFAULT : agentId;
        mDraft = draft;
        setSession(session);
    }

    private void setSession(String session) {
        mSession = session;
        mMain = session != null && session.equals(Agents.mainChat(a, mAgentId));
        mExists = false;
        mLoaded = session == null;
        mHistory = new ArrayList<>();
        mError = null;
        mTitle = mMain ? (mAgent == null ? Agents.get(a, mAgentId).name : mAgent.name) : "Side chat";
        for (JSONObject s : mRecent) if (Json.str(s, "id").equals(session) && !mMain) mTitle = Chats.title(s);
    }

    private String key() { return mSession == null ? null : Runs.key(mAgentId, mSession); }

    private Runs.Run run() { return mSession == null ? null : Runs.get(mAgentId, mSession); }

    // ------------------------------------------------------------------ building

    @Override
    View build() {
        mAgent = Agents.get(a, mAgentId);
        mMarkwon = markwon(a);
        LinearLayout col = Ui.column(a);
        ChatDrawer.Drag drag = new ChatDrawer.Drag(a, true, this::openDrawer);
        drag.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout bar = Ui.row(a);
        bar.setPadding(dp(8), dp(8), dp(8), dp(6));
        bar.setMinimumHeight(dp(60));
        FrameLayout menuWrap = new FrameLayout(a);
        View menu = iconButton(a, "menu", false, v -> openDrawer());
        menu.setContentDescription("Agents and chats");
        menuWrap.addView(menu, new FrameLayout.LayoutParams(dp(44), dp(44)));
        mDrawerDot = new View(a);
        mDrawerDot.setBackground(Ui.round(a, mAgent.color, 4, 0));
        mDrawerDot.setVisibility(View.GONE);
        FrameLayout.LayoutParams dlp = new FrameLayout.LayoutParams(dp(8), dp(8), Gravity.TOP | Gravity.END);
        dlp.setMargins(0, dp(9), dp(8), 0);
        menuWrap.addView(mDrawerDot, dlp);
        bar.addView(menuWrap, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout center = Ui.row(a);
        center.setPadding(dp(8), dp(6), dp(10), dp(6));
        center.setBackground(Ui.ripple(a, 0, 14, 0));
        mBot = new BotView(a);
        mBot.setHops(false);
        center.addView(mBot, new LinearLayout.LayoutParams(dp(34), dp(34)));
        Ui.margins(mBot, 0, 0, dp(10), 0);
        LinearLayout titles = Ui.column(a);
        mTitleView = Ui.semi(a, 16, Ui.TEXT, "");
        mTitleView.setSingleLine(true);
        mTitleView.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout titleRow = Ui.row(a);
        titleRow.addView(mTitleView, new LinearLayout.LayoutParams(WRAP, WRAP));
        ImageView hChev = icon(a, "down", Ui.FAINT, 13);
        titleRow.addView(hChev);
        Ui.margins(hChev, dp(4), dp(1), 0, 0);
        titles.addView(titleRow);
        mSubView = Ui.text(a, 12.5f, Ui.MUTED, "");
        mSubView.setSingleLine(true);
        mSubView.setEllipsize(TextUtils.TruncateAt.END);
        titles.addView(mSubView);
        center.addView(titles, Ui.weight());
        center.setOnClickListener(v -> agentHeaderSheet());
        bar.addView(center, Ui.weight());

        View newSide = iconButton(a, "plus", false, v -> switchTo(null));
        newSide.setContentDescription("New side chat");
        bar.addView(newSide);
        bar.addView(iconButton(a, "dots", false, v -> menu()));
        col.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        mBanner = Ui.text(a, 13, Ui.MUTED, "");
        mBanner.setPadding(dp(16), dp(10), dp(16), dp(10));
        mBanner.setBackground(Ui.round(a, Ui.SURFACE, 14, 0));
        mBanner.setVisibility(View.GONE);
        mBanner.setOnClickListener(v -> {
            if (Gateway.get().state() == Gateway.State.FAILED) Gateway.get().ensure(a, true);
        });
        col.addView(mBanner, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(mBanner, dp(16), 0, dp(16), dp(8));

        FrameLayout body = new FrameLayout(a);
        mRecycler = new RecyclerView(a);
        mLayout = new LinearLayoutManager(a);
        mLayout.setStackFromEnd(true);
        mRecycler.setLayoutManager(mLayout);
        mRecycler.setItemAnimator(null);
        mRecycler.setClipToPadding(false);
        mRecycler.setPadding(0, dp(4), 0, dp(12));
        mAdapter = new Adapter();
        mRecycler.setAdapter(mAdapter);
        body.addView(mRecycler, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout empty = Ui.column(a);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(dp(32), 0, dp(32), dp(40));
        mEmptyBot = new BotView(a);
        mEmptyBot.set(mAgent.shape, mAgent.color);
        empty.addView(mEmptyBot, new LinearLayout.LayoutParams(dp(88), dp(88)));
        mEmptyTitle = Ui.semi(a, 21, Ui.TEXT, "");
        mEmptyTitle.setGravity(Gravity.CENTER);
        empty.addView(mEmptyTitle);
        Ui.margins(mEmptyTitle, 0, dp(18), 0, 0);
        mEmptyHint = Ui.text(a, 14, Ui.MUTED, "");
        mEmptyHint.setGravity(Gravity.CENTER);
        mEmptyHint.setLineSpacing(0, 1.25f);
        empty.addView(mEmptyHint);
        Ui.margins(mEmptyHint, 0, dp(8), 0, 0);

        HorizontalScrollView ss = new HorizontalScrollView(a);
        ss.setHorizontalScrollBarEnabled(false);
        ss.setOverScrollMode(View.OVER_SCROLL_NEVER);
        LinearLayout chips = Ui.row(a);
        chips.setPadding(dp(4), dp(2), dp(4), dp(2));
        String[][] starters = {
            {"What can you do here?", "What are the most useful things you can do for me on this phone? Keep it short."},
            {"Morning brief at 8am", "Create a daily cron job at 8 AM to give me a short morning briefing."},
            {"Check workspace files", "List the files in my home folder and summarize what's set up."},
        };
        for (final String[] st : starters) {
            TextView c = Ui.chip(a, st[0]);
            c.setOnClickListener(v -> {
                mComposer.mInput.setText(st[1]);
                mComposer.mInput.setSelection(st[1].length());
            });
            chips.addView(c);
            if (chips.getChildCount() > 1) Ui.margins(c, dp(8), 0, 0, 0);
        }
        ss.addView(chips);
        mStarters = ss;
        empty.addView(ss, new LinearLayout.LayoutParams(WRAP, WRAP));
        Ui.margins(ss, 0, dp(22), 0, 0);

        mEmpty = empty;
        body.addView(empty, new FrameLayout.LayoutParams(MATCH, MATCH));

        mSpinner = new BotView.Spinner(a, mAgent.color);
        body.addView(mSpinner, new FrameLayout.LayoutParams(dp(28), dp(28), Gravity.CENTER));

        col.addView(body, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        mComposer = new Composer(a, this);
        col.addView(mComposer.mView, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (mDraft != null) {
            mComposer.mInput.setText(mDraft);
            mComposer.mInput.setSelection(mDraft.length());
            mDraft = null;
        }
        header();
        return drag;
    }

    static Markwon markwon(Context ctx) {
        final int dp = Ui.dp(ctx, 1);
        return Markwon.builder(ctx).usePlugin(new AbstractMarkwonPlugin() {
            @Override public void configureTheme(@NonNull MarkwonTheme.Builder b) {
                b.codeTextColor(0xFFE6E6E6).codeBackgroundColor(0xFF262626)
                    .codeBlockTextColor(0xFFDADADA).codeBlockBackgroundColor(Ui.CODE_BG)
                    .codeTypeface(Ui.MONO).codeBlockTypeface(Ui.MONO).codeBlockMargin(12 * dp).linkColor(0xFF8AB4F8)
                    .blockMargin(18 * dp).bulletWidth(5 * dp).headingBreakHeight(0).thematicBreakColor(Ui.BORDER)
                    .blockQuoteColor(Ui.BORDER).listItemColor(Ui.MUTED);
            }
            @Override public void configureConfiguration(@NonNull MarkwonConfiguration.Builder b) {
                b.linkResolver((view, link) -> {
                    String p = Files.resolve(link);
                    if (p != null && new File(p).isFile()) {
                        if (Files.isImage(p)) ImageViewer.show(view.getContext(), p, null);
                        else Files.open(view.getContext(), p);
                        return;
                    }
                    new LinkResolverDef().resolve(view, link);
                });
            }
        }).usePlugin(StrikethroughPlugin.create()).usePlugin(LinkifyPlugin.create()).build();
    }

    private void header() {
        if (!built()) return;
        mAgent = Agents.get(a, mAgentId);
        mBot.set(mAgent.shape, mAgent.color);
        if (mEmptyBot != null) mEmptyBot.set(mAgent.shape, mAgent.color);
        mTitleView.setText(mMain ? mAgent.name : mTitle);
        boolean isHome = mAgentId.equals(Agents.homeAgent(a));
        if (working()) {
            mSubView.setText("Working…");
            mSubView.setTextColor(mAgent.color);
        } else if (mMain) {
            mSubView.setText(isHome ? "Home" : "Main chat");
            mSubView.setTextColor(Ui.MUTED);
        } else {
            mSubView.setText(mAgent.name + " · side chat");
            mSubView.setTextColor(Ui.MUTED);
        }
        mEmptyTitle.setText(mMain ? mAgent.name : "Side chat with " + mAgent.name);
        if (mEmptyHint != null) {
            mEmptyHint.setText(mMain
                ? "Your ongoing conversation. Memory carries across chats; tap + any time for a side chat."
                : "Focused thread for one topic or task. Keeps your main conversation clean.");
        }
        if (mStarters != null) mStarters.setVisibility(mMain && mError == null ? View.VISIBLE : View.GONE);
        if (mDrawerDot != null) {
            boolean anyOther = false;
            java.util.Set<String> unread = a.mPrefs.getStringSet("unread", new java.util.HashSet<String>());
            String cur = key();
            for (String k : unread) if (!k.equals(cur)) { anyOther = true; break; }
            mDrawerDot.setBackground(Ui.round(a, mAgent.color, 4, 0));
            mDrawerDot.setVisibility(anyOther ? View.VISIBLE : View.GONE);
        }
    }

    private void agentHeaderSheet() {
        a.hideKeyboard();
        final String homeId = Agents.homeAgent(a);
        LinearLayout body = Sheets.sheetBody(a, mAgent.name,
            mAgentId.equals(homeId) ? "Home agent" : "Tap an agent to switch");
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Open " + mAgent.name + "'s profile",
            "Soul, memory, skills, cron & channels", false, false, v -> {
                d[0].dismiss();
                a.push(new AgentScreen(a, mAgentId));
            });
        if (!mAgentId.equals(homeId)) {
            Sheets.sheetRow(body, "Make " + mAgent.name + " my Home agent",
                "Opens here when Lemux launches", false, false, v -> {
                    d[0].dismiss();
                    Agents.setHomeAgent(a, mAgentId);
                    a.toast(mAgent.name + " is now your Home agent");
                    header();
                });
        }
        List<Agents.Agent> all = Agents.list(a);
        Sheets.sheetSection(body, "AGENTS");
        for (final Agents.Agent ag : all) {
            boolean selected = ag.id.equals(mAgentId);
            String hint = ag.id.equals(homeId) ? "Home" : Agents.model(ag.id);
            Sheets.sheetRow(body, ag.name, hint, selected, false, v -> {
                d[0].dismiss();
                if (!selected) switchAgent(ag.id, Agents.mainChat(a, ag.id));
                else if (!mMain) switchTo(Agents.mainChat(a, ag.id));
            });
        }
        Sheets.sheetRow(body, "+ New agent", "Give it its own soul, memory and tools", false, false, v -> {
            d[0].dismiss();
            a.push(new CreateScreen(a));
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    // ------------------------------------------------------------------ drawer

    private void openDrawer() {
        if (mDrawer != null && mDrawer.isShowing()) return;
        a.hideKeyboard();
        mComposer.hideLevels();
        mDrawer = ChatDrawer.show(a, mAgentId, mSession, this);
    }

    @Override
    public void openPrimary(String agentId) {
        if (mAgentId.equals(agentId)) switchTo(Agents.mainChat(a, agentId));
        else switchAgent(agentId, Agents.mainChat(a, agentId));
    }

    @Override
    public void openSide(String agentId, String sessionId) {
        if (mAgentId.equals(agentId)) switchTo(sessionId);
        else switchAgent(agentId, sessionId);
    }

    @Override
    public void newSide(String agentId) {
        if (mAgentId.equals(agentId)) switchTo(null);
        else switchAgent(agentId, null);
    }

    @Override
    public boolean canBranch() { return mExists && mSession != null && !working(); }

    @Override
    public void branchCurrent() {
        if (!canBranch()) { a.toast("Send a message first before branching"); return; }
        final String src = mSession;
        a.toast("Branching into a side chat…");
        a.work(() -> {
            JSONObject forked = null;
            String err = null;
            try { forked = Hermes.forkSession(mAgentId, src, null); }
            catch (Exception e) { err = e.getMessage(); }
            final String newId = forked == null ? null : Json.str(forked, "id");
            final String error = err;
            a.ui(() -> {
                if (newId == null || newId.isEmpty()) { a.toast(error == null ? "Couldn't branch chat" : error); return; }
                Reasoning.pick(a, mAgentId, newId, Reasoning.picked(a, mAgentId, src));
                loadRecent();
                switchTo(newId);
            });
        });
    }

    @Override
    public void refreshSessions() { loadRecent(); }

    private void startFreshPrimary() {
        if (!mMain || working()) return;
        Sheets.panel(a, "Start fresh with " + mAgent.name + "?",
            "Archives the current ongoing thread and starts a clean one. " + mAgent.name + "'s soul, memory and settings stay.",
            null, "Start fresh", () -> {
                final String oldId = mSession;
                final String nextId = "lemux-main-" + Long.toString(System.currentTimeMillis(), 36);
                a.work(() -> {
                    if (mExists && oldId != null) {
                        try { Hermes.patchSession(mAgentId, oldId, Json.obj("archived", true)); } catch (Exception ignored) {}
                    }
                    Agents.setMainChat(a, mAgentId, nextId);
                    Reasoning.pick(a, mAgentId, nextId, Reasoning.picked(a, mAgentId, oldId));
                    a.ui(() -> {
                        switchTo(nextId);
                        loadRecent();
                    });
                });
            }, null, null).show();
    }

    /** Switches to another agent (and session) in place without growing the back stack. */
    void switchAgent(String agentId, String session) {
        String target = agentId == null ? Agents.DEFAULT : agentId;
        if (target.equals(mAgentId)) { switchTo(session); return; }
        unlistenRun();
        if (key() != null && key().equals(Runs.sOpen)) Runs.sOpen = null;
        if (mComposer != null && mComposer.mDictation != null && mComposer.mDictation.listening()) {
            mComposer.mDictation.stopDictation(false);
        }
        mAgentId = target;
        mNewLevel = null;
        mAgent = Agents.get(a, mAgentId);
        mRecent = Chats.of(mAgentId);
        mChatProvider = null;
        mChatModel = null;
        setSession(session);
        mLive.clear();
        mLiveOpen = null;
        if (built()) {
            header();
            mComposer.update();
            mAdapter.notifyDataSetChanged();
            if (mVisible) opened();
        }
    }

    /** Opens another chat of the same agent in place. */
    private void switchTo(String session) {
        if (session == null ? mSession == null : session.equals(mSession)) return;
        // A new side chat starts at the level of the chat it was opened from.
        mNewLevel = session == null ? Reasoning.picked(a, mAgentId, mSession) : null;
        unlistenRun();
        if (key() != null && key().equals(Runs.sOpen)) Runs.sOpen = null;
        if (mComposer.mDictation != null && mComposer.mDictation.listening()) mComposer.mDictation.stopDictation(false);
        mChatProvider = null;
        mChatModel = null;
        setSession(session);
        mLive.clear();
        mLiveOpen = null;
        header();
        mComposer.update();
        mAdapter.notifyDataSetChanged();
        if (mVisible) opened();
    }

    private void loadRecent() {
        final String agentId = mAgentId;
        Chats.load(a, agentId, () -> {
            if (!agentId.equals(mAgentId)) return;
            mRecent = Chats.of(agentId);
            for (JSONObject s : mRecent) if (Json.str(s, "id").equals(mSession) && !mMain) mTitle = Chats.title(s);
            header();
        });
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    void onShow() {
        mVisible = true;
        Gateway.get().listen(this);
        header();
        opened();
        gateway(Gateway.get().state(), Gateway.get().detail());
    }

    /** The chat came on screen, or another chat took this screen. */
    private void opened() {
        if (mSession != null) {
            Runs.sOpen = key();
            Runs.markRead(a, mAgentId, mSession);
            listenRun();
        }
        rebuildLive(false);
        load();
        loadRecent();
        learn();
        mComposer.update();
        a.mMain.removeCallbacks(mTick);
        a.mMain.postDelayed(mTick, 1000);
    }

    @Override
    void onHide() {
        mVisible = false;
        Gateway.get().unlisten(this);
        unlistenRun();
        if (key() != null && key().equals(Runs.sOpen)) Runs.sOpen = null;
        if (a.mMain != null) a.mMain.removeCallbacks(mTick);
    }

    @Override
    boolean onBack() {
        if (!mMain) {
            switchTo(Agents.mainChat(a, mAgentId));
            return true;
        }
        String homeId = Agents.homeAgent(a);
        if (!mAgentId.equals(homeId)) {
            switchAgent(homeId, Agents.mainChat(a, homeId));
            return true;
        }
        return false;
    }

    @Override
    void onDestroy() {
        if (mDrawer != null && mDrawer.isShowing()) mDrawer.dismiss();
        if (mVisible) onHide();
    }

    @Override
    Composer composer() { return mComposer; }

    private void listenRun() {
        String k = key();
        if (k == null || k.equals(mListening)) return;
        unlistenRun();
        Runs.listen(k, this);
        mListening = k;
    }

    private void unlistenRun() {
        if (mListening != null) Runs.unlisten(mListening, this);
        mListening = null;
    }

    @Override
    public void gateway(Gateway.State state, String detail) {
        if (!built()) return;
        switch (state) {
            case READY:
                mBanner.setVisibility(View.GONE);
                if (!mLoaded || mError != null) load();
                learn();
                break;
            case STARTING:
                mBanner.setText(detail.isEmpty() ? "Starting " + mAgent.name + "…" : detail + "…");
                mBanner.setTextColor(Ui.MUTED);
                mBanner.setVisibility(View.VISIBLE);
                break;
            case FAILED:
                mBanner.setText(mAgent.name + " isn't running. " + (detail.isEmpty() ? "" : detail + " ") + "Tap to try again.");
                mBanner.setTextColor(Ui.RED);
                mBanner.setVisibility(View.VISIBLE);
                break;
            default:
                mBanner.setText("Paused. Tap to reconnect.");
                mBanner.setTextColor(Ui.MUTED);
                mBanner.setVisibility(View.VISIBLE);
                mBanner.setOnClickListener(v -> Gateway.get().ensure(a, false));
                break;
        }
        empties();
    }

    @Override
    public void runChanged(Runs.Run r) {
        if (!built() || !r.key().equals(key())) return;
        rebuildLive(false);
        mComposer.update();
        if (r.done) {
            Runs.markRead(a, mAgentId, mSession);
            load();
        }
    }

    // ------------------------------------------------------------------ history

    private void load() {
        if (mSession == null) { mLoaded = true; empties(); return; }
        if (mLoading) { mReload = true; return; }
        if (!Gateway.get().ready()) { empties(); return; }
        mLoading = true;
        final String session = mSession;
        final String agentId = mAgentId;
        empties();
        a.work(() -> {
            List<Item> items = null;
            String err = null;
            String lockedModel = null, lockedProvider = null;
            boolean exists = true;
            try {
                items = map(Hermes.messages(agentId, session, HISTORY));
                try {
                    JSONObject meta = Hermes.session(agentId, session);
                    if (meta != null) {
                        String lm = Json.str(meta, "model");
                        String lp = Json.str(meta, "provider");
                        if (!lm.isEmpty()) lockedModel = lm;
                        if (!lp.isEmpty()) lockedProvider = lp;
                    }
                } catch (Exception ignored) {}
            } catch (Hermes.Error e) {
                if (e.status == 404) { items = new ArrayList<>(); exists = false; }
                else err = e.getMessage();
            } catch (Exception e) {
                err = e.getMessage();
            }
            final List<Item> got = items;
            final String error = err, lm = lockedModel, lp = lockedProvider;
            final boolean found = exists;
            a.ui(() -> {
                mLoading = false;
                if (!session.equals(mSession) || !agentId.equals(mAgentId)) { load(); return; }
                if (got != null) {
                    boolean bottom = atBottom();
                    mHistory = got;
                    mExists = found;
                    mLoaded = true;
                    mError = null;
                    if (lm != null) mChatModel = lm;
                    if (lp != null) mChatProvider = lp;
                    Runs.Run r = Runs.get(mAgentId, session);
                    if (r != null && r.done) Runs.forget(mAgentId, session);
                    rebuildLive(true);
                    if (mComposer != null) mComposer.update();
                    if (bottom || mHistory.size() == got.size()) scrollToEnd();
                } else {
                    mError = error == null ? "Couldn't load this chat" : error;
                    empties();
                }
                if (mReload) { mReload = false; load(); }
            });
        });
    }

    /** Hermes's message rows to chat rows: tool calls fold into a work row before the answer. */
    static List<Item> map(JSONArray msgs) {
        List<Item> out = new ArrayList<>();
        Item work = null;
        double workFrom = 0;
        for (int i = 0; msgs != null && i < msgs.length(); i++) {
            JSONObject m = msgs.optJSONObject(i);
            if (m == null || "hidden".equals(Json.str(m, "display_kind"))) continue;
            String role = Json.str(m, "role");
            double ts = m.optDouble("timestamp", 0);
            if (Double.isNaN(ts)) ts = 0;
            if ("user".equals(role)) {
                if (work != null) { out.add(work); work = null; }
                Item u = new Item(USER);
                Set<String> files = new LinkedHashSet<>();
                u.text = userContent(m.opt("content"), files);
                u.files.addAll(files);
                u.time = ts;
                if (u.text.isEmpty() && u.files.isEmpty()) continue;
                out.add(u);
                workFrom = ts;
            } else if ("assistant".equals(role)) {
                String text = plain(m.opt("content")).trim();
                String thought = Json.str(m, "reasoning").trim();
                if (thought.isEmpty()) thought = Json.str(m, "reasoning_content").trim();
                if (!thought.isEmpty()) {
                    if (work == null) { work = new Item(WORK); work.time = ts; }
                    work.steps.add(Runs.thought(thought));
                    if (workFrom > 0 && ts > workFrom) work.workMs = (long) ((ts - workFrom) * 1000);
                }
                JSONArray calls = m.optJSONArray("tool_calls");
                if (calls != null && calls.length() > 0) {
                    if (work == null) { work = new Item(WORK); work.time = ts; }
                    if (!text.isEmpty()) work.steps.add(note(text));
                    for (int c = 0; c < calls.length(); c++) {
                        JSONObject call = calls.optJSONObject(c);
                        if (call == null) continue;
                        JSONObject fn = call.optJSONObject("function");
                        Runs.Step s = new Runs.Step();
                        s.tool = fn != null ? Json.str(fn, "name") : Json.str(call, "name");
                        s.preview = argPreview(fn != null ? fn.opt("arguments") : null);
                        s.done = true;
                        work.steps.add(s);
                    }
                    if (workFrom > 0 && ts > workFrom) work.workMs = (long) ((ts - workFrom) * 1000);
                } else if (!text.isEmpty()) {
                    if (work != null) {
                        if (workFrom > 0 && ts > workFrom) work.workMs = (long) ((ts - workFrom) * 1000);
                        out.add(work);
                        work = null;
                    }
                    Item it = new Item(ASSISTANT);
                    it.text = text;
                    it.files = Files.mentioned(text);
                    it.time = ts;
                    out.add(it);
                }
            } else if ("tool".equals(role) && work != null && !work.steps.isEmpty()) {
                String c = plain(m.opt("content")).trim();
                Runs.Step last = work.steps.get(work.steps.size() - 1);
                if (last.tool != null) {
                    if (c.startsWith("Error")) last.failed = true;
                    if (!c.isEmpty() && last.output == null) last.output = c;
                }
            }
        }
        if (work != null) out.add(work);
        return out;
    }

    private static Runs.Step note(String text) {
        Runs.Step s = new Runs.Step();
        s.preview = text;
        s.done = true;
        return s;
    }

    private static String argPreview(Object args) {
        try {
            JSONObject o = args instanceof JSONObject ? (JSONObject) args
                : args instanceof String && ((String) args).trim().startsWith("{") ? new JSONObject((String) args) : null;
            if (o == null) return args instanceof String ? (String) args : "";
            java.util.Iterator<String> it = o.keys();
            while (it.hasNext()) {
                Object v = o.opt(it.next());
                if (v instanceof String && !((String) v).isEmpty()) return (String) v;
            }
        } catch (Exception ignored) {}
        return "";
    }

    /** A content value as text: a string, or the text parts of a list. */
    private static String plain(Object c) {
        if (c == null || c == JSONObject.NULL) return "";
        if (c instanceof JSONArray) {
            StringBuilder sb = new StringBuilder();
            JSONArray arr = (JSONArray) c;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject p = arr.optJSONObject(i);
                if (p != null && "text".equals(p.optString("type"))) {
                    if (sb.length() > 0) sb.append('\n');
                    sb.append(p.optString("text"));
                }
            }
            return sb.toString();
        }
        return String.valueOf(c);
    }

    private static String userContent(Object c, Set<String> files) {
        if (c instanceof String && ((String) c).trim().startsWith("[{")) {
            try { c = new JSONArray((String) c); } catch (Exception ignored) {}
        }
        return Files.stripAttached(plain(c), files).trim();
    }

    // ------------------------------------------------------------------ the turn in flight

    /** The rows of the running (or just finished) turn, after the history. */
    private void rebuildLive(boolean all) {
        if (!built()) return;
        boolean bottom = atBottom();
        int before = mLive.size();
        mLive.clear();
        Runs.Run r = run();
        if (r != null) {
            Item u = new Item(USER);
            u.text = r.userText == null ? "" : r.userText;
            u.files = r.files;
            u.time = r.started / 1000.0;
            mLive.add(u);
            if (!r.done || !r.steps.isEmpty()) {
                Item w = new Item(WORK);
                w.run = r;
                w.steps = new ArrayList<>(r.steps);
                w.workMs = (r.done ? r.ended : System.currentTimeMillis()) - r.started;
                w.open = mLiveOpen;
                mLive.add(w);
            }
            if (r.text.length() > 0) {
                Item t = new Item(ASSISTANT);
                t.text = r.text.toString();
                t.run = r;
                if (r.done) t.files = Files.mentioned(t.text);
                mLive.add(t);
            }
            if (r.approval != null) {
                Item ap = new Item(APPROVAL);
                ap.run = r;
                mLive.add(ap);
            }
            if (r.error != null) {
                Item n = new Item(NOTE);
                n.text = r.error;
                n.failed = !"Stopped".equals(r.error);
                mLive.add(n);
            }
        }
        int h = mHistory.size();
        if (all) {
            mAdapter.notifyDataSetChanged();
        } else {
            int same = Math.min(before, mLive.size());
            if (same > 0) mAdapter.notifyItemRangeChanged(h, same);
            if (mLive.size() > before) mAdapter.notifyItemRangeInserted(h + before, mLive.size() - before);
            else if (before > mLive.size()) mAdapter.notifyItemRangeRemoved(h + mLive.size(), before - mLive.size());
        }
        empties();
        if (bottom) scrollToEnd();
    }

    private void empties() {
        if (!built()) return;
        boolean any = !mHistory.isEmpty() || !mLive.isEmpty();
        boolean waiting = !any && mSession != null && (mLoading || (!mLoaded && Gateway.get().state() == Gateway.State.STARTING));
        mSpinner.setVisibility(waiting ? View.VISIBLE : View.GONE);
        mEmpty.setVisibility(!any && !waiting ? View.VISIBLE : View.GONE);
        if (!any && mError != null && !waiting) mEmptyTitle.setText(mError);
        else header();
    }

    private boolean atBottom() {
        return mRecycler == null || !mRecycler.canScrollVertically(1);
    }

    private void scrollToEnd() {
        final int n = mAdapter.getItemCount();
        if (n == 0) return;
        mRecycler.scrollToPosition(n - 1);
        mRecycler.post(() -> mRecycler.scrollBy(0, 1_000_000));
    }

    // ------------------------------------------------------------------ Composer.Host

    @Override public boolean working() { return mSession != null && Runs.isRunning(mAgentId, mSession); }

    @Override public boolean canSteer() {
        Runs.Run r = run();
        return r != null && !r.done && r.runId != null && !r.runId.isEmpty();
    }

    @Override public void steer() {
        final Runs.Run r = run();
        final String text = mComposer.text();
        if (r == null || text.isEmpty()) return;
        mComposer.mInput.setText("");
        a.hideKeyboard();
        Runs.steer(r, text, () -> a.toast("Sent guidance"), err -> {
            if (mComposer.text().isEmpty()) mComposer.mInput.setText(text);
            a.toast(err == null || err.isEmpty() ? "Couldn't steer this turn" : err);
        });
    }

    @Override public void slash(String cmd) {
        switch (cmd) {
            case "/model": pickModel(); break;
            case "/reasoning": if (!mComposer.levelsOpen()) mComposer.toggleLevels(); break;
            case "/side": switchTo(null); break;
            case "/fork": branchCurrent(); break;
            case "/new":
                if (mMain) startFreshPrimary();
                else switchTo(null);
                break;
            case "/files": a.push(new FilesScreen(a, mAgentId)); break;
            case "/artifacts": a.push(FilesScreen.artifacts(a, mAgentId)); break;
            case "/soul": a.push(FileEditScreen.of(a, mAgentId, FileEditScreen.SOUL)); break;
            case "/memory": a.push(FileEditScreen.of(a, mAgentId, FileEditScreen.MEMORY)); break;
            case "/cron":
            case "/routines": a.push(new RoutinesScreen(a, mAgentId)); break;
            case "/skills": a.push(new SkillsScreen(a, mAgentId)); break;
            case "/channels": a.push(new ChannelsScreen(a, mAgentId)); break;
            case "/terminal": a.openTerminal(null); break;
            default: break;
        }
    }

    private String activeProvider() {
        return mChatProvider != null && !mChatProvider.isEmpty() ? mChatProvider : Agents.provider(mAgentId);
    }

    private String activeModel() {
        return mChatModel != null && !mChatModel.isEmpty() ? mChatModel : Agents.model(mAgentId);
    }

    @Override public String modelLabel() {
        return ModelSetup.shortModelName(activeModel());
    }

    @Override public void pickModel() {
        a.hideKeyboard();
        final String session = mSession;
        final String agentId = mAgentId;
        final boolean exists = mExists;
        ModelSetup.pickModel(a, mAgent, activeProvider(), activeModel(), true, (provider, model) -> {
            mChatProvider = provider;
            mChatModel = model;
            if (mComposer != null) mComposer.update();
            header();
            String shortName = ModelSetup.shortModelName(model);
            if (exists && session != null) {
                a.work(() -> {
                    String err = null;
                    try { Hermes.lockSessionModel(agentId, session, provider, model); }
                    catch (Exception e) { err = e.getMessage(); }
                    final String error = err;
                    a.ui(() -> a.toast(error == null ? "Switched to " + shortName : "Couldn't switch model: " + error));
                });
            } else {
                a.toast("Using " + shortName + " for this chat");
            }
        });
    }

    // ------------------------------------------------------------------ how long it thinks

    private String pickedLevel() { return mSession == null ? mNewLevel : Reasoning.picked(a, mAgentId, mSession); }

    @Override public Reasoning.Level level() {
        Reasoning.Level l = Reasoning.level(pickedLevel());
        return l == null ? Reasoning.standard(mAgentId) : l;
    }

    @Override public Reasoning.Can can() { return Reasoning.can(activeProvider(), activeModel()); }

    @Override public void pickLevel(Reasoning.Level l) {
        if (mSession == null) mNewLevel = l.id;
        else Reasoning.pick(a, mAgentId, mSession, l.id);
        if (working()) a.toast(l.name + " from your next message");
    }

    @Override public void thinkingShown() { mAdapter.notifyDataSetChanged(); }

    private void learn() { Reasoning.learn(a, mAgentId, () -> { if (built()) mComposer.update(); }); }

    @Override public void changed() {}

    @Override public String hint() { return "Message " + (mAgent == null ? "Hermes" : mAgent.name); }

    @Override public File agentFolder() { return new File(Lemux.home()); }

    @Override
    public void stop() {
        Runs.stop(run());
    }

    @Override
    public void send() {
        if (working()) { a.toast("Wait for this turn to finish, or stop it."); return; }
        if (mComposer.copying()) { a.toast("Still copying attachments"); return; }
        final String text = mComposer.text();
        final List<String> files = mComposer.attachments();
        if (text.isEmpty() && files.isEmpty()) return;
        if (!Gateway.get().ready()) {
            a.toast("Hermes isn't running yet");
            Gateway.get().ensure(a, false);
            return;
        }
        if (mSession == null) {
            mSession = "lmx-" + Long.toString(System.currentTimeMillis(), 36);
            mExists = false;
            mTitle = titleFrom(text, files);
            Reasoning.pick(a, mAgentId, mSession, mNewLevel);
            mNewLevel = null;
        }
        final String session = mSession;
        final String level = can().think ? pickedLevel() : null;
        mComposer.hideLevels();
        mComposer.mInput.setText("");
        mComposer.clearAttachments();
        a.hideKeyboard();
        a.work(() -> {
            String err = ensureSession(session, text, files);
            final Object message = err == null ? message(text, files) : null;
            final String error = err;
            a.ui(() -> {
                if (error != null) {
                    if (mComposer.text().isEmpty()) mComposer.mInput.setText(text);
                    mComposer.restoreAttachments(files);
                    a.toast(error);
                    return;
                }
                String now = mSession;
                Runs.start(a, mAgentId, now, message, level, text, files);
                Runs.sOpen = key();
                listenRun();
                rebuildLive(false);
                scrollToEnd();
                mComposer.update();
                header();
                a.mMain.removeCallbacks(mTick);
                a.mMain.postDelayed(mTick, 1000);
            });
        });
    }

    private static String titleFrom(String text, List<String> files) {
        String t = text.replace('\n', ' ').trim();
        if (t.isEmpty() && !files.isEmpty()) t = Files.name(files.get(0));
        return t.length() > 60 ? t.substring(0, 59) + "…" : t;
    }

    /** Makes the session on Hermes if it isn't there yet. On a worker. */
    private String ensureSession(String session, String text, List<String> files) {
        if (mExists && session.equals(mSession)) return null;
        try {
            Hermes.session(mAgentId, session);
            mExists = true;
            return null;
        } catch (Hermes.Error e) {
            if (e.status != 404) return e.getMessage();
        } catch (Exception e) {
            return e.getMessage();
        }
        String title = mMain ? "Main chat" : titleFrom(text, files);
        try {
            Hermes.createSession(mAgentId, session, title);
            mExists = true;
            if (mChatModel != null && !mChatModel.isEmpty() && mChatProvider != null && !mChatProvider.isEmpty()) {
                try { Hermes.lockSessionModel(mAgentId, session, mChatProvider, mChatModel); } catch (Exception ignored) {}
            }
            return null;
        } catch (Exception first) {
            if (!mMain) return first.getMessage();
            // A deleted main chat's id can't be reused, so the main chat moves to the next free one.
            String base = session.replaceAll("-\\d$", "");
            for (int i = 2; i <= 9; i++) {
                final String id = base + "-" + i;
                try {
                    Hermes.createSession(mAgentId, id, title);
                    if (mChatModel != null && !mChatModel.isEmpty() && mChatProvider != null && !mChatProvider.isEmpty()) {
                        try { Hermes.lockSessionModel(mAgentId, id, mChatProvider, mChatModel); } catch (Exception ignored) {}
                    }
                } catch (Exception again) {
                    continue;
                }
                Agents.setMainChat(a, mAgentId, id);
                Reasoning.pick(a, mAgentId, id, Reasoning.picked(a, mAgentId, session));
                final CountDown wait = new CountDown();
                a.ui(() -> { mSession = id; mExists = true; wait.done(); });
                wait.await();
                return null;
            }
            return first.getMessage();
        }
    }

    /** Waits on a worker for a step posted to the main thread. */
    private static final class CountDown {
        private boolean mDone;
        synchronized void done() { mDone = true; notifyAll(); }
        synchronized void await() {
            long end = System.currentTimeMillis() + 3000;
            while (!mDone && System.currentTimeMillis() < end) {
                try { wait(500); } catch (InterruptedException e) { return; }
            }
        }
    }

    /** The text alone, or parts: the text with the attachment list, then the pictures. On a worker. */
    private static Object message(String text, List<String> paths) {
        if (paths.isEmpty()) return text;
        List<File> files = new ArrayList<>();
        for (String p : paths) files.add(new File(p));
        JSONArray parts = new JSONArray();
        String body = (text.isEmpty() ? "" : text + "\n\n") + Files.attachedBlock(files);
        JSONObject t = new JSONObject();
        Json.put(t, "type", "text");
        Json.put(t, "text", body);
        parts.put(t);
        int images = 0;
        for (String p : paths) {
            if (images >= MAX_IMAGES || !Files.isImage(p)) continue;
            Bitmap b = Files.decode(p, null, IMAGE_PX);
            if (b == null) continue;
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.JPEG, 85, out);
            JSONObject img = new JSONObject();
            Json.put(img, "type", "image_url");
            Json.put(img, "image_url", Json.obj("url", "data:image/jpeg;base64," + Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)));
            parts.put(img);
            images++;
        }
        return parts;
    }

    // ------------------------------------------------------------------ menu

    private void menu() {
        LinearLayout body = Sheets.sheetBody(a, mMain ? mAgent.name : mTitle, mMain ? "Ongoing conversation" : mAgent.name + " · side chat");
        final Dialog[] d = new Dialog[1];
        if (!mMain) {
            Sheets.sheetRow(body, "Chat with " + mAgent.name, "Back to the ongoing thread", false, false, v -> {
                d[0].dismiss();
                switchTo(Agents.mainChat(a, mAgentId));
            });
        }
        Sheets.sheetRow(body, "New side chat", "Start a focused thread", false, false, v -> {
            d[0].dismiss();
            switchTo(null);
        });
        if (canBranch()) {
            Sheets.sheetRow(body, "Branch into side chat", "Copy this thread to a new side chat", false, false, v -> {
                d[0].dismiss();
                branchCurrent();
            });
        }
        if (mExists && mSession != null && !mMain) {
            Sheets.sheetRow(body, "Rename", null, false, false, v -> {
                d[0].dismiss();
                Chats.rename(a, mAgentId, mSession, mTitle, this::loadRecent);
            });
        }
        if (mMain && !working()) {
            Sheets.sheetRow(body, "Start fresh", "Archives this thread; soul and memory stay", false, false, v -> {
                d[0].dismiss();
                startFreshPrimary();
            });
        }
        Sheets.sheetRow(body, "Switch model", activeModel(), false, false, v -> {
            d[0].dismiss();
            pickModel();
        });
        Sheets.sheetRow(body, mAgent.name + "'s profile", "Soul, memory, skills, cron and channels", false, false, v -> {
            d[0].dismiss();
            a.push(new AgentScreen(a, mAgentId));
        });
        Sheets.sheetRow(body, "Files", "System and workspace files", false, false, v -> {
            d[0].dismiss();
            a.push(new FilesScreen(a, mAgentId));
        });
        Sheets.sheetRow(body, "Artifacts", "Docs, media, code and cron outputs", false, false, v -> {
            d[0].dismiss();
            a.push(FilesScreen.artifacts(a, mAgentId));
        });
        Sheets.sheetRow(body, "Open terminal", "Integrated shell", false, false, v -> {
            d[0].dismiss();
            a.openTerminal(null);
        });
        if (mExists && mSession != null && !mMain && !working()) {
            Sheets.sheetRow(body, "Delete side chat", null, false, true, v -> {
                d[0].dismiss();
                Chats.delete(a, mAgentId, mSession, () -> switchTo(Agents.mainChat(a, mAgentId)));
            });
        }
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    // ------------------------------------------------------------------ rows

    private Item item(int pos) {
        return pos < mHistory.size() ? mHistory.get(pos) : mLive.get(pos - mHistory.size());
    }

    private int bubbleMax() {
        return (int) (a.getResources().getDisplayMetrics().widthPixels * 0.84f);
    }

    private final class Holder extends RecyclerView.ViewHolder {
        final LinearLayout box;
        TextView text;
        Holder(LinearLayout box) { super(box); this.box = box; }
    }

    private final class Adapter extends RecyclerView.Adapter<Holder> {
        @Override public int getItemCount() { return mHistory.size() + mLive.size(); }

        @Override public int getItemViewType(int pos) { return item(pos).type; }

        @NonNull @Override
        public Holder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            LinearLayout box = Ui.column(a);
            box.setLayoutParams(new RecyclerView.LayoutParams(MATCH, WRAP));
            Holder h = new Holder(box);
            if (type == ASSISTANT) {
                h.text = Ui.text(a, 15, Ui.TEXT);
                h.text.setLineSpacing(Ui.dp(a, 3), 1f);
                h.text.setTextIsSelectable(true);
            } else if (type == USER) {
                h.text = Ui.text(a, 15, Ui.TEXT);
                h.text.setLineSpacing(Ui.dp(a, 2), 1f);
                h.text.setTextIsSelectable(true);
                h.text.setMaxWidth(bubbleMax());
                GradientDrawable g = new GradientDrawable();
                g.setColor(Ui.SURFACE2);
                float r = dp(22), s = dp(6);
                g.setCornerRadii(new float[]{r, r, r, r, s, s, r, r});
                h.text.setBackground(g);
                h.text.setPadding(dp(16), dp(11), dp(16), dp(11));
            }
            return h;
        }

        @Override
        public void onBindViewHolder(@NonNull Holder h, int pos) {
            Item it = item(pos);
            h.box.removeAllViews();
            switch (it.type) {
                case USER: bindUser(h, it); break;
                case ASSISTANT: bindAssistant(h, it); break;
                case WORK: bindWork(h, it); break;
                case APPROVAL: bindApproval(h, it); break;
                default: bindNote(h, it); break;
            }
        }
    }

    private void bindUser(Holder h, final Item it) {
        h.box.setGravity(Gravity.END);
        h.box.setPadding(dp(16), dp(14), dp(16), dp(2));
        if (!it.files.isEmpty()) {
            View strip = fileStrip(it.files, true);
            h.box.addView(strip, new LinearLayout.LayoutParams(WRAP, WRAP));
            Ui.margins(strip, 0, 0, 0, dp(6));
        }
        if (!it.text.isEmpty()) {
            h.text.setText(it.text);
            h.box.addView(h.text, new LinearLayout.LayoutParams(WRAP, WRAP));
        }
        h.box.addView(meta(it.time, it.text, true));
    }

    private void bindAssistant(Holder h, final Item it) {
        h.box.setGravity(Gravity.START);
        h.box.setPadding(dp(20), dp(8), dp(20), dp(2));
        mMarkwon.setMarkdown(h.text, it.text);
        h.box.addView(h.text, new LinearLayout.LayoutParams(MATCH, WRAP));
        if (!it.files.isEmpty()) {
            View strip = fileStrip(it.files, false);
            h.box.addView(strip, new LinearLayout.LayoutParams(WRAP, WRAP));
            Ui.margins(strip, 0, dp(10), 0, 0);
        }
        if (it.run == null || it.run.done) h.box.addView(meta(it.time, it.text, false));
    }

    /** "Thought for 6 sec · 2 tools", or the live line, opening to the thinking and the steps. */
    private void bindWork(Holder h, final Item it) {
        h.box.setGravity(Gravity.START);
        h.box.setPadding(dp(16), dp(10), dp(16), dp(2));
        boolean live = it.run != null && !it.run.done;
        int tools = 0, thoughts = 0;
        for (Runs.Step s : it.steps) { if (s.tool != null) tools++; if (s.thinking) thoughts++; }
        final boolean only = thoughts == it.steps.size();
        // Shut, only the thinking (when it is always shown), or everything.
        final boolean auto = it.open == null && thoughts > 0 && Reasoning.alwaysShown(a);
        final boolean all = it.open != null && it.open;

        LinearLayout row = Ui.row(a);
        row.setPadding(dp(4), dp(6), dp(10), dp(6));
        row.setBackground(Ui.press(a));
        if (live) {
            BotView.Spinner sp = new BotView.Spinner(a, mAgent.color);
            row.addView(sp, new LinearLayout.LayoutParams(dp(16), dp(16)));
        } else {
            row.addView(icon(a, thoughts > 0 ? "spark" : "check", Ui.FAINT, 16));
        }
        String label;
        if (live) {
            Runs.Step cur = null;
            for (int i = it.steps.size() - 1; i >= 0; i--) if (!it.steps.get(i).done) { cur = it.steps.get(i); break; }
            String what = it.run.approval != null ? "Waiting for you" : cur != null && cur.tool != null ? "Using " + cur.tool
                : it.run.text.length() > 0 ? "Writing" : "Thinking";
            label = what + " · " + Ui.duration(it.workMs);
        } else {
            label = (thoughts > 0 ? "Thought" : "Worked") + (it.workMs > 0 ? " for " + Ui.duration(it.workMs) : "");
        }
        if (tools > 0) label += " · " + tools + (tools == 1 ? " tool" : " tools");
        TextView t = Ui.text(a, 13, live ? Ui.TEXT2 : Ui.MUTED, label);
        row.addView(t);
        Ui.margins(t, dp(8), 0, dp(6), 0);
        if (!it.steps.isEmpty()) {
            ImageView chev = icon(a, all || auto && only ? "down" : "chevron", Ui.FAINT, 14);
            row.addView(chev);
            row.setOnClickListener(v -> {
                it.open = auto ? !only : !all;
                if (it.run != null) mLiveOpen = it.open;
                int p = h.getAdapterPosition();
                if (p != RecyclerView.NO_POSITION) mAdapter.notifyItemChanged(p);
            });
        }
        h.box.addView(row, new LinearLayout.LayoutParams(WRAP, WRAP));

        if (!all && !auto) return;
        LinearLayout steps = Ui.column(a);
        steps.setPadding(dp(12), dp(4), 0, dp(4));
        for (Runs.Step s : it.steps) {
            if (s.thinking) {
                View v = thoughtBox(s);
                steps.addView(v, new LinearLayout.LayoutParams(MATCH, WRAP));
                Ui.margins(v, 0, dp(2), 0, dp(6));
            } else if (all) steps.addView(stepRow(s));
        }
        h.box.addView(steps, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** What the model thought: a few lines, or all of it after a tap. */
    private View thoughtBox(final Runs.Step s) {
        final TextView t = Ui.text(a, 13, Ui.MUTED, s.preview);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(dp(12), dp(9), dp(12), dp(10));
        t.setBackground(Ui.ripple(a, Ui.CODE_BG, 10, Ui.BORDER));
        t.setMaxLines(s.open ? Integer.MAX_VALUE : 8);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setOnClickListener(v -> {
            s.open = !s.open;
            t.setMaxLines(s.open ? Integer.MAX_VALUE : 8);
        });
        return t;
    }

    private View stepRow(Runs.Step s) {
        LinearLayout r = Ui.row(a);
        r.setGravity(Gravity.TOP);
        r.setPadding(0, dp(5), 0, dp(5));
        int c = s.failed ? Ui.RED : s.done ? Ui.FAINT : mAgent.color;
        View dot = new View(a);
        dot.setBackground(Ui.round(a, c, 3, 0));
        r.addView(dot, new LinearLayout.LayoutParams(dp(6), dp(6)));
        Ui.margins(dot, 0, dp(7), dp(10), 0);
        LinearLayout col = Ui.column(a);
        if (s.tool != null) {
            TextView name = Ui.mono(a, 13, s.failed ? Ui.RED : Ui.TEXT2);
            name.setText(s.tool);
            col.addView(name);
        }
        if (s.preview != null && !s.preview.isEmpty()) {
            TextView p = s.tool != null ? Ui.mono(a, 12, Ui.FAINT) : Ui.text(a, 13, Ui.MUTED);
            p.setText(s.preview.trim());
            p.setMaxLines(s.tool != null ? 2 : 6);
            p.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(p);
        }
        if (s.output != null && !s.output.isEmpty()) {
            TextView out = Ui.mono(a, 11.5f, s.failed ? Ui.RED : Ui.MUTED);
            out.setText(s.output.trim());
            out.setPadding(dp(8), dp(6), dp(8), dp(6));
            out.setBackground(Ui.round(a, Ui.CODE_BG, 8, Ui.BORDER));
            out.setMaxLines(6);
            out.setEllipsize(TextUtils.TruncateAt.END);
            col.addView(out, new LinearLayout.LayoutParams(MATCH, WRAP));
            Ui.margins(out, 0, dp(4), 0, 0);
        }
        r.addView(col, Ui.weight());
        return r;
    }

    private void bindApproval(Holder h, final Item it) {
        h.box.setPadding(dp(16), dp(10), dp(16), dp(4));
        final Runs.Run r = it.run;
        JSONObject ap = r.approval;
        if (ap == null) return;
        LinearLayout card = Ui.column(a);
        card.setPadding(dp(16), dp(14), dp(16), dp(14));
        card.setBackground(Ui.round(a, Ui.SURFACE, 18, Ui.AMBER & 0x66FFFFFF));
        card.addView(Ui.semi(a, 15, Ui.TEXT, "Run this command?"));
        String cmd = Json.str(ap, "command");
        if (!cmd.isEmpty()) {
            TextView c = Ui.mono(a, 13, Ui.TEXT2);
            c.setText(cmd);
            c.setTextIsSelectable(true);
            c.setPadding(dp(12), dp(10), dp(12), dp(10));
            c.setBackground(Ui.round(a, Ui.CODE_BG, 10, 0));
            card.addView(c, new LinearLayout.LayoutParams(MATCH, WRAP));
            Ui.margins(c, 0, dp(10), 0, 0);
        }
        String why = Json.str(ap, "description");
        if (!why.isEmpty()) {
            TextView w = Ui.text(a, 13, Ui.MUTED, why);
            card.addView(w);
            Ui.margins(w, 0, dp(8), 0, 0);
        }
        Set<String> choices = new LinkedHashSet<>();
        JSONArray cs = ap.optJSONArray("choices");
        for (int i = 0; cs != null && i < cs.length(); i++) choices.add(cs.optString(i));
        if (choices.isEmpty()) Collections.addAll(choices, "once", "always", "deny");
        LinearLayout buttons = Ui.row(a);
        if (choices.contains("deny")) approvalButton(buttons, "Deny", "deny", false, r);
        if (choices.contains("once")) approvalButton(buttons, "Allow once", "once", true, r);
        if (choices.contains("always")) approvalButton(buttons, "Always", "always", false, r);
        else if (choices.contains("session")) approvalButton(buttons, "This chat", "session", false, r);
        card.addView(buttons, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(buttons, 0, dp(12), 0, 0);
        h.box.addView(card, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private void approvalButton(LinearLayout row, String label, final String choice, boolean primary, final Runs.Run r) {
        TextView b = Ui.button(a, label, primary);
        b.setOnClickListener(v -> Runs.approve(r, choice, a::toast));
        row.addView(b, new LinearLayout.LayoutParams(0, dp(42), 1f));
        if (row.getChildCount() > 1) Ui.margins(b, dp(8), 0, 0, 0);
    }

    private void bindNote(Holder h, Item it) {
        h.box.setGravity(Gravity.CENTER_HORIZONTAL);
        h.box.setPadding(dp(24), dp(10), dp(24), dp(6));
        TextView t = Ui.text(a, 13, it.failed ? Ui.RED : Ui.FAINT, it.text);
        t.setGravity(Gravity.CENTER);
        t.setTextIsSelectable(true);
        h.box.addView(t, new LinearLayout.LayoutParams(WRAP, WRAP));
    }

    /** Time and a copy button under a message. */
    private View meta(double time, final String text, boolean right) {
        LinearLayout m = Ui.row(a);
        m.setGravity(right ? Gravity.END | Gravity.CENTER_VERTICAL : Gravity.CENTER_VERTICAL);
        if (time > 0) {
            TextView t = Ui.text(a, 12, Ui.FAINT, clock(time));
            m.addView(t);
        }
        if (text != null && !text.isEmpty()) {
            FrameLayout copy = new FrameLayout(a);
            copy.setBackground(Ui.ripple(a, 0, 14, 0));
            ImageView i = new ImageView(a);
            i.setImageDrawable(Shapes.icon(a, "copy", Ui.FAINT));
            copy.addView(i, new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
            copy.setContentDescription("Copy");
            copy.setOnClickListener(v -> copy(text));
            m.addView(copy, new LinearLayout.LayoutParams(dp(32), dp(32)));
            if (m.getChildCount() > 1) Ui.margins(copy, dp(2), 0, 0, 0);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(right ? WRAP : MATCH, WRAP);
        m.setLayoutParams(lp);
        return m;
    }

    private static String clock(double epochSec) {
        java.text.DateFormat f = java.text.DateFormat.getTimeInstance(java.text.DateFormat.SHORT, Locale.getDefault());
        long ms = (long) (epochSec * 1000);
        String t = f.format(new java.util.Date(ms));
        if (System.currentTimeMillis() - ms > 20 * 3600_000L) {
            t = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM, Locale.getDefault()).format(new java.util.Date(ms)) + ", " + t;
        }
        return t;
    }

    private void copy(String text) {
        ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm == null) return;
        cm.setPrimaryClip(ClipData.newPlainText("Lemux", text));
        a.toast("Copied");
    }

    /** Pictures as thumbnails, everything else as chips. Tap to open, long-press to share. */
    private View fileStrip(List<String> files, boolean right) {
        FlowLayout flow = new FlowLayout(a, dp(6));
        for (final String p : files) {
            final boolean exists = new File(p).isFile();
            if (exists && (Files.isImage(p) || Files.isVideo(p))) {
                FrameLayout f = new FrameLayout(a);
                f.setBackground(Ui.round(a, Ui.SURFACE2, 14, 0));
                f.setClipToOutline(true);
                ImageView iv = new ImageView(a);
                iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
                f.addView(iv, new FrameLayout.LayoutParams(MATCH, MATCH));
                ImageViewer.load(iv, p, null, 360, null);
                f.setOnClickListener(v -> {
                    if (Files.isImage(p)) ImageViewer.show(a, p, null);
                    else Files.open(a, p);
                });
                f.setOnLongClickListener(v -> { Files.share(a, p); return true; });
                flow.addView(f, new ViewGroup.LayoutParams(dp(96), dp(96)));
            } else {
                LinearLayout chip = Ui.row(a);
                chip.setPadding(dp(10), dp(8), dp(12), dp(8));
                chip.setBackground(Ui.ripple(a, Ui.SURFACE2, 14, Ui.BORDER));
                chip.addView(icon(a, "file", Ui.MUTED, 16));
                LinearLayout col = Ui.column(a);
                TextView n = Ui.text(a, 13, exists ? Ui.TEXT2 : Ui.FAINT, Files.name(p));
                n.setSingleLine(true);
                n.setEllipsize(TextUtils.TruncateAt.MIDDLE);
                n.setMaxWidth(dp(180));
                col.addView(n);
                if (exists) col.addView(Ui.text(a, 11, Ui.FAINT, Files.size(new File(p).length())));
                chip.addView(col);
                Ui.margins(col, dp(8), 0, 0, 0);
                chip.setOnClickListener(v -> Files.open(a, p));
                chip.setOnLongClickListener(v -> { Files.share(a, p); return true; });
                flow.addView(chip, new ViewGroup.LayoutParams(WRAP, WRAP));
            }
        }
        if (!right) return flow;
        LinearLayout wrap = Ui.row(a);
        wrap.setGravity(Gravity.END);
        wrap.addView(flow, new LinearLayout.LayoutParams(WRAP, WRAP));
        return wrap;
    }
}
