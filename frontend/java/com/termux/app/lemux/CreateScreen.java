package com.termux.app.lemux;

import android.graphics.drawable.GradientDrawable;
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

/** Makes a new agent (a Hermes profile cloned from the default), or changes an existing one's
 *  name and look. The look lives in Lemux; the profile itself is Hermes's. */
final class CreateScreen extends Screen {

    private final String mEditId;
    private final Agents.Agent mDraft;
    private BotView mPreview;
    private TextView mPreviewName, mGo;
    private EditText mName, mPurpose;
    private LinearLayout mShapes, mColours;
    private boolean mBusy;

    /** A new agent. */
    CreateScreen(LemuxActivity a) {
        super(a);
        mEditId = null;
        int n = Agents.list(a).size();
        mDraft = new Agents.Agent("", "", Shapes.BOTS[(n * 5 + 1) % Shapes.BOTS.length], Ui.COLOURS[1 + (n * 7) % (Ui.COLOURS.length - 1)]);
    }

    /** Change an existing agent's name and look. */
    CreateScreen(LemuxActivity a, String agentId) {
        super(a);
        mEditId = agentId;
        Agents.Agent ag = Agents.get(a, agentId);
        mDraft = new Agents.Agent(ag.id, ag.name, ag.shape, ag.color);
    }

    private boolean editing() { return mEditId != null; }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        col.addView(topBar(editing() ? "Change look" : "New agent", null, null), new LinearLayout.LayoutParams(MATCH, WRAP));

