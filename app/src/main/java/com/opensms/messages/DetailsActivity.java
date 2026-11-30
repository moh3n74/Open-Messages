package com.opensms.messages;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentUris;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.telephony.SubscriptionInfo;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Conversation details: contact, call, Hide Alerts, SIM, photos, block, junk, delete. */
public class DetailsActivity extends Activity {
    private long threadId;
    private List<String> recipients = new ArrayList<>();
    private boolean muted, blocked, junk;
    private List<Long> photos = new ArrayList<>();

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        threadId = getIntent().getLongExtra("thread_id", -1);
        recipients = Util.splitAddrs(getIntent().getStringExtra("address"));
        load();
    }

    private void load() {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            List<String> rec = recipients.isEmpty() ? Repo.recipients(app, threadId) : recipients;
            for (String a : rec) Util.contactName(app, a);
            final boolean m = AppDb.get(app).isMuted(threadId);
            final boolean bl = rec.size() == 1 && Util.isBlocked(app, rec.get(0));
            final boolean jk = rec.size() == 1 && Util.isSpam(app, rec.get(0), Util.spamSet(app));
            final List<Long> ph = Repo.imageParts(app, threadId, 60);
            final List<String> frec = rec;
            Util.MAIN.post(() -> {
                if (isFinishing()) return;
                recipients = frec; muted = m; blocked = bl; junk = jk; photos = ph;
                render();
            });
        });
    }

    private void render() {
        final boolean single = recipients.size() == 1;
        final String addr = single ? recipients.get(0) : null;
        final String name = single ? Util.contactName(this, addr) : Util.groupName(this, recipients);
        Grouped g = new Grouped(this, getString(R.string.details));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_HORIZONTAL);
        head.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
        AvatarView av = new AvatarView(this);
        av.bind(recipients, name);
        head.addView(av, new LinearLayout.LayoutParams(Ui.dp(this, 96), Ui.dp(this, 96)));
        TextView n = Ui.text(this, 24, Ui.label(this), true);
        n.setText(name);
        n.setGravity(Gravity.CENTER);
        n.setPadding(Ui.dp(this, 16), Ui.dp(this, 10), Ui.dp(this, 16), 0);
        head.addView(n);
        if (single && !Util.pretty(addr).equals(name)) {
            TextView num = Ui.text(this, 15, Ui.secondary(this), false);
            num.setText(Util.pretty(addr));
            head.addView(num);
        }
        if (single) {
            LinearLayout actions = new LinearLayout(this);
            actions.setPadding(0, Ui.dp(this, 16), 0, 0);
            actions.addView(actionButton(Icon.PHONE, getString(R.string.call), v -> call(addr)), btnLp());
            final long cid = Util.contactId(this, addr);
            actions.addView(actionButton(Icon.INFO, getString(R.string.contact), v -> openContact(addr, cid)), btnLp());
            head.addView(actions, new LinearLayout.LayoutParams(-1, -2));
        }
        g.body.addView(head);

        if (!single) {
            g.section(getString(R.string.recipients));
            for (final String a : recipients) {
                final long cid = Util.contactId(this, a);
                g.value(Util.contactName(this, a), Util.contactName(this, a).equals(Util.pretty(a)) ? "" : Util.pretty(a),
                        () -> openContact(a, cid));
            }
        } else {
            final long cid = Util.contactId(this, addr);
            g.section(null);
            g.action(getString(cid >= 0 ? R.string.open_contact : R.string.add_contact), Ui.blue(this), () -> openContact(addr, cid));
        }

        g.section(null);
        g.toggle(getString(R.string.hide_alerts), null, muted, (v, on) -> {
            muted = on;
            final Context app = getApplicationContext();
            Util.IO.execute(() -> AppDb.get(app).setMuted(threadId, on));
        });
        final List<SubscriptionInfo> sims = Util.sims(this);
        if (sims.size() >= 2) {
            final String key = single ? Util.norm(addr) : "t" + threadId;
            int cur = Util.preferredSim(this, key);
            String label = Util.simLabel(this, sims.get(0));
            for (SubscriptionInfo s : sims) if (s.getSubscriptionId() == cur) label = Util.simLabel(this, s);
            final TextView simVal = g.value(getString(R.string.send_with), label, null);
            ((View) simVal.getParent()).setOnClickListener(v -> {
                String[] labels = new String[sims.size()];
                for (int i = 0; i < sims.size(); i++) labels[i] = Util.simLabel(this, sims.get(i));
                new AlertDialog.Builder(this).setTitle(R.string.send_with).setItems(labels, (d, w) -> {
                    Util.prefs(this).edit().putInt("sim_" + key, sims.get(w).getSubscriptionId()).apply();
                    simVal.setText(labels[w]);
                }).show();
            });
        }

        g.section(getString(R.string.photos));
        if (photos.isEmpty()) {
            TextView t = Ui.text(this, 15, Ui.secondary(this), false);
            t.setText(R.string.no_photos);
            g.custom(t);
        } else {
            LinearLayout grid = new LinearLayout(this);
            grid.setOrientation(LinearLayout.VERTICAL);
            LinearLayout row = null;
            int cell = (getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 32 + 28 + 8)) / 3;
            for (int i = 0; i < photos.size(); i++) {
                if (i % 3 == 0) { row = new LinearLayout(this); grid.addView(row); }
                row.addView(thumb(photos.get(i), cell), thumbLp(cell));
            }
            g.custom(grid);
        }

        g.section(null);
        if (single) {
            g.action(getString(junk ? R.string.not_junk : R.string.report_junk), Ui.red(this), () -> {
                Util.setSpam(this, addr, !junk);
                Toast.makeText(this, !junk ? R.string.junk_reported : R.string.moved_to_messages, Toast.LENGTH_SHORT).show();
                load();
            });
            g.action(getString(blocked ? R.string.unblock_caller : R.string.block_caller), Ui.red(this), () -> toggleBlock(addr, name));
        }
        g.action(getString(R.string.delete_conversation), Ui.red(this), this::confirmDelete);
        setContentView(g.root);
    }

    private LinearLayout.LayoutParams btnLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 64), 1);
        lp.setMargins(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        return lp;
    }

    private LinearLayout.LayoutParams thumbLp(int cell) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(cell, cell);
        lp.setMargins(Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2), Ui.dp(this, 2));
        return lp;
    }

    private View actionButton(int icon, String label, View.OnClickListener l) {
        LinearLayout b = new LinearLayout(this);
        b.setOrientation(LinearLayout.VERTICAL);
        b.setGravity(Gravity.CENTER);
        b.setBackground(Ui.pressable(this, Ui.cell(this), Ui.dp(this, 12)));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(this, icon, Ui.blue(this), 22));
        b.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 24), Ui.dp(this, 24)));
        TextView t = Ui.text(this, 12, Ui.blue(this), false);
        t.setText(label);
        b.addView(t);
        b.setOnClickListener(l);
        return b;
    }

    private View thumb(final long pid, int size) {
        final ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setBackgroundColor(Ui.incoming(this));
        ChatActivity.roundClip(iv, Ui.dp(this, 6));
        final String key = "part:" + pid;
        Bitmap cached = Util.BITMAPS.get(key);
        if (cached != null) iv.setImageBitmap(cached);
        else {
            final Context app = getApplicationContext();
            Util.IMG.execute(() -> {
                final Bitmap bmp = ImageUtil.decode(app, Uri.parse("content://mms/part/" + pid), 600);
                if (bmp != null) { Util.BITMAPS.put(key, bmp); Util.MAIN.post(() -> iv.setImageBitmap(bmp)); }
            });
        }
        iv.setOnClickListener(v -> startActivity(new Intent(this, ImageViewerActivity.class).putExtra("uri", "content://mms/part/" + pid)));
        return iv;
    }

    private void call(String addr) {
        try { startActivity(new Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(addr)))); }
        catch (Exception e) { Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show(); }
    }

    private void openContact(String addr, long cid) {
        try {
            if (cid >= 0) {
                startActivity(new Intent(Intent.ACTION_VIEW, ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, cid)));
            } else {
                Intent i = new Intent(Intent.ACTION_INSERT_OR_EDIT);
                i.setType(ContactsContract.Contacts.CONTENT_ITEM_TYPE);
                i.putExtra(ContactsContract.Intents.Insert.PHONE, addr);
                startActivity(i);
            }
        } catch (Exception e) { Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show(); }
    }

    private void toggleBlock(final String addr, String name) {
        if (!Util.isDefault(this)) { Toast.makeText(this, R.string.need_default, Toast.LENGTH_LONG).show(); return; }
        final Context app = getApplicationContext();
        if (blocked) {
            Util.IO.execute(() -> { Util.unblock(app, addr); Util.MAIN.post(() -> { Toast.makeText(this, R.string.unblocked_done, Toast.LENGTH_SHORT).show(); load(); }); });
            return;
        }
        new AlertDialog.Builder(this).setTitle(getString(R.string.block_q, name)).setMessage(R.string.block_msg)
                .setPositiveButton(R.string.block, (d, w) -> Util.IO.execute(() -> {
                    final boolean ok = Util.block(app, addr);
                    Util.MAIN.post(() -> { Toast.makeText(this, ok ? R.string.blocked_done : R.string.need_default, Toast.LENGTH_SHORT).show(); load(); });
                })).setNegativeButton(R.string.cancel, null).show();
    }

    private void confirmDelete() {
        if (!Util.isDefault(this)) { Toast.makeText(this, R.string.need_default, Toast.LENGTH_LONG).show(); return; }
        new AlertDialog.Builder(this).setTitle(R.string.delete_conv_q).setMessage(R.string.delete_conv_msg)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    final Context app = getApplicationContext();
                    final long tid = threadId;
                    Util.IO.execute(() -> Repo.softDeleteThread(app, tid));
                    setResult(RESULT_OK, new Intent().putExtra("deleted", true));
                    finish();
                }).setNegativeButton(R.string.cancel, null).show();
    }
}
