package com.termux.app.lemux;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.View;

/** An agent's little bot: a shaded body with eyes that breathes, glances, blinks and hops when
 *  tapped. Drawn in the mockups' 64-unit box, so the shaders are built once per shape and colour.
 *  With Motion off (the app setting, or the system's animator scale at 0) it stands still. */
final class BotView extends View {

    private static final long BOB = 3400, BLINK = 5600, HOP = 800;

    private String mShape = "blob";
    private int mColor = Ui.COLOURS[0];
    private final Paint mFill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mShade = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mGloss = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mRim = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mEye = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mShine = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint mShadow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF mBox = new RectF(), mTmp = new RectF();
    private final long mPhase = (long) (Math.random() * 10_000);
    private long mHopAt = -1;
    private boolean mHops = true;

    BotView(Context c) {
        super(c);
        mEye.setColor(0xFF0E0F13);
        mShine.setColor(0xFFFFFFFF);
        mShine.setAlpha(Math.round(255 * 0.85f));
        mShadow.setColor(0xFF000000);
        build();
        setOnClickListener(v -> hop());
    }

    /** Whether the bots move: the app's Motion switch, unless the system has animations off. */
    static boolean motion(Context c) {
        long now = SystemClock.uptimeMillis();
        if (now - sMotionAt > 1000) {
            float scale = Settings.Global.getFloat(c.getContentResolver(), Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            sMotion = scale != 0 && c.getSharedPreferences("lemux", Context.MODE_PRIVATE).getBoolean("motion", true);
            sMotionAt = now;
        }
        return sMotion;
    }

    private static boolean sMotion = true;
    private static long sMotionAt = -10_000;

    /** After the Motion switch changes. */
    static void motionChanged() { sMotionAt = -10_000; }

    void set(String shape, int color) {
        mShape = Shapes.shape(shape);
        mColor = color;
        build();
        invalidate();
    }

    /** Rows of the home list pass their taps on instead of hopping. */
    void setHops(boolean hops) {
        mHops = hops;
        if (!hops) { setOnClickListener(null); setClickable(false); }
    }

    void hop() {
        if (!mHops || !motion(getContext())) return;
        mHopAt = SystemClock.uptimeMillis();
        invalidate();
    }

    private void build() {
        mFill.setColor(mColor);
        Path body = Shapes.body(mShape);
        body.computeBounds(mBox, true);
        float l = mBox.left, t = mBox.top, w = mBox.width(), h = mBox.height(), m = Math.max(w, h);
        mShade.setShader(new LinearGradient(0, t, 0, t + h,
            new int[]{0x4DFFFFFF, 0x00FFFFFF, 0x4D000000}, new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP));
        mGloss.setShader(new RadialGradient(l + 0.34f * w, t + 0.26f * h, 0.42f * m,
            new int[]{0x8CFFFFFF, 0x1AFFFFFF, 0x00FFFFFF}, new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));
        mRim.setShader(new RadialGradient(l + w / 2, t + h / 2, 0.5f * m,
            new int[]{0x00000000, 0x00000000, 0x47000000}, new float[]{0f, 0.72f, 1f}, Shader.TileMode.CLAMP));
    }

    private static float ease(float x) { return x < 0 ? 0 : x > 1 ? 1 : x * x * (3 - 2 * x); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        boolean motion = motion(getContext());
        long now = SystemClock.uptimeMillis() + mPhase;

        float lift = 0, sx = 1, sy = 1, glance = 0, blink = 1;
        boolean hopping = false;
        if (motion) {
            double b = 0.5 - 0.5 * Math.cos(2 * Math.PI * (now % BOB) / BOB);
            lift = (float) (-2.6 * b);
            sx = (float) (1 - 0.018 * b);
            sy = (float) (1 + 0.026 * b);
            float f = (now % BLINK) / (float) BLINK;
            glance = 1.8f * (f < 0.41f ? 0 : f < 0.45f ? ease((f - 0.41f) / 0.04f) : f < 0.51f ? 1 : f < 0.55f ? 1 - ease((f - 0.51f) / 0.04f) : 0);
            if (f > 0.93f && f < 0.96f) blink = 1 - 0.88f * (1 - Math.abs(f - 0.945f) / 0.015f);
            if (mHopAt >= 0) {
                float p = (SystemClock.uptimeMillis() - mHopAt) / (float) HOP;
                if (p >= 1) mHopAt = -1;
                else {
                    hopping = true;
                    if (p < 0.15f) { float k = ease(p / 0.15f); sx = 1 + 0.12f * k; sy = 1 - 0.16f * k; }
                    else if (p < 0.55f) { float k = (p - 0.15f) / 0.4f; lift = -11 * (float) Math.sin(k * Math.PI / 2); sx = 0.94f; sy = 1.08f; }
                    else if (p < 0.82f) { float k = (p - 0.55f) / 0.27f; lift = -11 * (1 - k * k); sx = 0.96f; sy = 1.05f; }
                    else { float k = (p - 0.82f) / 0.18f; float s = (float) Math.sin(k * Math.PI); sx = 1 + 0.07f * s; sy = 1 - 0.09f * s; }
                }
            }
        }

        float s = Math.min(w, h) / 74f;
        c.save();
        c.translate((w - 64 * s) / 2, (h - 64 * s) / 2 + 4 * s);
        c.scale(s, s);

        // The shadow under the bot shrinks as it rises.
        float lifted = Math.min(1, -lift / 11f);
        mShadow.setAlpha(Math.round(255 * (0.32f - 0.18f * lifted)));
        float sw = 17 * (1 - 0.3f * lifted);
        mTmp.set(32 - sw, 57.5f, 32 + sw, 61);
        c.drawOval(mTmp, mShadow);

        c.translate(0, lift);
        c.scale(sx, sy, 32, mBox.bottom);
        Path body = Shapes.body(mShape);
        c.drawPath(body, mFill);
        c.drawPath(body, mShade);
        c.drawPath(body, mGloss);
        c.drawPath(body, mRim);

        float[] e = Shapes.eyes(mShape);
        for (int i = 0; i < 2; i++) {
            float x = e[i * 2] + glance, y = e[i * 2 + 1], ew = e[4], eh = e[5];
            c.save();
            c.scale(1, blink, x + ew / 2, y + eh / 2);
            mTmp.set(x, y, x + ew, y + eh);
            c.drawRoundRect(mTmp, ew / 2, ew / 2, mEye);
            if (blink > 0.5f) c.drawCircle(x + 3.84f, y + 2.59f, 1.05f, mShine);
            c.restore();
        }
        c.restore();

        if (motion && isShown()) {
            if (hopping) postInvalidateOnAnimation();
            else postInvalidateDelayed(40);
        }
    }

    /** The agent's working indicator: a ring that turns in its colour (a still ring with Motion off). */
    static final class Spinner extends View {
        private final Paint mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF mArc = new RectF();

        Spinner(Context c, int color) {
            super(c);
            mPaint.setStyle(Paint.Style.STROKE);
            mPaint.setStrokeCap(Paint.Cap.ROUND);
            mPaint.setColor(color);
        }

        void setColor(int color) { mPaint.setColor(color); invalidate(); }

        @Override
        protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight(), d = Math.min(w, h), sw = Math.max(2, d / 8);
            mPaint.setStrokeWidth(sw);
            mArc.set((w - d) / 2 + sw, (h - d) / 2 + sw, (w + d) / 2 - sw, (h + d) / 2 - sw);
            boolean motion = motion(getContext());
            float start = motion ? (SystemClock.uptimeMillis() % 900) / 900f * 360 : -90;
            c.drawArc(mArc, start, 270, false, mPaint);
            if (motion && isShown()) postInvalidateOnAnimation();
        }
    }
}
