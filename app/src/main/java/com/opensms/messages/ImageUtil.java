package com.opensms.messages;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.net.Uri;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;

/** Image decode / compress helpers (MMS pictures ~300 KB). Call off the main thread. */
public final class ImageUtil {
    private ImageUtil() {}

    public static final int MMS_MAX_BYTES = 300 * 1024;

    private static InputStream open(Context c, Uri u) throws Exception {
        if ("file".equals(u.getScheme())) return new FileInputStream(new File(u.getPath()));
        return c.getContentResolver().openInputStream(u);
    }

    /** Decodes with sampling so the longest edge is about maxEdge px. */
    public static Bitmap decode(Context c, Uri u, int maxEdge) {
        try {
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            try (InputStream in = open(c, u)) { BitmapFactory.decodeStream(in, null, o); }
            if (o.outWidth <= 0 || o.outHeight <= 0) return null;
            int sample = 1;
            while (Math.max(o.outWidth, o.outHeight) / (sample * 2) >= maxEdge) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            Bitmap bmp;
            try (InputStream in = open(c, u)) { bmp = BitmapFactory.decodeStream(in, null, o2); }
            if (bmp == null) return null;
            int rot = rotation(c, u);
            if (rot != 0) {
                Matrix m = new Matrix();
                m.postRotate(rot);
                Bitmap r = Bitmap.createBitmap(bmp, 0, 0, bmp.getWidth(), bmp.getHeight(), m, true);
                if (r != bmp) bmp.recycle();
                bmp = r;
            }
            return bmp;
        } catch (Throwable t) {
            return null;
        }
    }

    private static int rotation(Context c, Uri u) {
        if (Build.VERSION.SDK_INT < 24) return 0;
        try (InputStream in = open(c, u)) {
            android.media.ExifInterface e = new android.media.ExifInterface(in);
            int o = e.getAttributeInt(android.media.ExifInterface.TAG_ORIENTATION, 1);
            if (o == 6) return 90;
            if (o == 3) return 180;
            if (o == 8) return 270;
        } catch (Throwable ignored) { }
        return 0;
    }

    /** JPEG bytes no larger than maxBytes (shrinks quality, then dimensions). */
    public static byte[] compress(Context c, Uri u, int maxBytes) {
        Bitmap bmp = decode(c, u, 1600);
        if (bmp == null) return null;
        try {
            int edge = 1280;
            while (true) {
                Bitmap scaled = scaleTo(bmp, edge);
                for (int q = 85; q >= 35; q -= 10) {
                    ByteArrayOutputStream out = new ByteArrayOutputStream();
                    scaled.compress(Bitmap.CompressFormat.JPEG, q, out);
                    if (out.size() <= maxBytes) {
                        if (scaled != bmp) scaled.recycle();
                        return out.toByteArray();
                    }
                }
                if (scaled != bmp) scaled.recycle();
                edge = (int) (edge * 0.75f);
                if (edge < 240) return null;
            }
        } finally {
            bmp.recycle();
        }
    }

    private static Bitmap scaleTo(Bitmap b, int edge) {
        int w = b.getWidth(), h = b.getHeight();
        int max = Math.max(w, h);
        if (max <= edge) return b;
        float s = edge / (float) max;
        return Bitmap.createScaledBitmap(b, Math.max(1, Math.round(w * s)), Math.max(1, Math.round(h * s)), true);
    }

    /** Compresses an image into a private file; returns null on failure. */
    public static File compressToFile(Context c, Uri u, File dir) {
        byte[] jpeg = compress(c, u, MMS_MAX_BYTES);
        if (jpeg == null) return null;
        try {
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "img_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(jpeg); }
            return f;
        } catch (Exception e) { return null; }
    }

    public static byte[] readFile(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        } catch (Exception e) { return null; }
    }

    public static byte[] readUri(Context c, Uri u) {
        try (InputStream in = open(c, u)) {
            if (in == null) return null;
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            return o.toByteArray();
        } catch (Exception e) { return null; }
    }
}
