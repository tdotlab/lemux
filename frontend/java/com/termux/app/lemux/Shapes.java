package com.termux.app.lemux;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import java.util.HashMap;

/** Vector shapes drawn in code: the bots' bodies (64 units) and the line icons (24 units). */
final class Shapes {

    private Shapes() {}

    // ------------------------------------------------------------------ path data

    /** SVG path data: M L H V C S Q T Z, absolute and relative. "O cx cy r" adds a circle. */
    static Path parse(String d) {
        Path p = new Path();
        Scan s = new Scan(d);
        float x = 0, y = 0, sx = 0, sy = 0, cx = 0, cy = 0;
        char cmd = 'M', last = 0;
        while (true) {
            s.skip();
            if (s.done()) break;
            char c = s.peek();
            if (Character.isLetter(c)) { cmd = c; s.i++; }
            boolean rel = Character.isLowerCase(cmd);
            float ox = rel ? x : 0, oy = rel ? y : 0;
            switch (Character.toUpperCase(cmd)) {
                case 'M':
                    x = ox + s.num(); y = oy + s.num();
                    p.moveTo(x, y); sx = x; sy = y;
                    cmd = rel ? 'l' : 'L'; // further pairs are lines
                    break;
                case 'L': x = ox + s.num(); y = oy + s.num(); p.lineTo(x, y); break;
                case 'H': x = (rel ? x : 0) + s.num(); p.lineTo(x, y); break;
                case 'V': y = (rel ? y : 0) + s.num(); p.lineTo(x, y); break;
                case 'C': {
                    float x1 = ox + s.num(), y1 = oy + s.num(), x2 = ox + s.num(), y2 = oy + s.num();
                    x = ox + s.num(); y = oy + s.num();
                    p.cubicTo(x1, y1, x2, y2, x, y); cx = x2; cy = y2;
                    break;
                }
                case 'S': {
                    boolean smooth = last == 'C' || last == 'S';
                    float x1 = smooth ? 2 * x - cx : x, y1 = smooth ? 2 * y - cy : y;
                    float x2 = ox + s.num(), y2 = oy + s.num();
                    x = ox + s.num(); y = oy + s.num();
                    p.cubicTo(x1, y1, x2, y2, x, y); cx = x2; cy = y2;
                    break;
                }
                case 'Q': {
                    float x1 = ox + s.num(), y1 = oy + s.num();
                    x = ox + s.num(); y = oy + s.num();
                    p.quadTo(x1, y1, x, y); cx = x1; cy = y1;
                    break;
                }
                case 'T': {
                    boolean smooth = last == 'Q' || last == 'T';
                    float x1 = smooth ? 2 * x - cx : x, y1 = smooth ? 2 * y - cy : y;
                    x = ox + s.num(); y = oy + s.num();
                    p.quadTo(x1, y1, x, y); cx = x1; cy = y1;
                    break;
                }
                case 'O': p.addCircle(s.num(), s.num(), s.num(), Path.Direction.CW); break;
                case 'Z': p.close(); x = sx; y = sy; break;
                default: return p; // unknown command: stop rather than loop
            }
            last = Character.toUpperCase(cmd);
            if (last == 'Z' || last == 'O') { s.skip(); if (!s.done() && !Character.isLetter(s.peek())) return p; }
        }
        return p;
    }

    private static final class Scan {
        final String d; int i;
        Scan(String d) { this.d = d; }
        boolean done() { return i >= d.length(); }
        char peek() { return d.charAt(i); }
        void skip() { while (i < d.length() && (d.charAt(i) == ' ' || d.charAt(i) == ',' || d.charAt(i) == '\n')) i++; }
        float num() {
            skip();
            int st = i;
            if (i < d.length() && (d.charAt(i) == '-' || d.charAt(i) == '+')) i++;
            boolean dot = false;
            while (i < d.length()) {
                char c = d.charAt(i);
                if (c >= '0' && c <= '9') i++;
                else if (c == '.' && !dot) { dot = true; i++; }
                else if ((c == 'e' || c == 'E') && i + 1 < d.length() && !Character.isLetter(d.charAt(i + 1))) {
                    i++;
                    if (d.charAt(i) == '-' || d.charAt(i) == '+') i++;
                } else break;
            }
            return st == i ? 0 : Float.parseFloat(d.substring(st, i));
        }
    }

    // ------------------------------------------------------------------ bots

    static final String[] BOTS = {"blob", "peak", "egg", "heart", "moon", "hex", "block", "pill", "cloud", "ghost", "gem", "drop"};

    /** Eye boxes per shape: x1, y1, x2, y2, width, height (the second eye shares y). */
    private static final HashMap<String, float[]> EYES = new HashMap<>();
    private static final HashMap<String, Path> BODIES = new HashMap<>();

