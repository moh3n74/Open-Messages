package com.opensms.messages;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Messages deleted in the last 30 days, grouped by conversation, with Recover / Delete Permanently. */
public class RecentlyDeletedActivity extends Activity {
    private List<AppDb.Deleted> items = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        load();
    }

    private void load() {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            final List<AppDb.Deleted> l = AppDb.get(app).deleted();
            for (AppDb.Deleted d : l) for (String a : Util.splitAddrs(d.threadKey)) Util.contactName(app, a);
            Util.MAIN.post(() -> { if (!isFinishing()) { items = l; render(); } });
        });
    }

    private void render() {
        Grouped g = new Grouped(this, getString(R.string.recently_deleted));
        Map<String, List<AppDb.Deleted>> byConv = new LinkedHashMap<>();
        for (AppDb.Deleted d : items) {
            String k = d.threadKey == null ? "" : d.threadKey;
            List<AppDb.Deleted> l = byConv.get(k);
            if (l == null) { l = new ArrayList<>(); byConv.put(k, l); }
            l.add(d);
        }
        g.footer(getString(R.string.recently_deleted_info));
        g.section(null);
        if (byConv.isEmpty()) {
            TextView t = Ui.text(this, 16, Ui.secondary(this), false);
            t.setText(R.string.no_messages);
            g.custom(t);
        }
        long now = System.currentTimeMillis();
        for (final Map.Entry<String, List<AppDb.Deleted>> e : byConv.entrySet()) {
            final List<AppDb.Deleted> l = e.getValue();
            List<String> addrs = Util.splitAddrs(e.getKey());
            String name = addrs.size() > 1 ? Util.groupName(this, addrs) : Util.cachedName(e.getKey());
            long oldest = Long.MAX_VALUE;
            for (AppDb.Deleted d : l) oldest = Math.min(oldest, d.deletedAt);
            int days = (int) Math.max(1, 30 - (now - oldest) / (24L * 3600 * 1000));
            LinearLayout row = new LinearLayout(this);
            row.setGravity(Gravity.CENTER_VERTICAL);
            AvatarView av = new AvatarView(this);
            av.bind(addrs, name);
            LinearLayout.LayoutParams ap = new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44));
            ap.setMarginEnd(Ui.dp(this, 12));
            row.addView(av, ap);
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout l1 = new LinearLayout(this);
            TextView n = Ui.text(this, 16, Ui.label(this), true);
            n.setText(name);
            Ui.ellipsize(n, 1);
            l1.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            TextView dl = Ui.text(this, 13, Ui.secondary(this), false);
            dl.setText(getString(R.string.days_left, days));
            l1.addView(dl);
            col.addView(l1);
            TextView s = Ui.text(this, 14, Ui.secondary(this), false);
            String body = l.get(0).body;
            if ((body == null || body.isEmpty()) && l.get(0).files != null && !l.get(0).files.trim().isEmpty())
                body = "\uD83D\uDCF7 " + getString(R.string.photo);
            s.setText((l.size() > 1 ? getString(R.string.search_messages_n, l.size()) + " \u00B7 " : "") + (body == null ? "" : body.replace('\n', ' ')));
            Ui.ellipsize(s, 2);
            col.addView(s);
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            LinearLayout r = g.custom(row);
            r.setBackground(Ui.pressable(this, android.graphics.Color.TRANSPARENT, 0));
            r.setOnClickListener(v -> askOne(name, l));
        }
        if (!byConv.isEmpty()) {
            g.section(null);
            g.action(getString(R.string.recover_all), Ui.blue(this), () -> recover(new ArrayList<>(items)));
            g.action(getString(R.string.delete_all), Ui.red(this), () -> confirmPurge(new ArrayList<>(items)));
        }
        setContentView(g.root);
    }

    private void askOne(String name, final List<AppDb.Deleted> l) {
        new AlertDialog.Builder(this).setTitle(name)
                .setItems(new String[]{getString(R.string.recover), getString(R.string.delete_permanently)}, (d, w) -> {
                    if (w == 0) recover(l); else confirmPurge(l);
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void recover(final List<AppDb.Deleted> l) {
        if (!Util.isDefault(this)) { Toast.makeText(this, R.string.need_default, Toast.LENGTH_LONG).show(); return; }
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            int ok = 0;
            for (AppDb.Deleted d : l) if (Repo.recover(app, d)) ok++;
            final int fok = ok;
            Util.MAIN.post(() -> {
                Toast.makeText(this, fok > 0 ? getString(R.string.recovered) : getString(R.string.error_generic), Toast.LENGTH_SHORT).show();
                load();
            });
        });
    }

    private void confirmPurge(final List<AppDb.Deleted> l) {
        new AlertDialog.Builder(this).setMessage(R.string.delete_all_q)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    final Context app = getApplicationContext();
                    Util.IO.execute(() -> { for (AppDb.Deleted x : l) Repo.purge(app, x); Util.MAIN.post(this::load); });
                }).setNegativeButton(R.string.cancel, null).show();
    }
}
