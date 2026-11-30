package com.opensms.messages;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.widget.ListView;

/** ListView that lets {@link SwipeRow} children be swiped horizontally while keeping vertical scrolling. */
public class SwipeListView extends ListView {
    private final int slop;
    private float downX, downY, startOffset;
    private boolean swiping, consume;
    private SwipeRow active, open;
    public boolean swipeEnabled = true;

    public SwipeListView(Context c) {
        super(c);
        slop = ViewConfiguration.get(c).getScaledTouchSlop();
    }

    private SwipeRow rowAt(float x, float y) {
        for (int i = 0; i < getChildCount(); i++) {
            View ch = getChildAt(i);
            if (ch instanceof SwipeRow && y >= ch.getTop() && y < ch.getBottom()) return (SwipeRow) ch;
        }
        return null;
    }

    public void closeOpen() { if (open != null) { open.close(); open = null; } }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        switch (ev.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = ev.getX(); downY = ev.getY();
                swiping = false; consume = false;
                active = rowAt(downX, downY);
                if (open != null && open != active) {
                    open.close(); open = null;
                    consume = true; // tap elsewhere just closes the open row
                    return true;
                }
                break;
            case MotionEvent.ACTION_MOVE:
                if (!swiping && swipeEnabled && active != null) {
                    float dx = ev.getX() - downX, dy = ev.getY() - downY;
                    if (Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy) * 1.4f) {
                        swiping = true;
                        startOffset = active.getOffset() - (dx > 0 ? slop : -slop);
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
        if (consume) {
            int a = ev.getActionMasked();
            if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) consume = false;
            return true;
        }
        if (swiping && active != null) {
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_MOVE:
                    active.setOffset(startOffset + ev.getX() - downX);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    active.settle();
                    open = active.isOpen() ? active : null;
                    swiping = false;
                    return true;
            }
            return true;
        }
        return super.onTouchEvent(ev);
    }
}