    static {
        eyes("blob", 24, 25.6f, 34.8f, 6.2f, 10.8f);
        eyes("peak", 25, 33.87f, 33.1f, 5.89f, 10.26f);
        eyes("egg", 24.4f, 27.6f, 33.4f, 6.2f, 10.8f);
        eyes("heart", 23.66f, 23.87f, 34.45f, 5.89f, 10.26f);
        eyes("moon", 23.5f, 26.6f, 34.3f, 6.2f, 10.8f);
        eyes("hex", 23.95f, 26.6f, 33.85f, 6.2f, 10.8f);
        eyes("block", 23.5f, 26.6f, 34.3f, 6.2f, 10.8f);
        eyes("pill", 24.55f, 20.87f, 33.55f, 5.89f, 10.26f);
        eyes("cloud", 24.61f, 29.87f, 34.51f, 5.89f, 10.26f);
        eyes("ghost", 23.5f, 22.6f, 34.3f, 6.2f, 10.8f);
        eyes("gem", 24.4f, 26.6f, 33.4f, 6.2f, 10.8f);
        eyes("drop", 24.55f, 32.87f, 33.55f, 5.89f, 10.26f);
    }

    private static void eyes(String shape, float x1, float y, float x2, float w, float h) {
        EYES.put(shape, new float[]{x1, y, x2, y, w, h});
    }

    static String shape(String s) {
        return s != null && EYES.containsKey(s) ? s : "blob";
    }

    static float[] eyes(String shape) { return EYES.get(shape(shape)); }

    static synchronized Path body(String shape) {
        shape = shape(shape);
        Path p = BODIES.get(shape);
        if (p != null) return p;
        switch (shape) {
            case "peak": p = parse("M28.13 13.00Q32 6 35.87 13.00L54.13 46.00Q58 53 50.00 53.00L14.00 53.00Q6 53 9.87 46.00Z"); break;
            case "egg": p = parse("M32 7c10 0 17 16 17 30 0 11-8 19-17 19s-17-8-17-19C15 23 22 7 32 7z"); break;
            case "heart": p = parse("M32 54C20 46 8 37 8 24c0-8 6-14 13-14 5 0 9 3 11 7 2-4 6-7 11-7 7 0 13 6 13 14 0 13-12 22-24 30z"); break;
            case "moon": p = new Path(); p.addCircle(32, 33, 22, Path.Direction.CW); break;
            case "hex": p = parse("M25.98 10.58Q32 7 38.02 10.58L46.98 15.92Q53 19.5 53.00 26.50L53.00 37.50Q53 44.5 46.98 48.08L38.02 53.42Q32 57 25.98 53.42L17.02 48.08Q11 44.5 11.00 37.50L11.00 26.50Q11 19.5 17.02 15.92Z"); break;
            case "block": p = new Path(); p.addRoundRect(new RectF(10, 12, 54, 54), 14, 14, Path.Direction.CW); break;
            case "pill": p = new Path(); p.addRoundRect(new RectF(17, 6, 47, 58), 15, 15, Path.Direction.CW); break;
            case "cloud": p = parse("M19 51c-7 0-12-5-12-11 0-6 4-10 9-11 1-9 8-16 17-16 7 0 13 4 15 11 6 0 11 6 11 13 0 8-6 14-13 14z"); break;
            case "ghost": p = parse("M32 8c12 0 20 9 20 21v24c0 2-2 3-4 2l-4-3-4 3c-1 1-3 1-4 0l-4-3-4 3c-1 1-3 1-4 0l-4-3-4 3c-2 1-4 0-4-2V29C12 17 20 8 32 8z"); break;
            case "gem": {
                p = new Path();
                p.addRoundRect(new RectF(14, 14, 50, 50), 10, 10, Path.Direction.CW);
                Matrix m = new Matrix();
                m.setRotate(45, 32, 32);
                p.transform(m);
                break;
            }
            case "drop": p = parse("M32 6c2 0 18 19 18 33 0 10-8 17-18 17s-18-7-18-17C14 25 30 6 32 6z"); break;
            default: p = parse("M33 10c12 0 21 7 22 19 1 13-3 23-14 25-6 1-12 1-18-1C13 51 9 43 9 32 9 18 20 10 33 10z"); break;
        }
        BODIES.put(shape, p);
        return p;
    }

    // ------------------------------------------------------------------ icons

    private static final HashMap<String, String> ICONS = new HashMap<>();
    private static final HashMap<String, Path> ICON_PATHS = new HashMap<>();

