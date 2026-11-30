package com.opensms.messages;

import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A list row whose foreground can be swiped to reveal action buttons on the left and right (iOS style). */
public class SwipeRow extends FrameLayout {
    public interface FullSwipe { void onFullSwipe(boolean left); }

    public final LinearLayout leftActions, rightActions;
    public final FrameLayout fg;
    private float offset;
    public FullSwipe fullSwipe;

    public SwipeRow(Context c) {
        super(c);
        leftActions = new LinearLayout(c);
        rightActions = new LinearLayout(c);
        leftActions.setVisibility(INVISIBLE);
        rightActions.setVisibility(INVISIBLE);
        addView(leftActions, new LayoutParams(-2, -1, Gravity.LEFT));
        addView(rightActions, new LayoutParams(-2, -1, Gravity.RIGHT));
        fg = new FrameLayout(c);
        addView(fg, new LayoutParams(-1, -2));
    }

    @Override
    protected void onMeasure(int w, int h) {
        super.onMeasure(w, h);
        // action strips must be as tall as the foreground
        int fh = fg.getMeasuredHeight();
        int ws = MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED);
        int hs = MeasureSpec.makeMeasureSpec(fh, MeasureSpec.EXACTLY);
        leftActions.measure(ws, hs);
        rightActions.measure(ws, hs);
        setMeasuredDimension(getMeasuredWidth(), fh);
    }

    public TextView addAction(boolean left, String label, int color, Icon icon, View.OnClickListener l) {
        TextView t = new TextView(getContext());
        t.setText(label);
        t.setTextColor(0xFFFFFFFF);
        t.setTextSize(13);
        t.setGravity(Gravity.CENTER);
        t.setBackgroundColor(color);
        t.setMaxLines(2);
        int p = Ui.dp(getContext(), 4);
        t.setPadding(p, p, p, p);
        if (icon != null) { t.setCompoundDrawablesWithIntrinsicBounds(null, icon, null, null); t.setCompoundDrawablePadding(p); }
        t.setOnClickListener(v -> { close(); l.onClick(v); });
        (left ? leftActions : rightActions).addView(t, new LinearLayout.LayoutParams(Ui.dp(getContext(), 78), -1));
        return t;
    }

    public void clearActions() { leftActions.removeAllViews(); rightActions.removeAllViews(); }

    private int leftW() { return leftActions.getChildCount() * Ui.dp(getContext(), 78); }
    private int rightW() { return rightActions.getChildCount() * Ui.dp(getContext(), 78); }

    public boolean isOpen() { return Math.abs(offset) > 1; }
    public float getOffset() { return offset; }

    public void setOffset(float x) {
        float maxL = leftW() == 0 ? 0 : getWidth() * 0.9f;
        float maxR = rightW() == 0 ? 0 : getWidth() * 0.9f;
        x = Math.max(-maxR, Math.min(maxL, x));
        offset = x;
        fg.animate().cancel();
        fg.setTranslationX(x);
        leftActions.setVisibility(x > 0 ? VISIBLE : INVISIBLE);
        rightActions.setVisibility(x < 0 ? VISIBLE : INVISIBLE);
    }

    private void animateTo(final float x) {
        offset = x;
        fg.animate().translationX(x).setDuration(180).withEndAction(() -> {
            if (Math.abs(offset) < 1) { leftActions.setVisibility(INVISIBLE); rightActions.setVisibility(INVISIBLE); }
        }).start();
    }

    /** Called on finger up. */
    public void settle() {
        int lw = leftW(), rw = rightW();
        if (offset > 0 && lw > 0) {
            if (offset > getWidth() * 0.55f && fullSwipe != null) { animateTo(0); fullSwipe.onFullSwipe(true); }
            else animateTo(offset > lw * 0.5f ? lw : 0);
        } else if (offset < 0 && rw > 0) {
            if (-offset > getWidth() * 0.65f && fullSwipe != null) { animateTo(0); fullSwipe.onFullSwipe(false); }
            else animateTo(-offset > rw * 0.5f ? -rw : 0);
        } else animateTo(0);
    }

    public void close() { if (isOpen()) animateTo(0); }

    public void reset() {
        fg.animate().cancel();
        offset = 0;
        fg.setTranslationX(0);
        leftActions.setVisibility(INVISIBLE);
        rightActions.setVisibility(INVISIBLE);
    }
}
