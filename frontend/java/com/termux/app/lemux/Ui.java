package com.termux.app.lemux;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Colours, fonts and small view factories. Near-black monochrome; colour comes only from the
 *  agents (their bot, spinner, live time and unread dot). */
final class Ui {
    static final int BG = 0xFF0B0B0C;
    static final int SURFACE = 0xFF161618;
    static final int SURFACE2 = 0xFF1F1F22;
    static final int BORDER = 0xFF2A2A2E;
    static final int DASH = 0xFF3A3A40;
    static final int TEXT = 0xFFF4F4F5;
    static final int TEXT2 = 0xFFD4D4D8;
    static final int MUTED = 0xFFA1A1AA;
    static final int FAINT = 0xFF8B8B93;
    static final int ACCENT = 0xFFF4F4F5;
    static final int ON_ACCENT = 0xFF0B0B0C;
    static final int GREEN = 0xFF35D38A;
    static final int RED = 0xFFF2555A;
    static final int AMBER = 0xFFFFC53D;
    static final int CODE_BG = 0xFF111113;
    static final int RIPPLE = 0x22FFFFFF;

    /** Agent colours; the first is Hermes cobalt. */
    static final int[] COLOURS = {0xFF4F7BFF, 0xFFFFC53D, 0xFFB7BAC2, 0xFFFF6FAE, 0xFFD8B58C, 0xFF2EC4C9,
        0xFF35D38A, 0xFF6CC4FF, 0xFF9B7BFF, 0xFFB4E05A, 0xFFF2555A, 0xFFFF8A3D};

    static Typeface SANS = Typeface.DEFAULT, MEDIUM = Typeface.DEFAULT, SEMI = Typeface.DEFAULT_BOLD, MONO = Typeface.MONOSPACE;

    /** Geist from the app's assets; the platform fonts stay if a file is missing. */
    static void init(Context c) {
        SANS = font(c, "Geist-Regular", Typeface.DEFAULT);
        MEDIUM = font(c, "Geist-Medium", SANS);
        SEMI = font(c, "Geist-SemiBold", Typeface.DEFAULT_BOLD);
        MONO = font(c, "GeistMono-Regular", Typeface.MONOSPACE);
    }

    private static Typeface font(Context c, String name, Typeface fallback) {
        try {
            return Typeface.createFromAsset(c.getAssets(), "fonts/" + name + ".ttf");
        } catch (RuntimeException e) {
            return fallback;
        }
    }