    static {
        ICONS.put("back", "M15 18L9 12L15 6");
        ICONS.put("chevron", "M9 18L15 12L9 6");
        ICONS.put("down", "M6 9L12 15L18 9");
        ICONS.put("sliders", "M4 21V14M4 10V3M12 21V12M12 8V3M20 21V16M20 12V3M1 14H7M9 8H15M17 16H23");
        ICONS.put("search", "O11 11 7M21 21L16.65 16.65");
        ICONS.put("terminal", "M4 17L10 11L4 5M12 19H20");
        ICONS.put("pencil", "M12 20H21M16.5 3.5C17.33 2.67 18.67 2.67 19.5 3.5C20.33 4.33 20.33 5.67 19.5 6.5L7 19L3 20L4 16Z");
        ICONS.put("plus", "M12 5V19M5 12H19");
        ICONS.put("x", "M18 6L6 18M6 6L18 18");
        ICONS.put("pin", "M12 17V22M5 17H19M7 17L9 10V4H15V10L17 17");
        ICONS.put("plane", "M22 2L11 13M22 2L15 22L11 13L2 9Z");
        ICONS.put("file", "M14 2H6C4.9 2 4 2.9 4 4V20C4 21.1 4.9 22 6 22H18C19.1 22 20 21.1 20 20V8ZM14 2V8H20");
        ICONS.put("folder", "M22 19C22 20.1 21.1 21 20 21H4C2.9 21 2 20.1 2 19V5C2 3.9 2.9 3 4 3H9L11 6H20C21.1 6 22 6.9 22 8Z");
        ICONS.put("list", "M8 6H21M8 12H21M8 18H21M3 6H3.01M3 12H3.01M3 18H3.01");
        ICONS.put("dots", "O5 12 1O12 12 1O19 12 1");
        ICONS.put("chat", "M21 15C21 16.1 20.1 17 19 17H7L3 21V5C3 3.9 3.9 3 5 3H19C20.1 3 21 3.9 21 5Z");
        ICONS.put("check", "M20 6L9 17L4 12");
        ICONS.put("copy", "M9 9H20V20H9ZM5 15H4V4H15V5");
        ICONS.put("heart", "M12 21C12 21 3 15.5 3 9.5C3 6.5 5.5 4 8.5 4C10.2 4 11.4 4.9 12 6C12.6 4.9 13.8 4 15.5 4C18.5 4 21 6.5 21 9.5C21 15.5 12 21 12 21Z");
        ICONS.put("book", "M4 19.5C4 18.1 5.1 17 6.5 17H20M4 19.5C4 20.9 5.1 22 6.5 22H20V2H6.5C5.1 2 4 3.1 4 4.5Z");
        ICONS.put("user", "O12 8 4M4 21C4 17 7.6 14 12 14C16.4 14 20 17 20 21");
        ICONS.put("spark", "M12 3L13.9 9.1L20 11L13.9 12.9L12 19L10.1 12.9L4 11L10.1 9.1Z");
        ICONS.put("stop", "M7 7H17V17H7Z");
        ICONS.put("menu", "M4 7H20M4 12H15M4 17H20");
        ICONS.put("clock", "O12 12 9M12 7V12L15.5 14");
        ICONS.put("globe", "O12 12 9M3 12H21M12 3C14.5 5.5 16 8.6 16 12C16 15.4 14.5 18.5 12 21C9.5 18.5 8 15.4 8 12C8 8.6 9.5 5.5 12 3Z");
        ICONS.put("branch", "O6 6 2.5O6 18 2.5O18 9 2.5M6 8.5V15.5M18 11.5C18 14.5 15 15 11 15H6");
        ICONS.put("trash", "M4 7H20M9 7V4H15V7M6 7L7 20H17L18 7");
        ICONS.put("refresh", "M20 5V11H14M4 19V13H10M5.5 9A7.5 7.5 0 0 1 18 7.5L20 11M18.5 15A7.5 7.5 0 0 1 6 16.5L4 13");
        ICONS.put("share", "O18 5 3O6 12 3O18 19 3M8.59 13.51L15.42 17.49M15.41 6.51L8.59 10.49");
    }

    static synchronized Path iconPath(String name) {
        Path p = ICON_PATHS.get(name);
        if (p == null) {
            String d = ICONS.get(name);
            p = d == null ? new Path() : parse(d);
            ICON_PATHS.put(name, p);
        }
        return p;
    }

    /** A 24-unit line icon, stroked 2 units wide, scaled to whatever bounds it gets. */
    static Drawable icon(Context c, String name, int color) { return new Icon(iconPath(name), color); }

    static final class Icon extends Drawable {
        private final Path mPath, mScaled = new Path();
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Matrix mMatrix = new Matrix();

        Icon(Path path, int color) {
            mPath = path;
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setStrokeJoin(Paint.Join.ROUND);
            mPaint.setColor(color);
        }

        void setColor(int color) { mPaint.setColor(color); invalidateSelf(); }

        @Override
        public void draw(Canvas canvas) {
            float w = getBounds().width(), h = getBounds().height();
            float s = Math.min(w, h) / 24f;
            mMatrix.setScale(s, s);
            mMatrix.postTranslate(getBounds().left + (w - 24 * s) / 2, getBounds().top + (h - 24 * s) / 2);
            mPath.transform(mMatrix, mScaled);
            mPaint.setStrokeWidth(2 * s);
            canvas.drawPath(mScaled, mPaint);
        }

        @Override public void setAlpha(int a) { mPaint.setAlpha(a); }
        @Override public void setColorFilter(ColorFilter f) { mPaint.setColorFilter(f); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
