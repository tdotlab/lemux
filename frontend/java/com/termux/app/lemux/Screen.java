package com.termux.app.lemux;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One page of the chat side: home, a chat, an agent, a file. LemuxActivity keeps them in a stack. */
abstract class Screen {

    final LemuxActivity a;
    private View mView;

    Screen(LemuxActivity activity) { a = activity; }

    abstract View build();

    final View view() {
        if (mView == null) mView = build();
        return mView;
    }

    final boolean built() { return mView != null; }

    /** On top again: pushed, uncovered, or back from the terminal tab. */
    void onShow() {}
    void onHide() {}
    /** True if the screen handled back itself. */
    boolean onBack() { return false; }
    void onDestroy() {}
    /** The message box, for dictation and pickers. */
    Composer composer() { return null; }
    /** True if the screen handled an activity result itself. */
    boolean onActivityResult(int requestCode, int resultCode, android.content.Intent data) { return false; }

    final int dp(float v) { return Ui.dp(a, v); }

    // ------------------------------------------------------------------ shared pieces

    static final int MATCH = ViewGroup.LayoutParams.MATCH_PARENT, WRAP = ViewGroup.LayoutParams.WRAP_CONTENT;

    /** A round 44dp button with an icon, like the mockups' top bars. */
    static View iconButton(Context c, String icon, boolean filled, View.OnClickListener l) {
        FrameLayout f = new FrameLayout(c);
        f.setBackground(filled ? Ui.ripple(c, Ui.SURFACE, 22, 0) : Ui.ripple(c, 0, 22, 0));
        ImageView i = new ImageView(c);
        i.setImageDrawable(Shapes.icon(c, icon, Ui.TEXT2));
        int s = Ui.dp(c, 20);
        f.addView(i, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        f.setOnClickListener(l);
        f.setContentDescription(icon);
        f.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(c, 44), Ui.dp(c, 44)));
        return f;
    }

    static ImageView icon(Context c, String name, int color, int sizeDp) {
        ImageView i = new ImageView(c);
        i.setImageDrawable(Shapes.icon(c, name, color));
        int s = Ui.dp(c, sizeDp);
        i.setLayoutParams(new LinearLayout.LayoutParams(s, s));
        return i;
    }

    static Drawable iconDrawable(Context c, String name, int color, int sizeDp) {
        Drawable d = Shapes.icon(c, name, color);
        int s = Ui.dp(c, sizeDp);
        d.setBounds(0, 0, s, s);
        return d;
    }

    /** The 60dp bar along the top: a back button, a title block, and whatever goes on the right. */
    LinearLayout topBar(String title, String subtitle, View right) {
        LinearLayout bar = Ui.row(a);
        bar.setPadding(dp(8), dp(8), dp(8), dp(8));
        bar.addView(iconButton(a, "back", false, v -> a.back()));
        LinearLayout col = Ui.column(a);
        col.setPadding(dp(4), 0, dp(4), 0);
        if (title != null) {
            TextView t = Ui.semi(a, 16, Ui.TEXT, title);
            t.setSingleLine(true);
            t.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(t);
        }
        if (subtitle != null) {
            TextView s = Ui.text(a, 13, Ui.MUTED, subtitle);
            s.setSingleLine(true);
            s.setEllipsize(android.text.TextUtils.TruncateAt.END);
            col.addView(s);
            Ui.margins(s, 0, dp(2), 0, 0);
        }
        bar.addView(col, Ui.weight());
        if (right != null) bar.addView(right);
        bar.setMinimumHeight(dp(60));
        return bar;
    }

    /** A grouped list section's label, small caps style. */
    TextView sectionLabel(String label) {
        TextView t = Ui.text(a, 13, Ui.FAINT, label);
        t.setLetterSpacing(0.08f);
        t.setPadding(dp(20), dp(22), dp(20), dp(8));
        return t;
    }

    /** A settings-style row: label, value on the right, chevron when it goes somewhere. */
    LinearLayout infoRow(String label, String value, View.OnClickListener l) {
        LinearLayout row = Ui.row(a);
        row.setPadding(dp(20), dp(14), dp(16), dp(14));
        row.setMinimumHeight(dp(52));
        TextView t = Ui.text(a, 15, Ui.TEXT, label);
        row.addView(t, Ui.weight());
        TextView v = Ui.text(a, 14, Ui.MUTED, value == null ? "" : value);
        v.setSingleLine(true);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.setMaxWidth(dp(200));
        v.setTag("value");
        row.addView(v);
        if (l != null) {
            ImageView chev = icon(a, "chevron", Ui.FAINT, 16);
            row.addView(chev);
            Ui.margins(chev, dp(8), 0, 0, 0);
            row.setBackground(Ui.press(a));
            row.setOnClickListener(l);
        }
        return row;
    }

    /** Rows grouped on one rounded surface. */
    LinearLayout group() {
        LinearLayout g = Ui.column(a);
        g.setBackground(Ui.round(a, Ui.SURFACE, 18, 0));
        g.setClipToOutline(true);
        return g;
    }

    void addToGroup(LinearLayout group, View row) {
        if (group.getChildCount() > 0) {
            View d = Sheets.divider(a);
            group.addView(d);
            Ui.margins(d, dp(20), 0, 0, 0);
        }
        group.addView(row, new LinearLayout.LayoutParams(MATCH, WRAP));
    }

    /** Adds a view to a vertical column with side margins. */
    void addPadded(LinearLayout col, View v, int topDp) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(MATCH, WRAP);
        lp.setMargins(dp(16), dp(topDp), dp(16), 0);
        col.addView(v, lp);
    }

    static void setValue(View row, String value) {
        View v = row.findViewWithTag("value");
        if (v instanceof TextView) ((TextView) v).setText(value == null ? "" : value);
    }
}