        ScrollView scroll = new ScrollView(a);
        LinearLayout body = Ui.column(a);
        body.setPadding(0, 0, 0, dp(24));
        scroll.addView(body, new FrameLayout.LayoutParams(MATCH, WRAP));
        col.addView(scroll, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout hero = Ui.column(a);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        mPreview = new BotView(a);
        hero.addView(mPreview, new LinearLayout.LayoutParams(dp(112), dp(112)));
        mPreviewName = Ui.semi(a, 22, Ui.TEXT, "");
        mPreviewName.setGravity(Gravity.CENTER);
        hero.addView(mPreviewName);
        Ui.margins(mPreviewName, 0, dp(6), 0, 0);
        addPadded(body, hero, 4);

        body.addView(sectionLabel("NAME"));
        mName = Sheets.field(a, "Scout, Ledger, Juniper", false);
        mName.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        mName.setText(mDraft.name);
        mName.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int after) {}
            @Override public void onTextChanged(CharSequence s, int st, int before, int c) {}
            @Override public void afterTextChanged(Editable s) { preview(); }
        });
        addPadded(body, mName, 0);

        if (!editing()) {
            body.addView(sectionLabel("WHAT'S IT FOR?"));
            mPurpose = Sheets.field(a, "Keeps my reading list and nags me about it", false);
            mPurpose.setSingleLine(false);
            mPurpose.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            mPurpose.setMinLines(3);
            mPurpose.setGravity(Gravity.TOP | Gravity.START);
            addPadded(body, mPurpose, 0);
            TextView help = Ui.text(a, 13, Ui.FAINT, "Hermes turns this into a starting soul. You can rewrite it any time.");
            help.setPadding(dp(20), dp(8), dp(20), 0);
            body.addView(help);
        }

        body.addView(sectionLabel("SHAPE"));
        mShapes = Ui.column(a);
        addPadded(body, mShapes, 0);

        body.addView(sectionLabel("COLOUR"));
        mColours = Ui.column(a);
        addPadded(body, mColours, 0);

        if (!editing()) {
            TextView info = Ui.text(a, 13, Ui.MUTED, "It starts with Hermes's model and approval settings. Change them on its page later.");
            info.setLineSpacing(0, 1.2f);
            info.setPadding(dp(14), dp(12), dp(14), dp(12));
            info.setBackground(Ui.round(a, Ui.SURFACE, 12, 0));
            addPadded(body, info, 22);
        }

        mGo = Ui.button(a, "", true);
        mGo.setOnClickListener(v -> go());
        LinearLayout foot = Ui.column(a);
        foot.setPadding(dp(16), dp(10), dp(16), dp(16));
        foot.addView(mGo, new LinearLayout.LayoutParams(MATCH, WRAP));
        col.addView(foot, new LinearLayout.LayoutParams(MATCH, WRAP));

        pickers();
        preview();
        return col;
    }

    private String name() {
        String n = mName == null ? "" : mName.getText().toString().trim();
        return n.isEmpty() ? (editing() ? mDraft.name : "") : n;
    }

    private void preview() {
        if (mPreview == null) return;
        mPreview.set(mDraft.shape, mDraft.color);
        String n = name();
        mPreviewName.setText(n.isEmpty() ? "Name it" : n);
        mPreviewName.setTextColor(n.isEmpty() ? Ui.FAINT : Ui.TEXT);
        if (!mBusy) mGo.setText(editing() ? "Save" : n.isEmpty() ? "Create" : "Create " + n);
        mGo.setAlpha(n.isEmpty() || mBusy ? 0.45f : 1f);
    }

    private void pickers() {
        mShapes.removeAllViews();
        LinearLayout row = null;
        for (int i = 0; i < Shapes.BOTS.length; i++) {
            if (i % 6 == 0) {
                row = Ui.row(a);
                mShapes.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
                if (i > 0) Ui.margins(row, 0, dp(8), 0, 0);
            }
            final String shape = Shapes.BOTS[i];
            boolean on = Shapes.shape(shape).equals(Shapes.shape(mDraft.shape));
            FrameLayout tile = new FrameLayout(a);
            tile.setBackground(Ui.ripple(a, on ? Ui.SURFACE2 : Ui.SURFACE, 14, on ? Ui.TEXT2 : 0));
            BotView b = new BotView(a);
            b.set(shape, on ? mDraft.color : 0xFF6B6B73);
            b.setHops(false);
            tile.addView(b, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            tile.setContentDescription(shape);
            tile.setOnClickListener(v -> { mDraft.shape = shape; pickers(); preview(); mPreview.hop(); });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(52), 1f);
            if (i % 6 > 0) lp.setMargins(dp(8), 0, 0, 0);
            row.addView(tile, lp);
        }

        mColours.removeAllViews();
        row = null;
        for (int i = 0; i < Ui.COLOURS.length; i++) {
            if (i % 6 == 0) {
                row = Ui.row(a);
                mColours.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
                if (i > 0) Ui.margins(row, 0, dp(10), 0, 0);
            }
            final int colour = Ui.COLOURS[i];
            boolean on = colour == mDraft.color;
            FrameLayout cell = new FrameLayout(a);
            View swatch = new View(a);
            GradientDrawable d = new GradientDrawable();
            d.setShape(GradientDrawable.OVAL);
            d.setColor(colour);
            if (on) d.setStroke(dp(3), Ui.BG);
            swatch.setBackground(d);
            if (on) {
                View ring = new View(a);
                GradientDrawable r = new GradientDrawable();
                r.setShape(GradientDrawable.OVAL);
                r.setStroke(dp(2), Ui.TEXT);
                ring.setBackground(r);
                cell.addView(ring, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
            }
            cell.addView(swatch, new FrameLayout.LayoutParams(on ? dp(38) : dp(32), on ? dp(38) : dp(32), Gravity.CENTER));
            cell.setOnClickListener(v -> { mDraft.color = colour; pickers(); preview(); });
            row.addView(cell, new LinearLayout.LayoutParams(0, dp(44), 1f));
        }
    }

    private void go() {
        if (mBusy) return;
        final String n = name();
        if (n.isEmpty()) { mName.requestFocus(); a.toast("Give it a name first"); return; }
        a.hideKeyboard();
        if (editing()) {
            mDraft.name = n;
            Agents.save(a, mDraft);
            a.pop();
            return;
        }
        mBusy = true;
        mName.setEnabled(false);
        mPurpose.setEnabled(false);
        mGo.setText("Making " + n + "…");
        preview();
        final String purpose = mPurpose.getText().toString();
        final Agents.Agent ag = new Agents.Agent(Agents.newId(a, n), n, mDraft.shape, mDraft.color);
        a.work(() -> {
            final String err = Agents.create(a, ag, purpose);
            a.ui(() -> {
                mBusy = false;
                if (err != null) {
                    mName.setEnabled(true);
                    mPurpose.setEnabled(true);
                    preview();
                    Sheets.panel(a, "Couldn't make " + n, err, null, "OK", null, null, null).show();
                    return;
                }
                // The running gateway only serves the profiles it saw at start.
                Gateway.get().ensure(a, true);
                a.setRoot(new HomeScreen(a));
                a.push(new AgentScreen(a, ag.id));
            });
        });
    }

    @Override
    boolean onBack() { return mBusy; }
}
