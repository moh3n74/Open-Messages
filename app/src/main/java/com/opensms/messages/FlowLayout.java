package com.opensms.messages;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;

/** Wrapping row layout (recipient chips). Children use MarginLayoutParams. RTL aware. */
public class FlowLayout extends ViewGroup {
    private final int gap;

    public FlowLayout(Context c) { super(c); gap = Ui.dp(c, 6); }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int maxW = MeasureSpec.getSize(wSpec) - getPaddingLeft() - getPaddingRight();
        int x = 0, y = 0, rowH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            LayoutParams lp = ch.getLayoutParams();
            boolean fillRest = lp.width == LayoutParams.MATCH_PARENT;
            if (fillRest) {
                int rest = maxW - x;
                if (rest < Ui.dp(getContext(), 120)) { x = 0; y += rowH + gap; rowH = 0; rest = maxW; }
                ch.measure(MeasureSpec.makeMeasureSpec(rest, MeasureSpec.EXACTLY),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            } else {
                ch.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
                        MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
                if (x > 0 && x + ch.getMeasuredWidth() > maxW) { x = 0; y += rowH + gap; rowH = 0; }
            }
            x += ch.getMeasuredWidth() + gap;
            rowH = Math.max(rowH, ch.getMeasuredHeight());
        }
        int h = y + rowH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(MeasureSpec.getSize(wSpec), resolveSize(h, hSpec));
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        boolean rtl = getLayoutDirection() == LAYOUT_DIRECTION_RTL;
        int maxW = r - l - getPaddingLeft() - getPaddingRight();
        int x = 0, y = getPaddingTop(), rowH = 0;
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            int cw = ch.getMeasuredWidth(), chh = ch.getMeasuredHeight();
            if (x > 0 && x + cw > maxW) { x = 0; y += rowH + gap; rowH = 0; }
            int left = rtl ? (r - l - getPaddingRight() - x - cw) : (getPaddingLeft() + x);
            ch.layout(left, y, left + cw, y + chh);
            x += cw + gap;
            rowH = Math.max(rowH, chh);
        }
    }
}
