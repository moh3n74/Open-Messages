package com.opensms.messages;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/** iOS message bubble with optional tail. The tail side always reserves TAIL px so bubbles align. */
public class BubbleDrawable extends Drawable {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float radius, tail;
    private boolean tailRight, showTail, dashed;
    private final Path path = new Path();

    public BubbleDrawable(Context c, int color) {
        radius = Ui.dp(c, 18);
        tail = Ui.dp(c, 6);
        p.setColor(color);
    }

    public static int tailWidth(Context c) { return Ui.dp(c, 6); }

    public BubbleDrawable set(int color, boolean tailRight, boolean showTail, boolean dashed) {
        p.setColor(color);
        this.tailRight = tailRight;
        this.showTail = showTail;
        this.dashed = dashed;
        if (dashed) {
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(radius / 9f);
            p.setPathEffect(new DashPathEffect(new float[]{radius / 3f, radius / 4f}, 0));
        } else {
            p.setStyle(Paint.Style.FILL);
            p.setPathEffect(null);
        }
        invalidateSelf();
        return this;
    }

    @Override
    public void draw(Canvas c) {
        Rect b = getBounds();
        float w = b.width(), h = b.height();
        float r = Math.min(radius, h / 2f);
        RectF body = tailRight ? new RectF(b.left, b.top, b.right - tail, b.bottom)
                : new RectF(b.left + tail, b.top, b.right, b.bottom);
        if (dashed) body.inset(p.getStrokeWidth(), p.getStrokeWidth());
        path.reset();
        path.addRoundRect(body, r, r, Path.Direction.CW);
        if (showTail && !dashed && w > tail * 3 && h > r) {
            Path t = new Path();
            float bottom = body.bottom;
            if (tailRight) {
                float x = body.right;
                t.moveTo(x - r * 0.9f, bottom);
                t.lineTo(x - r * 0.2f, bottom - r * 0.6f);
                t.lineTo(x, bottom - r * 1.2f);
                t.cubicTo(x, bottom - r * 0.45f, x + tail * 0.35f, bottom - tail * 0.25f, x + tail, bottom);
                t.cubicTo(x + tail * 0.1f, bottom + tail * 0.1f, x - tail * 0.9f, bottom - tail * 0.25f, x - tail * 1.6f, bottom - tail * 0.45f);
                t.cubicTo(x - tail * 2.2f, bottom - tail * 0.05f, x - r * 0.75f, bottom, x - r * 0.9f, bottom);
            } else {
                float x = body.left;
                t.moveTo(x + r * 0.9f, bottom);
                t.lineTo(x + r * 0.2f, bottom - r * 0.6f);
                t.lineTo(x, bottom - r * 1.2f);
                t.cubicTo(x, bottom - r * 0.45f, x - tail * 0.35f, bottom - tail * 0.25f, x - tail, bottom);
                t.cubicTo(x - tail * 0.1f, bottom + tail * 0.1f, x + tail * 0.9f, bottom - tail * 0.25f, x + tail * 1.6f, bottom - tail * 0.45f);
                t.cubicTo(x + tail * 2.2f, bottom - tail * 0.05f, x + r * 0.75f, bottom, x + r * 0.9f, bottom);
            }
            t.close();
            path.op(t, Path.Op.UNION);
        }
        c.drawPath(path, p);
    }

    @Override public void setAlpha(int a) { p.setAlpha(a); }
    @Override public void setColorFilter(ColorFilter cf) { p.setColorFilter(cf); }
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
