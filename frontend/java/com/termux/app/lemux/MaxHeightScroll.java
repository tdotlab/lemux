package com.termux.app.lemux;

import android.content.Context;
import android.widget.ScrollView;

/** A ScrollView that wraps its content up to {@code max} pixels, then scrolls. */
final class MaxHeightScroll extends ScrollView {

    int max = Integer.MAX_VALUE;
    MaxHeightScroll(Context c) { super(c); }
    MaxHeightScroll(Context c, int maxPx) { super(c); max = maxPx; }
    /** At most this fraction of the screen height. */
    MaxHeightScroll(Context c, float screenFraction) {
        super(c);
        max = (int) (c.getResources().getDisplayMetrics().heightPixels * screenFraction);
    }
    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(Math.max(0, max), MeasureSpec.AT_MOST));
    }
}