    /** Lets a dialog's window run under the status and navigation bars, so its background reaches the
     *  screen's edges. Its content gets the bars, and the keyboard, as window insets to pad by. */
    static void underBars(android.view.Window w) {
        w.addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            | android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            // Or a phone with a camera hole keeps the window below it.
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
            w.setAttributes(lp);
        }
        w.setStatusBarColor(0);
        w.setNavigationBarColor(0);
        // Android 11 keeps the 16 dp the dialog theme's own background asked for after it is replaced.
        w.getDecorView().setPadding(0, 0, 0, 0);
        w.getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    static int dp(Context c, float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, c.getResources().getDisplayMetrics()));
    }

    static GradientDrawable round(Context c, int fill, float radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        if (strokeColor != 0) d.setStroke(dp(c, 1), strokeColor);
        return d;
    }

    static GradientDrawable dashed(Context c, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(0);
        d.setCornerRadius(dp(c, radiusDp));
        d.setStroke(dp(c, 1.5f), DASH, dp(c, 4), dp(c, 3));
        return d;
    }

    static RippleDrawable ripple(Context c, int fill, float radiusDp, int strokeColor) {
        GradientDrawable shape = round(c, fill, radiusDp, strokeColor);
        GradientDrawable mask = round(c, 0xFFFFFFFF, radiusDp, 0);
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE), shape, mask);
    }

    /** A ripple with no fill, for rows. */
    static RippleDrawable press(Context c) {
        return new RippleDrawable(ColorStateList.valueOf(RIPPLE), null, round(c, 0xFFFFFFFF, 0, 0));
    }

    static TextView text(Context c, float sp, int color) {
        TextView t = new TextView(c);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(SANS);
        t.setIncludeFontPadding(false);
        t.setLineSpacing(0, 1.22f);
        return t;
    }

    static TextView text(Context c, float sp, int color, String s) {
        TextView t = text(c, sp, color);
        t.setText(s);
        return t;
    }

    static TextView semi(Context c, float sp, int color, String s) {
        TextView t = text(c, sp, color, s);
        t.setTypeface(SEMI);
        return t;
    }

    static TextView mono(Context c, float sp, int color) {
        TextView t = text(c, sp, color);
        t.setTypeface(MONO);
        t.setLineSpacing(0, 1.12f);
        return t;
    }

    /** A pill-shaped tappable label. */
    static TextView chip(Context c, String label) {
        TextView t = text(c, 14, TEXT2);
        t.setText(label);
        t.setSingleLine(true);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(c, 14), dp(c, 9), dp(c, 14), dp(c, 9));
        t.setBackground(ripple(c, SURFACE, 18, BORDER));
        return t;
    }

    /** White primary, or a quiet raised secondary. */
    static TextView button(Context c, String label, boolean primary) {
        TextView t = text(c, 15, primary ? ON_ACCENT : TEXT);
        t.setText(label);
        t.setGravity(Gravity.CENTER);
        t.setTypeface(SEMI);
        t.setPadding(dp(c, 18), dp(c, 13), dp(c, 18), dp(c, 13));
        t.setBackground(ripple(c, primary ? ACCENT : SURFACE2, 14, primary ? 0 : BORDER));
        return t;
    }

    static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    static LinearLayout column(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    static LinearLayout.LayoutParams lp(int w, int h) { return new LinearLayout.LayoutParams(w, h); }

    static LinearLayout.LayoutParams match() {
        return new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    static LinearLayout.LayoutParams weight() {
        return new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
    }

    /** A horizontal spacer that never expands vertically under AT_MOST. */
    static View spacer(Context c) {
        android.widget.Space s = new android.widget.Space(c);
        s.setLayoutParams(new LinearLayout.LayoutParams(0, 1, 1f));
        return s;
    }

    static void margins(View v, int l, int t, int r, int b) {
        if (v.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
            ((android.view.ViewGroup.MarginLayoutParams) v.getLayoutParams()).setMargins(l, t, r, b);
        }
    }

    static String duration(long ms) {
        if (ms < 0) return "";
        long s = ms / 1000;
        if (s < 1) return String.format(java.util.Locale.US, "%.1f sec", ms / 1000.0);
        if (s < 60) return s + " sec";
        return (s / 60) + " min" + (s % 60 == 0 ? "" : " " + (s % 60) + " sec");
    }

    /** "now", "4m", "2h", "Tue", "Dec 3": the list's quiet timestamps. */
    static String ago(double epochSeconds) {
        if (epochSeconds <= 0) return "";
        long ms = (long) (epochSeconds * 1000);
        long d = System.currentTimeMillis() - ms;
        if (d < 60_000) return "now";
        if (d < 3_600_000) return (d / 60_000) + "m";
        if (d < 86_400_000) return (d / 3_600_000) + "h";
        java.util.Locale us = java.util.Locale.US;
        if (d < 6L * 86_400_000) return new java.text.SimpleDateFormat("EEE", us).format(new java.util.Date(ms));
        return new java.text.SimpleDateFormat("MMM d", us).format(new java.util.Date(ms));
    }

    static String shortPath(String path) {
        if (path == null) return "";
        String home = Lemux.home();
        if (path.equals(home)) return "~";
        if (path.startsWith(home + "/")) return "~" + path.substring(home.length());
        return path;
    }
}
