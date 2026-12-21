package com.termux.app.lemux;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Two pills side by side where the first gives way: the second keeps its width and the first
 *  gets what is left. */
final class PillRow extends ViewGroup {
    private final int mGap;

    PillRow(Context c, int gapPx) { super(c); mGap = gapPx; }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int max = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED ? Integer.MAX_VALUE / 2 : MeasureSpec.getSize(widthSpec);
        int left = max, used = 0, h = 0;
        for (int i = getChildCount() - 1; i >= 0; i--) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            v.measure(MeasureSpec.makeMeasureSpec(Math.max(0, left), MeasureSpec.AT_MOST), getChildMeasureSpec(heightSpec, 0, v.getLayoutParams().height));
            left -= v.getMeasuredWidth() + mGap;
            used += v.getMeasuredWidth() + (used > 0 ? mGap : 0);
            h = Math.max(h, v.getMeasuredHeight());
        }
        setMeasuredDimension(resolveSize(used, widthSpec), resolveSize(h, heightSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int x = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View v = getChildAt(i);
            if (v.getVisibility() == GONE) continue;
            int y = (b - t - v.getMeasuredHeight()) / 2;
            v.layout(x, y, x + v.getMeasuredWidth(), y + v.getMeasuredHeight());
            x += v.getMeasuredWidth() + mGap;
        }
    }
}
