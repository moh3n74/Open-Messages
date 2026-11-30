package com.opensms.messages;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.database.Cursor;
import android.os.Build;
import android.os.Bundle;
import android.provider.BlockedNumberContract;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** Blocked numbers (system BlockedNumberContract; readable by the default SMS app). */
public class BlockedActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        load();
    }

    private void load() {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            final List<String[]> nums = new ArrayList<>();
            if (Build.VERSION.SDK_INT >= 24) {
                try (Cursor c = app.getContentResolver().query(BlockedNumberContract.BlockedNumbers.CONTENT_URI,
                        new String[]{BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER}, null, null, null)) {
                    if (c != null) while (c.moveToNext()) {
                        String n = c.getString(0);
                        if (n != null) nums.add(new String[]{n, Util.contactName(app, n)});
                    }
                } catch (Exception ignored) { }
            }
            Util.MAIN.post(() -> { if (!isFinishing()) render(nums); });
        });
    }

    private void render(List<String[]> nums) {
        Grouped g = new Grouped(this, getString(R.string.blocked_contacts));
        g.section(null);
        if (nums.isEmpty()) {
            TextView t = Ui.text(this, 16, Ui.secondary(this), false);
            t.setText(Util.isDefault(this) ? R.string.no_blocked : R.string.need_default);
            g.custom(t);
        }
        for (final String[] n : nums) {
            g.value(n[1], getString(R.string.unblock), () -> new AlertDialog.Builder(this).setTitle(n[1])
                    .setPositiveButton(R.string.unblock, (d, w) -> {
                        final Context app = getApplicationContext();
                        Util.IO.execute(() -> { Util.unblock(app, n[0]); Util.MAIN.post(this::load); });
                    }).setNegativeButton(R.string.cancel, null).show());
        }
        setContentView(g.root);
    }
}
