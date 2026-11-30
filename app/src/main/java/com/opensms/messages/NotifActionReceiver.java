package com.opensms.messages;

import android.app.NotificationManager;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/** Notification actions: inline reply, mark as read, copy one-time code, retry MMS download. */
public class NotifActionReceiver extends BroadcastReceiver {
    public static final String ACTION_REPLY = "com.opensms.messages.REPLY";
    public static final String ACTION_MARK_READ = "com.opensms.messages.MARK_READ";
    public static final String ACTION_COPY_CODE = "com.opensms.messages.COPY_CODE";
    public static final String ACTION_RETRY_MMS = "com.opensms.messages.RETRY_MMS";
    public static final String KEY_REPLY = "reply";

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context c = context.getApplicationContext();
        final String action = intent.getAction();
        if (action == null) return;
        final long tid = intent.getLongExtra("thread_id", -1);
        switch (action) {
            case ACTION_REPLY: {
                Bundle r = RemoteInput.getResultsFromIntent(intent);
                CharSequence text = r == null ? null : r.getCharSequence(KEY_REPLY);
                if (text == null || text.toString().trim().isEmpty() || tid < 0) return;
                final String body = text.toString();
                if (!Util.isDefault(c)) { Toast.makeText(c, R.string.need_default, Toast.LENGTH_LONG).show(); return; }
                final PendingResult pr = goAsync();
                Util.RX.execute(() -> {
                    try {
                        List<String> rec = Repo.recipients(c, tid);
                        if (!rec.isEmpty()) {
                            String key = rec.size() == 1 ? Util.norm(rec.get(0)) : "t" + tid;
                            SmsSender.sendToConversation(c, rec, body, null, null, Util.preferredSim(c, key));
                        }
                        Repo.markRead(c, tid);
                        Notifier.cancel(c, tid);
                    } catch (Exception ignored) {
                    } finally { pr.finish(); }
                });
                break;
            }
            case ACTION_MARK_READ: {
                final PendingResult pr = goAsync();
                Util.RX.execute(() -> {
                    try { Repo.markRead(c, tid); Notifier.cancel(c, tid); } finally { pr.finish(); }
                });
                break;
            }
            case ACTION_COPY_CODE: {
                String code = intent.getStringExtra("code");
                if (code == null) return;
                try {
                    ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(ClipData.newPlainText("code", code));
                } catch (Exception ignored) { }
                final boolean del = Util.prefs(c).getBoolean("delete_codes", false);
                final String key = intent.getStringExtra("msg_key");
                Toast.makeText(c, del ? R.string.code_copied_deleted : R.string.code_copied, Toast.LENGTH_SHORT).show();
                final PendingResult pr = goAsync();
                Util.RX.execute(() -> {
                    try {
                        Repo.markRead(c, tid);
                        Notifier.cancel(c, tid);
                        if (del && key != null) deleteByKey(c, tid, key);
                    } finally { pr.finish(); }
                });
                break;
            }
            case ACTION_RETRY_MMS: {
                final String loc = intent.getStringExtra("loc"), tx = intent.getStringExtra("txid"), from = intent.getStringExtra("from");
                final int sub = intent.getIntExtra("sub", -1);
                ((NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE)).cancel(intent.getIntExtra("nid", 0));
                final PendingResult pr = goAsync();
                Util.RX.execute(() -> {
                    try { SmsSender.downloadMms(c, loc, tx, sub, from); } finally { pr.finish(); }
                });
                break;
            }
        }
    }

    /** Moves one message (by key "s123"/"m45") to Recently Deleted. */
    static void deleteByKey(Context c, long tid, String key) {
        Repo.Page p = Repo.loadMessages(c, tid, Long.MAX_VALUE, 60, 0, false);
        List<Repo.Msg> l = new ArrayList<>();
        for (Repo.Msg m : p.msgs) if (key.equals(m.key)) l.add(m);
        if (!l.isEmpty()) Repo.softDelete(c, l, Repo.recipients(c, tid));
    }
}
