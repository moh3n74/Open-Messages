package com.opensms.messages;

import android.app.Activity;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

/** Full-screen picture with Share and Save. */
public class ImageViewerActivity extends Activity {
    private Uri src;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String u = getIntent().getStringExtra("uri");
        if (u == null) { finish(); return; }
        src = Uri.parse(u);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setOnClickListener(v -> finish());
        root.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8));
        bar.setBackgroundColor(0x66000000);
        ImageView close = new ImageView(this);
        close.setImageDrawable(new Icon(this, Icon.CLOSE, Color.WHITE, 22));
        close.setScaleType(ImageView.ScaleType.CENTER);
        close.setOnClickListener(v -> finish());
        bar.addView(close, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        bar.addView(new android.view.View(this), new LinearLayout.LayoutParams(0, 1, 1));
        if (Build.VERSION.SDK_INT >= 29) {
            TextView save = Ui.text(this, 16, Color.WHITE, false);
            save.setText(R.string.save);
            save.setPadding(Ui.dp(this, 12), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
            save.setOnClickListener(v -> save());
            bar.addView(save);
        }
        ImageView share = new ImageView(this);
        share.setImageDrawable(new Icon(this, Icon.SHARE, Color.WHITE, 22));
        share.setScaleType(ImageView.ScaleType.CENTER);
        share.setOnClickListener(v -> share());
        bar.addView(share, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        root.addView(bar, new FrameLayout.LayoutParams(-1, -2, Gravity.TOP));
        setContentView(root);

        final Context app = getApplicationContext();
        final int edge = Math.max(getResources().getDisplayMetrics().widthPixels, getResources().getDisplayMetrics().heightPixels);
        Util.IMG.execute(() -> {
            final Bitmap bmp = ImageUtil.decode(app, src, edge);
            Util.MAIN.post(() -> { if (!isFinishing() && bmp != null) iv.setImageBitmap(bmp); });
        });
    }

    private File copyToShare() {
        byte[] d = ImageUtil.readUri(this, src);
        if (d == null) return null;
        File f = new File(MmsFileProvider.dir(this, "share"), "image_" + System.currentTimeMillis() + ".jpg");
        try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(d); return f; } catch (Exception e) { return null; }
    }

    private void share() {
        Util.IO.execute(() -> {
            final File f = copyToShare();
            Util.MAIN.post(() -> {
                if (f == null) { Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show(); return; }
                Uri u = MmsFileProvider.uriFor(f);
                Intent i = new Intent(Intent.ACTION_SEND);
                i.setType("image/jpeg");
                i.putExtra(Intent.EXTRA_STREAM, u);
                i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                try { startActivity(Intent.createChooser(i, getString(R.string.share))); } catch (Exception ignored) { }
            });
        });
    }

    private void save() {
        if (Build.VERSION.SDK_INT < 29) return;
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            boolean ok = false;
            byte[] d = ImageUtil.readUri(app, src);
            if (d != null) {
                try {
                    ContentValues v = new ContentValues();
                    v.put(MediaStore.Images.Media.DISPLAY_NAME, "Messages_" + System.currentTimeMillis() + ".jpg");
                    v.put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg");
                    v.put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Messages");
                    Uri out = app.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, v);
                    if (out != null) try (OutputStream os = app.getContentResolver().openOutputStream(out)) {
                        if (os != null) { os.write(d); ok = true; }
                    }
                } catch (Exception ignored) { }
            }
            final boolean fok = ok;
            Util.MAIN.post(() -> Toast.makeText(this, fok ? R.string.saved : R.string.error_generic, Toast.LENGTH_SHORT).show());
        });
    }
}
