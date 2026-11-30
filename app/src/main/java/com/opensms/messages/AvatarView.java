package com.opensms.messages;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.List;

/** Circular avatar: contact photo, or iOS gray-gradient circle with initials / silhouette. */
public class AvatarView extends View {
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint img = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint person = new Paint(Paint.ANTI_ALIAS_FLAG);
    private Bitmap photo;
    private String initials = "";
    private boolean group;
    private String loadKey;
    private int lastW = -1;

    public AvatarView(Context c) {
        super(c);
        text.setColor(Color.WHITE);
        text.setTextAlign(Paint.Align.CENTER);
        text.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        person.setColor(Color.WHITE);
    }

    /** Binds to one or more addresses; loads the contact photo asynchronously. */
    public void bind(List<String> addrs, String name) {
        group = addrs != null && addrs.size() > 1;
        initials = group ? "" : Util.initials(name);
        final String key = addrs == null || addrs.isEmpty() ? "" : addrs.get(0) + (group ? "#g" : "");
        loadKey = key;
        photo = null;
        if (!group && addrs != null && !addrs.isEmpty()) {
            final String addr = addrs.get(0);
            Bitmap cached = Util.BITMAPS.get("photo:" + Util.norm(addr));
            if (cached != null) photo = cached;
            else {
                final Context app = getContext().getApplicationContext();
                Util.IMG.execute(() -> {
                    final Bitmap b = Util.contactPhoto(app, addr);
                    if (b != null) Util.MAIN.post(() -> { if (key.equals(loadKey)) { photo = b; invalidate(); } });
                });
            }
        }
        invalidate();
    }

    public void setBitmap(Bitmap b) { photo = b; loadKey = null; invalidate(); }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float d = Math.min(w, h), r = d / 2f, cx = w / 2f, cy = h / 2f;
        if (photo != null) {
            BitmapShader sh = new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float scale = d / Math.min(photo.getWidth(), photo.getHeight());
            Matrix m = new Matrix();
            m.setScale(scale, scale);
            m.postTranslate(cx - photo.getWidth() * scale / 2f, cy - photo.getHeight() * scale / 2f);
            sh.setLocalMatrix(m);
            img.setShader(sh);
            c.drawCircle(cx, cy, r, img);
            return;
        }
        if (lastW != (int) d) {
            boolean dk = Ui.dark(getContext());
            fill.setShader(new LinearGradient(0, cy - r, 0, cy + r,
                    Color.parseColor(dk ? "#7D7D84" : "#A5ABB8"), Color.parseColor(dk ? "#56565C" : "#858994"),
                    Shader.TileMode.CLAMP));
            lastW = (int) d;
        }
        c.drawCircle(cx, cy, r, fill);
        if (!initials.isEmpty()) {
            text.setTextSize(d * (initials.length() > 1 ? 0.38f : 0.44f));
            Paint.FontMetrics fm = text.getFontMetrics();
            c.drawText(initials, cx, cy - (fm.ascent + fm.descent) / 2f, text);
        } else if (group) {
            drawPerson(c, cx - r * 0.28f, cy + r * 0.02f, r * 0.62f, 0.75f);
            drawPerson(c, cx + r * 0.22f, cy + r * 0.08f, r * 0.72f, 1f);
        } else {
            drawPerson(c, cx, cy, r, 1f);
        }
    }

    private void drawPerson(Canvas c, float cx, float cy, float r, float alpha) {
        person.setAlpha((int) (255 * alpha));
        c.save();
        c.clipRect(cx - r, cy - r, cx + r, cy + r);
        c.drawCircle(cx, cy - r * 0.22f, r * 0.36f, person);
        c.drawOval(new RectF(cx - r * 0.66f, cy + r * 0.24f, cx + r * 0.66f, cy + r * 1.3f), person);
        c.restore();
    }
}
