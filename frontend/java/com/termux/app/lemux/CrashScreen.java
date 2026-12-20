package com.termux.app.lemux;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.view.View;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Shown on the launch after a crash: what broke, with ways to copy it out and carry on. */
final class CrashScreen extends Screen {

    private final String mReport;

    CrashScreen(LemuxActivity a, String report) {
        super(a);
        mReport = report == null ? "" : report;
    }

    @Override
    View build() {
        LinearLayout col = Ui.column(a);
        col.setPadding(dp(20), dp(28), dp(20), dp(20));
        col.addView(Ui.semi(a, 22, Ui.TEXT, "Lemux crashed last time"));
        TextView t = Ui.text(a, 15, Ui.MUTED,
            "Here's what broke. Copy or share it so it can be fixed, then carry on. If it keeps happening, the terminal still works.");
        t.setLineSpacing(0, 1.2f);
        col.addView(t);
        Ui.margins(t, 0, dp(8), 0, dp(16));

        ScrollView sv = new ScrollView(a);
        sv.setBackground(Ui.round(a, Ui.SURFACE, 14, Ui.BORDER));
        HorizontalScrollView hs = new HorizontalScrollView(a);
        TextView m = Ui.mono(a, 11, Ui.TEXT2);
        m.setText(mReport);
        m.setTextIsSelectable(true);
        m.setPadding(dp(14), dp(12), dp(14), dp(12));
        hs.addView(m);
        sv.addView(hs);
        col.addView(sv, new LinearLayout.LayoutParams(MATCH, 0, 1f));

        LinearLayout row = Ui.row(a);
        TextView carry = Ui.button(a, "Carry on", true);
        carry.setOnClickListener(v -> { Crash.clear(a); a.route(); });
        TextView copy = Ui.button(a, "Copy", false);
        copy.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Lemux crash", mReport));
            a.toast("Copied");
        });
        TextView share = Ui.button(a, "Share", false);
        share.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, mReport);
            a.startActivity(Intent.createChooser(i, "Share crash report"));
        });
        TextView term = Ui.button(a, "Terminal", false);
        term.setOnClickListener(v -> a.openTerminal(null));
        row.addView(carry);
        row.addView(copy);
        row.addView(share);
        row.addView(term);
        Ui.margins(copy, dp(8), 0, 0, 0);
        Ui.margins(share, dp(8), 0, 0, 0);
        Ui.margins(term, dp(8), 0, 0, 0);
        HorizontalScrollView rs = new HorizontalScrollView(a);
        rs.setHorizontalScrollBarEnabled(false);
        rs.addView(row);
        col.addView(rs, new LinearLayout.LayoutParams(MATCH, WRAP));
        Ui.margins(rs, 0, dp(16), 0, 0);
        return col;
    }
}
