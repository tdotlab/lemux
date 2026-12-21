package com.termux.app.lemux;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The left drawer: every agent, each with its other chats under it, and the open agent's pages
 * along the bottom. Tapping an agent opens its main chat.
 */
final class ChatDrawer extends Dialog implements Runs.Listener {

    interface Host {
        void openPrimary(String agentId);
        void openSide(String agentId, String sessionId);
        void newSide(String agentId);
        void branchCurrent();
        void refreshSessions();
        boolean canBranch();
    }

    /** Side chats shown under an agent before "N more". */
    private static final int SHOWN = 3;
    private static final int BG = 0xFF111113;
    /** Agents whose whole list was asked for, until the app closes. */
    private static final Set<String> sOpened = new HashSet<>();

    private final LemuxActivity a;
    private final String mAgentId, mSession;
    private final Host mHost;
    private final LinearLayout mList;
    private final Drag mFrame;
    private final EditText mSearch;
    private String mFilter = "";
    private boolean mClosing;

    static ChatDrawer show(LemuxActivity a, String agentId, String session, Host host) {
        ChatDrawer d = new ChatDrawer(a, agentId, session, host);
        d.show();
        d.enter();
        return d;
    }

    private ChatDrawer(LemuxActivity activity, String agentId, String session, Host host) {
        super(activity, android.R.style.Theme_Material_Dialog_NoActionBar);
        a = activity;
        mAgentId = agentId;
        mSession = session;
        mHost = host;

        LinearLayout root = Ui.column(a);
        root.setBackgroundColor(BG);
        root.setClickable(true);
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            v.setPadding(0, insets.getSystemWindowInsetTop(), 0, insets.getSystemWindowInsetBottom());
            return insets;
        });

        LinearLayout top = Ui.row(a);
        top.setPadding(dp(20), dp(8), dp(8), dp(4));
        top.addView(Ui.semi(a, 20, Ui.TEXT, "Lemux"), Ui.weight());
        View find = Screen.iconButton(a, "search", false, v -> toggleSearch());
        find.setContentDescription("Search chats and agents");
        top.addView(find);
        View settings = Screen.iconButton(a, "sliders", false, v -> go(() -> a.push(new SettingsScreen(a))));
        settings.setContentDescription("Settings");
        top.addView(settings);
        root.addView(top, Ui.match());

        mSearch = Sheets.field(a, "Search chats and agents", false);
        mSearch.setVisibility(View.GONE);
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                mFilter = s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
        root.addView(mSearch, Ui.match());
        Ui.margins(mSearch, dp(12), dp(4), dp(12), dp(8));

        ScrollView scroll = new ScrollView(a);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);
        mList = Ui.column(a);
        mList.setPadding(dp(8), dp(4), dp(8), dp(16));
        scroll.addView(mList, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(dock(), Ui.match());

        mFrame = new Drag(a, false, () -> close(null));
        mFrame.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        View edge = new View(a);
        edge.setBackgroundColor(Ui.BORDER);
        mFrame.addView(edge, new FrameLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT, Gravity.END));

        requestWindowFeature(Window.FEATURE_NO_TITLE);
        setContentView(mFrame);
        setCanceledOnTouchOutside(true);
        Window w = getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0));
            int screen = a.getResources().getDisplayMetrics().widthPixels;
            w.setLayout(Math.min(dp(330), (int) (screen * 0.86f)), ViewGroup.LayoutParams.MATCH_PARENT);
            w.setGravity(Gravity.START);
            w.setDimAmount(0.58f);
            w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            Ui.underBars(w);
        }
        setOnDismissListener(d -> Runs.unlistenAll(this));
        Runs.listenAll(this);
        render();
        for (Agents.Agent ag : Agents.list(a)) Chats.load(a, ag.id, () -> { if (isShowing()) render(); });
    }

    private int dp(float v) { return Ui.dp(a, v); }

    // ------------------------------------------------------------------ coming and going

    private void enter() {
        if (!BotView.motion(a)) return;
        mFrame.setTranslationX(-dp(330));
        mFrame.animate().translationX(0).setDuration(190).setInterpolator(new android.view.animation.DecelerateInterpolator(1.6f)).start();
    }

    private void close(final Runnable then) {
        if (mClosing) return;
        mClosing = true;
        if (mSearch.hasFocus()) {
            InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(mSearch.getWindowToken(), 0);
        }
        if (!BotView.motion(a) || mFrame.getWidth() == 0) { super.dismiss(); if (then != null) then.run(); return; }
        if (getWindow() != null) getWindow().setDimAmount(0);
        // The page behind changes now, so what the drawer uncovers is already the new one.
        if (then != null) then.run();
        mFrame.animate().translationX(-mFrame.getWidth()).setDuration(150).setListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator x) { finish(); }
        }).start();
    }

    private void finish() {
        if (a.isFinishing() || a.isDestroyed()) return;
        super.dismiss();
    }

    private void go(Runnable then) { close(then); }

    @Override public void cancel() { close(null); }

    @Override
    public void onBackPressed() {
        if (mSearch.getVisibility() == View.VISIBLE) toggleSearch();
        else close(null);
    }

    @Override public void runChanged(Runs.Run r) {
        // Steps and text don't show here, only that a turn began or ended.
        String now = working();
        if (!now.equals(mWorking)) render();
    }

    private String mWorking = "";

    private String working() {
        StringBuilder b = new StringBuilder();
        for (String k : new java.util.TreeSet<>(Runs.runningKeys())) b.append(k).append(' ');
        return b.toString();
    }

    private void toggleSearch() {
        boolean open = mSearch.getVisibility() != View.VISIBLE;
        mSearch.setVisibility(open ? View.VISIBLE : View.GONE);
        InputMethodManager imm = (InputMethodManager) a.getSystemService(Context.INPUT_METHOD_SERVICE);
        if (open) {
            mSearch.requestFocus();
            if (imm != null) mSearch.post(() -> imm.showSoftInput(mSearch, 0));
        } else {
            if (imm != null) imm.hideSoftInputFromWindow(mSearch.getWindowToken(), 0);
            mSearch.setText("");
        }
    }

    // ------------------------------------------------------------------ the list

    private void render() {
        mWorking = working();
        mList.removeAllViews();
        List<Agents.Agent> all = Agents.list(a);
        final String home = Agents.homeAgent(a);
        // The home agent leads; the rest stay in the order they were made.
        Collections.sort(all, (x, y) -> Boolean.compare(y.id.equals(home), x.id.equals(home)));
        int shown = 0;
        for (Agents.Agent ag : all) if (agent(ag, ag.id.equals(home))) shown++;
        if (shown == 0) {
            TextView none = Ui.text(a, 14, Ui.FAINT, "Nothing matches \"" + mFilter + "\".");
            none.setPadding(dp(12), dp(14), dp(12), dp(14));
            mList.addView(none);
        }
        if (mFilter.isEmpty()) {
            TextView add = Ui.text(a, 14, Ui.MUTED, "+  New agent");
            add.setGravity(Gravity.CENTER);
            add.setBackground(Ui.dashed(a, 14));
            add.setOnClickListener(v -> go(() -> a.push(new CreateScreen(a))));
            mList.addView(add, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(46)));
            Ui.margins(add, dp(4), dp(16), dp(4), 0);
        }
    }

    /** One agent and the chats under it. False when the search leaves nothing of it. */
    private boolean agent(final Agents.Agent ag, boolean isHome) {
        final String mainId = Agents.mainChat(a, ag.id);
        boolean named = !mFilter.isEmpty() && ag.name.toLowerCase(Locale.ROOT).contains(mFilter);
        List<JSONObject> sides = new ArrayList<>();
        JSONObject main = null;
        int busySides = 0;
        for (JSONObject s : Chats.of(ag.id)) {
            String id = Json.str(s, "id");
            if (id.equals(mainId)) { main = s; continue; }
            if (Runs.isRunning(ag.id, id)) busySides++;
            if (!mFilter.isEmpty() && !named
                && !Chats.title(s).toLowerCase(Locale.ROOT).contains(mFilter)
                && !Json.str(s, "preview").toLowerCase(Locale.ROOT).contains(mFilter)) continue;
            sides.add(s);
        }
        if (!mFilter.isEmpty() && !named && sides.isEmpty()) return false;
        Collections.sort(sides, (x, y) -> {
            boolean px = x.optBoolean("pinned", false), py = y.optBoolean("pinned", false);
            return px != py ? (px ? -1 : 1) : Double.compare(Chats.active(y), Chats.active(x));
        });

        Runs.Run live = Runs.get(ag.id, mainId);
        boolean mainBusy = live != null && !live.done;
        boolean open = ag.id.equals(mAgentId) && mainId.equals(mSession);
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(8), dp(8), dp(2), dp(8));
        row.setMinimumHeight(dp(56));
        row.setBackground(open ? Ui.ripple(a, Ui.SURFACE2, 14, Ui.BORDER) : Ui.ripple(a, 0, 14, 0));

        FrameLayout face = new FrameLayout(a);
        if (Runs.running(ag.id) > 0) {
            GradientDrawable ring = Ui.round(a, 0, 20, 0);
            ring.setStroke(dp(1.5f), ag.color);
            face.setBackground(ring);
        }
        BotView bot = new BotView(a);
        bot.set(ag.shape, ag.color);
        bot.setHops(false);
        face.addView(bot, new FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER));
        row.addView(face, new LinearLayout.LayoutParams(dp(40), dp(40)));

        LinearLayout col = Ui.column(a);
        LinearLayout nameRow = Ui.row(a);
        TextView name = Ui.semi(a, 15, Ui.TEXT, ag.name);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(name, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        if (isHome) {
            TextView tag = Ui.text(a, 10.5f, Ui.FAINT, "Home");
            tag.setPadding(dp(6), dp(2), dp(6), dp(2));
            tag.setBackground(Ui.round(a, Ui.BG, 6, Ui.BORDER));
            nameRow.addView(tag);
            Ui.margins(tag, dp(8), 0, 0, 0);
        }
        col.addView(nameRow);
        String sub;
        if (mainBusy) sub = "Working · " + Ui.duration(System.currentTimeMillis() - live.started);
        else if (busySides > 0) sub = busySides == 1 ? "1 chat working" : busySides + " chats working";
        else {
            String ago = main == null ? "" : Ui.ago(Chats.active(main));
            sub = "Main chat" + (ago.isEmpty() ? "" : " · " + ago);
        }
        TextView under = Ui.text(a, 12.5f, mainBusy || busySides > 0 ? ag.color : Ui.MUTED, sub);
        under.setSingleLine(true);
        col.addView(under);
        Ui.margins(under, 0, dp(2), 0, 0);
        row.addView(col, Ui.weight());
        Ui.margins(col, dp(10), 0, dp(6), 0);
        if (!open && Runs.unread(a, ag.id, mainId)) dot(row, ag.color);
        View plus = Screen.iconButton(a, "plus", false, v -> go(() -> mHost.newSide(ag.id)));
        plus.setContentDescription("New side chat with " + ag.name);
        row.addView(plus, new LinearLayout.LayoutParams(dp(40), dp(40)));
        row.setOnClickListener(v -> go(() -> mHost.openPrimary(ag.id)));
        row.setOnLongClickListener(v -> { agentMenu(ag, isHome); return true; });
        mList.addView(row, Ui.match());
        if (mList.getChildCount() > 1) Ui.margins(row, 0, dp(6), 0, 0);

        if (!sides.isEmpty()) sides(ag, sides);
        return true;
    }

    /** The chats under an agent, along a guide line that drops from its bot. */
    private void sides(final Agents.Agent ag, List<JSONObject> sides) {
        LinearLayout nest = Ui.row(a);
        nest.setGravity(Gravity.TOP);
        View line = new View(a);
        line.setBackgroundColor(Ui.BORDER);
        nest.addView(line, new LinearLayout.LayoutParams(dp(1), ViewGroup.LayoutParams.MATCH_PARENT));
        Ui.margins(line, dp(28), 0, dp(8), dp(4));
        LinearLayout col = Ui.column(a);
        nest.addView(col, Ui.weight());

        boolean whole = !mFilter.isEmpty() || sOpened.contains(ag.id) || sides.size() <= SHOWN + 1;
        int plain = 0, hidden = 0;
        for (JSONObject s : sides) {
            String id = Json.str(s, "id");
            boolean must = id.equals(mSession) || Runs.isRunning(ag.id, id) || Runs.unread(a, ag.id, id);
            if (!whole && !must && plain >= SHOWN) { hidden++; continue; }
            plain++;
            col.addView(side(ag, s), Ui.match());
        }
        if (hidden > 0) {
            TextView more = Ui.text(a, 13, Ui.FAINT, hidden + " more");
            more.setGravity(Gravity.CENTER_VERTICAL);
            more.setPadding(dp(10), 0, dp(10), 0);
            more.setBackground(Ui.ripple(a, 0, 10, 0));
            more.setOnClickListener(v -> { sOpened.add(ag.id); render(); });
            col.addView(more, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(38)));
        }
        mList.addView(nest, Ui.match());
    }

    private View side(final Agents.Agent ag, final JSONObject s) {
        final String id = Json.str(s, "id");
        boolean open = id.equals(mSession) && ag.id.equals(mAgentId);
        boolean busy = Runs.isRunning(ag.id, id);
        boolean unread = !open && Runs.unread(a, ag.id, id);
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(10), 0, dp(10), 0);
        row.setMinimumHeight(dp(42));
        row.setBackground(open ? Ui.ripple(a, Ui.SURFACE2, 12, Ui.BORDER) : Ui.ripple(a, 0, 12, 0));
        boolean pinned = s.optBoolean("pinned", false);
        if (pinned || "telegram".equals(Json.str(s, "source"))) {
            ImageView i = Screen.icon(a, pinned ? "pin" : "plane", Ui.FAINT, 13);
            row.addView(i);
            Ui.margins(i, 0, 0, dp(8), 0);
        }
        TextView t = Ui.text(a, 14, open || unread ? Ui.TEXT : Ui.TEXT2, Chats.title(s));
        if (open || unread) t.setTypeface(Ui.MEDIUM);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(t, Ui.weight());
        if (unread) dot(row, ag.color);
        if (busy) {
            BotView.Spinner sp = new BotView.Spinner(a, ag.color);
            sp.setContentDescription("Working");
            row.addView(sp, new LinearLayout.LayoutParams(dp(14), dp(14)));
            Ui.margins(sp, dp(8), 0, 0, 0);
        } else {
            TextView when = Ui.text(a, 12, Ui.FAINT, Ui.ago(Chats.active(s)));
            row.addView(when);
            Ui.margins(when, dp(8), 0, 0, 0);
        }
        row.setOnClickListener(v -> go(() -> mHost.openSide(ag.id, id)));
        row.setOnLongClickListener(v -> { sideMenu(ag, s); return true; });
        return row;
    }

    private void dot(LinearLayout row, int color) {
        View d = new View(a);
        d.setBackground(Ui.round(a, color, 4, 0));
        d.setContentDescription("Unread");
        row.addView(d, new LinearLayout.LayoutParams(dp(7), dp(7)));
        Ui.margins(d, dp(6), 0, dp(4), 0);
    }

    // ------------------------------------------------------------------ the open agent's pages

    private View dock() {
        LinearLayout out = Ui.column(a);
        View line = new View(a);
        line.setBackgroundColor(Ui.BORDER);
        out.addView(line, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)));
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(10), dp(6), dp(10), dp(8));
        tile(row, "user", "Profile", () -> a.push(new AgentScreen(a, mAgentId)));
        tile(row, "folder", "Files", () -> a.push(new FilesScreen(a, mAgentId)));
        tile(row, "file", "Artifacts", () -> a.push(FilesScreen.artifacts(a, mAgentId)));
        tile(row, "terminal", "Terminal", () -> a.openTerminal(null));
        out.addView(row, Ui.match());
        return out;
    }

    private void tile(LinearLayout row, String icon, String label, final Runnable open) {
        LinearLayout t = Ui.column(a);
        t.setGravity(Gravity.CENTER);
        t.setPadding(dp(4), dp(9), dp(4), dp(9));
        t.setBackground(Ui.ripple(a, 0, 12, 0));
        t.addView(Screen.icon(a, icon, Ui.TEXT2, 19));
        TextView l = Ui.text(a, 11.5f, Ui.MUTED, label);
        l.setSingleLine(true);
        l.setGravity(Gravity.CENTER);
        t.addView(l);
        Ui.margins(l, 0, dp(6), 0, 0);
        t.setOnClickListener(v -> go(open));
        t.setContentDescription(label);
        row.addView(t, Ui.weight());
    }

    // ------------------------------------------------------------------ long-press menus

    private void agentMenu(final Agents.Agent ag, boolean isHome) {
        LinearLayout body = Sheets.sheetBody(a, ag.name, null);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Profile", "Soul, memory, skills, cron and channels", false, false, v -> {
            d[0].dismiss();
            go(() -> a.push(new AgentScreen(a, ag.id)));
        });
        Sheets.sheetRow(body, "New side chat", null, false, false, v -> {
            d[0].dismiss();
            go(() -> mHost.newSide(ag.id));
        });
        if (!isHome) Sheets.sheetRow(body, "Make Home", "Lemux opens on " + ag.name + "'s main chat", false, false, v -> {
            d[0].dismiss();
            Agents.setHomeAgent(a, ag.id);
            render();
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void reload(final String agentId) {
        Chats.load(a, agentId, () -> { if (isShowing()) render(); });
        mHost.refreshSessions();
    }

    private void sideMenu(final Agents.Agent ag, final JSONObject s) {
        final String id = Json.str(s, "id");
        final boolean pinned = s.optBoolean("pinned", false), open = id.equals(mSession);
        LinearLayout body = Sheets.sheetBody(a, Chats.title(s), ag.name);
        final Dialog[] d = new Dialog[1];
        final Runnable again = () -> reload(ag.id);
        Sheets.sheetRow(body, "Rename", null, false, false, v -> { d[0].dismiss(); Chats.rename(a, ag.id, id, Chats.title(s), again); });
        Sheets.sheetRow(body, pinned ? "Unpin" : "Pin", null, false, false, v -> {
            d[0].dismiss();
            Chats.patch(a, ag.id, id, Json.obj("pinned", !pinned), again);
        });
        if (open && mHost.canBranch()) Sheets.sheetRow(body, "Branch into side chat", "Copies this thread to a new chat", false, false, v -> {
            d[0].dismiss();
            go(mHost::branchCurrent);
        });
        Sheets.sheetRow(body, "Archive", "Hidden from this list, kept in Hermes", false, false, v -> {
            d[0].dismiss();
            Chats.patch(a, ag.id, id, Json.obj("archived", true), () -> gone(ag.id, open));
        });
        Sheets.sheetRow(body, "Delete", null, false, true, v -> { d[0].dismiss(); Chats.delete(a, ag.id, id, () -> gone(ag.id, open)); });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void gone(String agentId, boolean open) {
        reload(agentId);
        if (open) go(() -> mHost.openPrimary(agentId));
    }

    // ------------------------------------------------------------------ swiping

    /** A frame that notices a sideways swipe over whatever is in it: right to open, left to close.
     *  Anything under the finger that scrolls sideways itself keeps the gesture. */
    static final class Drag extends FrameLayout {
        private final boolean mRight;
        private final Runnable mDo;
        private final int mSlop;
        private float mX, mY;
        private boolean mWatch;

        Drag(Context c, boolean right, Runnable then) {
            super(c);
            mRight = right;
            mDo = then;
            mSlop = ViewConfiguration.get(c).getScaledPagingTouchSlop();
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent e) {
            switch (e.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    mX = e.getX(); mY = e.getY();
                    mWatch = !scrolls(this, mX, mY);
                    break;
                case MotionEvent.ACTION_POINTER_DOWN: mWatch = false; break;
                case MotionEvent.ACTION_MOVE: return swiped(e);
                default: break;
            }
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent e) {
            // Nothing under the finger wanted it: keep watching the same gesture here.
            if (e.getActionMasked() == MotionEvent.ACTION_MOVE) swiped(e);
            return mWatch || e.getActionMasked() == MotionEvent.ACTION_DOWN;
        }

        private boolean swiped(MotionEvent e) {
            if (!mWatch) return false;
            float dx = e.getX() - mX, dy = Math.abs(e.getY() - mY);
            if (dy > mSlop && dy > Math.abs(dx)) { mWatch = false; return false; }
            if ((mRight ? dx : -dx) < 1.5f * mSlop || Math.abs(dx) < 2 * dy) return false;
            mWatch = false;
            mDo.run();
            return true;
        }

        private static boolean scrolls(ViewGroup g, float x, float y) {
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View v = g.getChildAt(i);
                if (v.getVisibility() != VISIBLE) continue;
                float cx = x + g.getScrollX() - v.getLeft() - v.getTranslationX(), cy = y + g.getScrollY() - v.getTop() - v.getTranslationY();
                if (cx < 0 || cy < 0 || cx >= v.getWidth() || cy >= v.getHeight()) continue;
                if (v.canScrollHorizontally(1) || v.canScrollHorizontally(-1)) return true;
                if (v instanceof ViewGroup && scrolls((ViewGroup) v, cx, cy)) return true;
            }
            return false;
        }
    }
}
