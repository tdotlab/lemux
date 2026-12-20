package com.termux.app.lemux;

import android.app.Dialog;
import android.graphics.Typeface;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Every agent with its chats hanging off it, the way the mockups draw them. */
final class HomeScreen extends Screen implements Gateway.Listener, Runs.Listener {

    /** Sessions per agent, kept between visits so the list paints at once. */
    private static final Map<String, List<JSONObject>> sCache = new HashMap<>();

    private LinearLayout mList;
    private LinearLayout mSearchRow;
    private EditText mSearch;
    private String mFilter = "";
    private final Set<String> mExpanded = new HashSet<>();
    private List<Agents.Agent> mAgents = new ArrayList<>();
    private boolean mLoading, mVisible;

    HomeScreen(LemuxActivity a) { super(a); }

    @Override
    View build() {
        FrameLayout root = new FrameLayout(a);
        LinearLayout col = Ui.column(a);

        LinearLayout bar = Ui.row(a);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        bar.setMinimumHeight(dp(60));
        bar.addView(iconButton(a, "sliders", true, v -> a.push(new SettingsScreen(a))));
        TextView title = Ui.semi(a, 17, Ui.TEXT, "Lemux");
        title.setGravity(Gravity.CENTER);
        bar.addView(title, Ui.weight());
        bar.addView(iconButton(a, "search", false, v -> toggleSearch()));
        bar.addView(iconButton(a, "terminal", false, v -> a.openTerminal(null)));
        col.addView(bar, new LinearLayout.LayoutParams(MATCH, WRAP));

        mSearchRow = Ui.row(a);
        mSearchRow.setPadding(dp(16), 0, dp(16), dp(8));
        mSearch = Sheets.field(a, "Search chats and agents", false);
        mSearch.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int af) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable s) {
                mFilter = s.toString().trim().toLowerCase(Locale.ROOT);
                render();
            }
        });
        mSearchRow.addView(mSearch, Ui.weight());
        mSearchRow.setVisibility(View.GONE);
        col.addView(mSearchRow, new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(a);
        mList = Ui.column(a);
        mList.setPadding(0, 0, 0, dp(110));
        scroll.addView(mList, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));
        root.addView(col, new FrameLayout.LayoutParams(MATCH, MATCH));

        LinearLayout fab = Ui.row(a);
        fab.setGravity(Gravity.CENTER);
        fab.setPadding(dp(20), 0, dp(24), 0);
        fab.setBackground(Ui.ripple(a, Ui.ACCENT, 20, 0));
        fab.setElevation(dp(6));
        fab.addView(icon(a, "plus", Ui.ON_ACCENT, 20));
        TextView ft = Ui.semi(a, 16, Ui.ON_ACCENT, "New chat");
        fab.addView(ft);
        Ui.margins(ft, dp(8), 0, 0, 0);
        fab.setOnClickListener(v -> newChat());
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(WRAP, dp(58), Gravity.BOTTOM | Gravity.END);
        flp.setMargins(0, 0, dp(18), dp(22));
        root.addView(fab, flp);
        return root;
    }

    @Override
    void onShow() {
        mVisible = true;
        Gateway.get().listen(this);
        Runs.listenAll(this);
        render();
        load();
    }

    @Override
    void onHide() {
        mVisible = false;
        Gateway.get().unlisten(this);
        Runs.unlistenAll(this);
    }

    @Override
    boolean onBack() {
        if (mSearchRow.getVisibility() == View.VISIBLE) { toggleSearch(); return true; }
        return false;
    }

    @Override
    public void gateway(Gateway.State state, String detail) {
        if (!mVisible) return;
        render();
        if (state == Gateway.State.READY) load();
    }

    @Override
    public void runChanged(Runs.Run r) {
        if (!mVisible) return;
        if (r.done) load(); else render();
    }

    private void toggleSearch() {
        boolean show = mSearchRow.getVisibility() != View.VISIBLE;
        mSearchRow.setVisibility(show ? View.VISIBLE : View.GONE);
        if (show) {
            mSearch.requestFocus();
            android.view.inputmethod.InputMethodManager imm = (android.view.inputmethod.InputMethodManager)
                a.getSystemService(android.content.Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(mSearch, 0);
        } else {
            mSearch.setText("");
            a.hideKeyboard();
        }
    }

    // ------------------------------------------------------------------ data

    private void load() {
        mAgents = Agents.list(a);
        if (mLoading || !Gateway.get().ready()) { render(); return; }
        mLoading = true;
        final List<Agents.Agent> agents = new ArrayList<>(mAgents);
        a.work(() -> {
            final Map<String, List<JSONObject>> got = new HashMap<>();
            for (Agents.Agent ag : agents) {
                try {
                    JSONArray arr = Hermes.sessions(ag.id, 80);
                    List<JSONObject> l = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject s = arr.optJSONObject(i);
                        if (s != null && !s.optBoolean("archived", false) && !s.optBoolean("hidden", false)) l.add(s);
                    }
                    got.put(ag.id, l);
                } catch (Exception ignored) {
                    // This profile isn't answering yet; keep what we had.
                }
            }
            a.ui(() -> {
                mLoading = false;
                sCache.putAll(got);
                render();
            });
        });
    }

    private static double active(JSONObject s) {
        double t = s.optDouble("last_active", 0);
        if (Double.isNaN(t) || t <= 0) t = s.optDouble("started_at", 0);
        return Double.isNaN(t) ? 0 : t;
    }

    static String title(JSONObject s) {
        String t = Json.str(s, "title");
        if (t.isEmpty()) t = Json.str(s, "preview");
        if (t.isEmpty()) t = "New chat";
        return t.replace('\n', ' ');
    }

    // ------------------------------------------------------------------ drawing

    private void render() {
        if (!built()) return;
        mList.removeAllViews();
        statusCard();
        boolean fresh = mAgents.size() <= 1 && !a.mPrefs.getBoolean("freshDismissed", false) && mFilter.isEmpty();
        if (fresh) freshCard();
        for (Agents.Agent ag : mAgents) agentBlock(ag);
        if (mFilter.isEmpty()) newAgentRow();
    }

    private void statusCard() {
        Gateway.State st = Gateway.get().state();
        if (st == Gateway.State.READY) return;
        LinearLayout card = Ui.column(a);
        card.setBackground(Ui.round(a, Ui.SURFACE, 18, Ui.BORDER));
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        LinearLayout top = Ui.row(a);
        if (st == Gateway.State.FAILED) {
            top.addView(Ui.semi(a, 15, Ui.RED, "Hermes isn't answering"), Ui.weight());
        } else {
            BotView.Spinner sp = new BotView.Spinner(a, Ui.MUTED);
            top.addView(sp, new LinearLayout.LayoutParams(dp(18), dp(18)));
            String d = Gateway.get().detail();
            TextView t = Ui.text(a, 14, Ui.TEXT2, d.isEmpty() ? "Starting Hermes" : d);
            top.addView(t, Ui.weight());
            Ui.margins(t, dp(10), 0, 0, 0);
        }
        card.addView(top);
        if (st == Gateway.State.FAILED) {
            TextView d = Ui.mono(a, 12, Ui.MUTED);
            d.setText(Gateway.get().detail());
            card.addView(d);
            Ui.margins(d, 0, dp(6), 0, dp(10));
            LinearLayout b = Ui.row(a);
            TextView retry = Ui.button(a, "Retry", true);
            retry.setOnClickListener(v -> Gateway.get().ensure(a, true));
            TextView term = Ui.button(a, "Open terminal", false);
            term.setOnClickListener(v -> a.openTerminal(null));
            b.addView(retry);
            b.addView(term);
            Ui.margins(term, dp(10), 0, 0, 0);
            card.addView(b);
        } else if (st == Gateway.State.STOPPED) {
            ((TextView) top.getChildAt(1)).setText("Hermes is stopped");
        }
        addPadded(mList, card, 4);
    }

    private void freshCard() {
        LinearLayout card = Ui.column(a);
        card.setBackground(Ui.round(a, Ui.SURFACE, 22, Ui.BORDER));
        card.setPadding(dp(20), dp(16), dp(16), dp(20));
        LinearLayout top = Ui.row(a);
        top.setGravity(Gravity.TOP);
        LinearLayout bots = Ui.row(a);
        for (int i = 1; i <= 5; i++) {
            BotView b = new BotView(a);
            b.set(Shapes.BOTS[i], Ui.COLOURS[i]);
            bots.addView(b, new LinearLayout.LayoutParams(dp(38), dp(38)));
            Ui.margins(b, 0, 0, dp(6), 0);
        }
        top.addView(bots, Ui.weight());
        View x = iconButton(a, "x", false, v -> {
            a.mPrefs.edit().putBoolean("freshDismissed", true).apply();
            render();
        });
        x.setContentDescription("Close");
        x.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        top.addView(x);
        card.addView(top);
        TextView h = Ui.semi(a, 18, Ui.TEXT, "Make another agent");
        card.addView(h);
        Ui.margins(h, 0, dp(14), 0, 0);
        TextView t = Ui.text(a, 14, Ui.MUTED, "Each one gets its own personality, memory, tools and chats. Hermes stays in charge of the house.");
        t.setLineSpacing(0, 1.2f);
        card.addView(t);
        Ui.margins(t, 0, dp(6), 0, dp(14));
        LinearLayout b = Ui.row(a);
        TextView make = Ui.button(a, "New agent", true);
        make.setOnClickListener(v -> a.push(new CreateScreen(a)));
        b.addView(make);
        TextView ask = Ui.text(a, 14, Ui.TEXT2, "Or ask Hermes to make one");
        ask.setPadding(dp(14), dp(12), dp(8), dp(12));
        ask.setOnClickListener(v -> openMain(Agents.get(a, Agents.DEFAULT),
            "Make me a new agent: a separate Hermes profile with its own SOUL.md. It should "));
        b.addView(ask);
        card.addView(b);
        addPadded(mList, card, 8);

        TextView label = sectionLabel("TRY ASKING");
        mList.addView(label);
        HorizontalScrollView hs = new HorizontalScrollView(a);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout chips = Ui.row(a);
        chips.setPadding(dp(16), 0, dp(16), 0);
        String[][] asks = {
            {"Remind me every morning what's on today", "Every morning at 8, remind me what's on today."},
            {"Connect me on Telegram", "Help me connect you to Telegram so I can message you there."},
            {"Show tips", "What are the most useful things you can do for me here? Keep it short."},
        };
        for (final String[] s : asks) {
            TextView c = Ui.chip(a, s[0]);
            c.setOnClickListener(v -> openMain(Agents.get(a, Agents.DEFAULT), s[1]));
            chips.addView(c);
            Ui.margins(c, 0, 0, dp(8), 0);
        }
        hs.addView(chips);
        mList.addView(hs, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    private boolean matches(String s) {
        return mFilter.isEmpty() || (s != null && s.toLowerCase(Locale.ROOT).contains(mFilter));
    }

    private void agentBlock(final Agents.Agent ag) {
        List<JSONObject> sessions = sCache.containsKey(ag.id) ? sCache.get(ag.id) : new ArrayList<JSONObject>();
        final String mainId = Agents.mainChat(a, ag.id);
        JSONObject main = null;
        List<JSONObject> others = new ArrayList<>();
        for (JSONObject s : sessions) {
            if (mainId.equals(Json.str(s, "id"))) main = s;
            else others.add(s);
        }
        Collections.sort(others, (x, y) -> {
            boolean px = x.optBoolean("pinned", false), py = y.optBoolean("pinned", false);
            if (px != py) return px ? -1 : 1;
            return Double.compare(active(y), active(x));
        });
        boolean agentMatches = matches(ag.name);
        if (!mFilter.isEmpty()) {
            List<JSONObject> keep = new ArrayList<>();
            for (JSONObject s : others) if (agentMatches || matches(title(s)) || matches(Json.str(s, "preview"))) keep.add(s);
            others = keep;
            boolean mainMatches = agentMatches || matches("main chat") || (main != null && matches(Json.str(main, "preview")));
            if (!mainMatches && others.isEmpty()) return;
        }

        // Cohesive agent card: tap header/preview for the agent's primary chat, sliders for profile.
        LinearLayout card = Ui.column(a);
        card.setBackground(Ui.round(a, Ui.SURFACE, 20, Ui.BORDER));
        card.setClipToOutline(true);

        LinearLayout head = Ui.row(a);
        head.setPadding(dp(16), dp(14), dp(8), dp(12));
        head.setBackground(Ui.press(a));
        head.setOnClickListener(v -> openMain(ag, null));
        BotView bot = new BotView(a);
        bot.set(ag.shape, ag.color);
        bot.setHops(false);
        head.addView(bot, new LinearLayout.LayoutParams(dp(42), dp(42)));
        LinearLayout names = Ui.column(a);
        LinearLayout titleLine = Ui.row(a);
        titleLine.addView(Ui.semi(a, 17, Ui.TEXT, ag.name));
        double last = main == null ? 0 : active(main);
        for (JSONObject s : others) last = Math.max(last, active(s));
        boolean mainUnread = main != null && Runs.unread(a, ag.id, mainId);
        if (mainUnread) {
            View dot = new View(a);
            dot.setBackground(Ui.round(a, ag.color, 4, 0));
            titleLine.addView(dot, new LinearLayout.LayoutParams(dp(8), dp(8)));
            Ui.margins(dot, dp(8), 0, 0, 0);
        }
        names.addView(titleLine);
        int running = Runs.running(ag.id);
        String sub = running > 0 ? running + (running == 1 ? " chat working" : " chats working") : modelLine(ag);
        TextView st = Ui.text(a, 12.5f, running > 0 ? ag.color : Ui.FAINT, sub);
        st.setSingleLine(true);
        st.setEllipsize(TextUtils.TruncateAt.END);
        names.addView(st);
        Ui.margins(st, 0, dp(2), 0, 0);
        head.addView(names, Ui.weight());
        Ui.margins(names, dp(12), 0, dp(6), 0);
        if (last > 0) head.addView(Ui.text(a, 12, Runs.isRunning(ag.id, mainId) ? ag.color : Ui.FAINT,
            Runs.isRunning(ag.id, mainId) ? "live" : Ui.ago(last)));
        View profileBtn = iconButton(a, "sliders", false, v -> a.push(new AgentScreen(a, ag.id)));
        profileBtn.setContentDescription(ag.name + "'s profile");
        profileBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(40), dp(40)));
        head.addView(profileBtn);
        card.addView(head, new LinearLayout.LayoutParams(MATCH, WRAP));

        String preview = main == null ? "" : Json.str(main, "preview").replace('\n', ' ').trim();
        if (!preview.isEmpty()) {
            TextView pv = Ui.text(a, 14, mainUnread ? Ui.TEXT : Ui.MUTED, preview);
            pv.setMaxLines(2);
            pv.setEllipsize(TextUtils.TruncateAt.END);
            pv.setPadding(dp(16), 0, dp(16), dp(14));
            pv.setBackground(Ui.press(a));
            pv.setOnClickListener(v -> openMain(ag, null));
            card.addView(pv, new LinearLayout.LayoutParams(MATCH, WRAP));
        }

        if (!others.isEmpty()) {
            View div = new View(a);
            div.setBackgroundColor(Ui.BORDER);
            card.addView(div, new LinearLayout.LayoutParams(MATCH, dp(1)));
            boolean expanded = mExpanded.contains(ag.id) || !mFilter.isEmpty();
            int shown = expanded ? others.size() : Math.min(3, others.size());
            int more = others.size() - shown;
            for (int i = 0; i < shown; i++) {
                JSONObject s = others.get(i);
                card.addView(chatRow(ag, Json.str(s, "id"), s, false, i == shown - 1 && more == 0));
            }
            if (more > 0) {
                LinearLayout moreRow = Ui.row(a);
                moreRow.setPadding(dp(16), dp(10), dp(16), dp(12));
                moreRow.setBackground(Ui.press(a));
                moreRow.addView(Ui.text(a, 13, Ui.MUTED, more + " more side " + (more == 1 ? "chat" : "chats")), Ui.weight());
                moreRow.addView(icon(a, "down", Ui.FAINT, 14));
                moreRow.setOnClickListener(v -> { mExpanded.add(ag.id); render(); });
                card.addView(moreRow, new LinearLayout.LayoutParams(MATCH, WRAP));
            }
        }
        addPadded(mList, card, 12);
    }

    private static String modelLine(Agents.Agent ag) {
        String m = Agents.model(ag.id);
        return m == null || m.isEmpty() ? "No model set" : m;
    }

    private View chatRow(final Agents.Agent ag, final String id, final JSONObject s, final boolean isMain, boolean last) {
        LinearLayout inner = Ui.row(a);
        inner.setPadding(dp(16), dp(11), dp(16), last ? dp(13) : dp(11));
        inner.setBackground(Ui.press(a));
        boolean running = Runs.isRunning(ag.id, id);
        boolean unread = s != null && Runs.unread(a, ag.id, id);
        if (s != null && "telegram".equals(Json.str(s, "source"))) {
            ImageView plane = icon(a, "plane", Ui.MUTED, 13);
            inner.addView(plane);
            Ui.margins(plane, 0, 0, dp(8), 0);
        } else if (s != null && s.optBoolean("pinned", false)) {
            ImageView pin = icon(a, "pin", Ui.FAINT, 13);
            inner.addView(pin);
            Ui.margins(pin, 0, 0, dp(8), 0);
        }
        TextView t = Ui.text(a, 14, unread ? Ui.TEXT : Ui.TEXT2, isMain ? ag.name : title(s));
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        if (unread) t.setTypeface(Ui.SEMI);
        inner.addView(t, Ui.weight());
        if (unread) {
            View dot = new View(a);
            dot.setBackground(Ui.round(a, ag.color, 4, 0));
            inner.addView(dot, new LinearLayout.LayoutParams(dp(7), dp(7)));
            Ui.margins(dot, dp(8), 0, dp(4), 0);
        }
        String when = running ? "live" : s == null ? "" : Ui.ago(active(s));
        TextView w = Ui.text(a, 12, running ? ag.color : Ui.FAINT, when);
        inner.addView(w);
        Ui.margins(w, dp(8), 0, 0, 0);
        inner.setOnClickListener(v -> {
            if (isMain) openMain(ag, null);
            else a.push(new ChatScreen(a, ag.id, id, null));
        });
        if (!isMain && s != null) inner.setOnLongClickListener(v -> { chatMenu(ag, s); return true; });
        return inner;
    }

    private void openMain(Agents.Agent ag, String draft) {
        a.push(new ChatScreen(a, ag.id, Agents.mainChat(a, ag.id), draft));
    }

    private void newChat() {
        if (mAgents.size() <= 1) { a.push(new ChatScreen(a, Agents.DEFAULT, null, null)); return; }
        LinearLayout body = Sheets.sheetBody(a, "New chat with", null);
        final Dialog[] d = new Dialog[1];
        for (final Agents.Agent ag : mAgents) {
            Sheets.sheetRow(body, ag.name, modelLine(ag), false, false, v -> {
                d[0].dismiss();
                a.push(new ChatScreen(a, ag.id, null, null));
            });
        }
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void newAgentRow() {
        LinearLayout r = Ui.row(a);
        r.setGravity(Gravity.CENTER);
        r.setPadding(dp(16), dp(16), dp(16), dp(16));
        r.setBackground(Ui.dashed(a, 18));
        r.addView(icon(a, "plus", Ui.MUTED, 18));
        TextView t = Ui.text(a, 15, Ui.TEXT2, "New agent");
        r.addView(t);
        Ui.margins(t, dp(8), 0, 0, 0);
        r.setOnClickListener(v -> a.push(new CreateScreen(a)));
        addPadded(mList, r, 22);
    }

    // ------------------------------------------------------------------ the long-press menu

    private void chatMenu(final Agents.Agent ag, final JSONObject s) {
        final String id = Json.str(s, "id");
        final boolean pinned = s.optBoolean("pinned", false);
        LinearLayout body = Sheets.sheetBody(a, title(s), ag.name);
        final Dialog[] d = new Dialog[1];
        Sheets.sheetRow(body, "Rename", null, false, false, v -> { d[0].dismiss(); rename(a, ag.id, id, title(s), this::load); });
        Sheets.sheetRow(body, pinned ? "Unpin" : "Pin", null, false, false, v -> {
            d[0].dismiss();
            patch(ag.id, id, Json.obj("pinned", !pinned));
        });
        Sheets.sheetRow(body, "Archive", "Hidden from this list, kept in Hermes", false, false, v -> {
            d[0].dismiss();
            patch(ag.id, id, Json.obj("archived", true));
        });
        Sheets.sheetRow(body, "Delete", null, false, true, v -> {
            d[0].dismiss();
            delete(a, ag.id, id, this::load);
        });
        d[0] = Sheets.sheet(body);
        d[0].show();
    }

    private void patch(final String profile, final String id, final JSONObject fields) {
        a.work(() -> {
            try {
                Hermes.patchSession(profile, id, fields);
                a.ui(this::load);
            } catch (Exception e) {
                a.ui(() -> a.toast(e.getMessage()));
            }
        });
    }

    static void rename(final LemuxActivity a, final String profile, final String id, String current, final Runnable done) {
        final EditText f = Sheets.field(a, "Title", false);
        f.setText(current);
        f.selectAll();
        Sheets.panel(a, "Rename chat", null, f, "Rename", () -> {
            final String t = f.getText().toString().trim();
            if (t.isEmpty()) return;
            a.work(() -> {
                try {
                    Hermes.patchSession(profile, id, Json.obj("title", t));
                    a.ui(done);
                } catch (Exception e) {
                    a.ui(() -> a.toast(e.getMessage()));
                }
            });
        }, null, null).show();
    }

    static void delete(final LemuxActivity a, final String profile, final String id, final Runnable done) {
        Sheets.panel(a, "Delete this chat?", "It's removed from Hermes for good.", null, "Delete", () -> a.work(() -> {
            try {
                Hermes.deleteSession(profile, id);
                Runs.markRead(a, profile, id);
                a.ui(done);
            } catch (Hermes.Error e) {
                a.ui(() -> a.toast(e.status == 409 ? "It's still running. Stop it first." : e.getMessage()));
            } catch (Exception e) {
                a.ui(() -> a.toast(e.getMessage()));
            }
        }), null, null).show();
    }
}
