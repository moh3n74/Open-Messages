package com.opensms.messages;

import android.animation.ValueAnimator;
import android.content.Context;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.ListView;

/** Chat list: horizontal drag toward the start reveals per-message timestamps (like iOS). */
public class ChatListView extends ListView {
    public interface RevealListener { void onReveal(float offset); }

    private final int slop, max;
    private float downX, downY;
    private boolean dragging;
    private float offset;
    private ValueAnimator anim;
    public RevealListener listener;
    public boolean enabledReveal = true;

    public ChatListView(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
        max = Ui.dp(c, 64);
    }

    public float getRevealOffset() { return offset; }

    private int dir() { return Ui.rtl(getContext()) ? 1 : -1; }

    private void apply(float o) { offset = o; if (listener != null) listener.onReveal(o); }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX(); downY = ev.getY(); dragging = false;
                break;
            case MotionEvent.ACTION_MOVE:
                if (!dragging && enabledReveal) {
                    float dx = (ev.getX() - downX) * dir(), dy = ev.getY() - downY;
                    if (dx > slop && dx > Math.abs(dy) * 1.5f) {
                        dragging = true;
                        if (anim != null) anim.cancel();
                        if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
                        MotionEvent cancel = MotionEvent.obtain(ev);
                        cancel.setAction(MotionEvent.ACTION_CANCEL);
                        super.onTouchEvent(cancel);
                        cancel.recycle();
                        return true;
                    }
                }
                break;
        }
        return super.onInterceptTouchEvent(ev);
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (dragging) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE: {
                    float dx = (ev.getX() - downX) * dir() - slop;
                    float o = Math.max(0, Math.min(max, dx * 0.8f));
                    apply(o * dir());
                    return true;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragging = false;
                    anim = ValueAnimator.ofFloat(offset, 0f);
                    anim.setDuration(220);
                    anim.addUpdateListener(a -> apply((Float) a.getAnimatedValue()));
                    anim.start();
                    return true;
            }
            return true;
        }
        return super.onTouchEvent(ev);
    }
}
