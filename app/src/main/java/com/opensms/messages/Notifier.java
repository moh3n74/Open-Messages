package com.opensms.messages;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Person;
import android.app.RemoteInput;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Icon;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Message notifications: MessagingStyle, inline reply, mark as read, copy one-time code. */
public final class Notifier {
    private Notifier() {}

    public static final String CH_MESSAGES = "messages2";
    public static final String CH_STATUS = "status";

    public static void ensureChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = c.getSystemService(NotificationManager.class);
        if (nm == null) return;
        if (nm.getNotificationChannel(CH_MESSAGES) == null) {
            NotificationChannel ch = new NotificationChannel(CH_MESSAGES, c.getString(R.string.notif_channel), NotificationManager.IMPORTANCE_HIGH);
            ch.enableVibration(true);
            ch.setShowBadge(true);
            nm.createNotificationChannel(ch);
        }
        if (nm.getNotificationChannel(CH_STATUS) == null) {
            NotificationChannel ch = new NotificationChannel(CH_STATUS, c.getString(R.string.notif_channel_status), NotificationManager.IMPORTANCE_DEFAULT);
            nm.createNotificationChannel(ch);
        }
        try { nm.deleteNotificationChannel("messages"); } catch (Exception ignored) { } // v1 channel
    }

    private static Notification.Builder builder(Context c, String channel) {
        ensureChannels(c);
        return Build.VERSION.SDK_INT >= 26 ? new Notification.Builder(c, channel) : new Notification.Builder(c);
    }

    private static NotificationManager nm(Context c) { return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE); }

    public static void cancel(Context c, long threadId) {
        try { nm(c).cancel((int) threadId); } catch (Exception ignored) { }
    }

    static PendingIntent openThread(Context c, long threadId, String address) {
        Intent main = new Intent(c, MainActivity.class);
        Intent chat = new Intent(c, ChatActivity.class);
        chat.putExtra("thread_id", threadId);
        if (address != null) chat.putExtra("address", address);
        chat.setData(Uri.parse("openmessages://thread/" + threadId)); // unique per thread
        return PendingIntent.getActivities(c, (int) threadId, new Intent[]{main, chat},
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    /** Decides whether a thread should alert (muted, junk, unknown-sender filter). */
    private static boolean shouldAlert(Context c, long threadId, String address) {
        if (threadId >= 0 && threadId == ChatActivity.visibleThread) return false;
        if (threadId >= 0 && AppDb.get(c).isMuted(threadId)) return false;
        if (address != null && Util.isSpam(c, address, Util.spamSet(c))) return false;
        if (Util.prefs(c).getBoolean("filter_unknown", false) && address != null && !Util.isKnown(c, address)) return false;
        return true;
    }

    public static void onIncomingSms(Context c, long threadId, String address) {
        if (!shouldAlert(c, threadId, address)) return;
        post(c, threadId, address);
    }

    public static void onIncomingMms(Context c, Uri uri, Pdu.Message m, String fallbackFrom) {
        long tid = -1;
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{"thread_id"}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) tid = cur.getLong(0);
        } catch (Exception ignored) { }
        String from = m.from != null ? m.from : fallbackFrom;
        if (!shouldAlert(c, tid, from)) return;
        post(c, tid, from);
    }

    static final class Line { long date; String text; String sender; }

    /** Builds the notification for a thread from its unread incoming messages. */
    public static void post(Context c, long threadId, String fallbackAddress) {
        List<String> rec = Repo.recipients(c, threadId);
        boolean group = rec.size() > 1;
        String address = !rec.isEmpty() ? rec.get(0) : fallbackAddress;
        List<Line> lines = unreadLines(c, threadId, group);
        if (lines.isEmpty()) return;
        Line last = lines.get(lines.size() - 1);
        String title = group ? Util.groupName(c, rec) : Util.contactName(c, address);
        String code = Util.findCode(last.text);

        Notification.Builder b = builder(c, CH_MESSAGES)
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(Ui.accent(c))
                .setContentTitle(title)
                .setContentText(last.text)
                .setWhen(last.date)
                .setShowWhen(true)
                .setContentIntent(openThread(c, threadId, address))
                .setAutoCancel(true)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setPriority(Notification.PRIORITY_HIGH)
                .setDefaults(Notification.DEFAULT_ALL)
                .setNumber(lines.size());

        Bitmap avatar = group ? null : avatarBitmap(c, address, title);
        if (Build.VERSION.SDK_INT >= 28) {
            Person me = new Person.Builder().setName(c.getString(R.string.me)).build();
            Notification.MessagingStyle st = new Notification.MessagingStyle(me);
            if (group) { st.setGroupConversation(true); st.setConversationTitle(title); }
            for (Line l : lines) {
                String sAddr = l.sender != null ? l.sender : address;
                Person.Builder pb = new Person.Builder().setName(group ? Util.contactName(c, sAddr) : title).setKey(Util.norm(sAddr));
                Bitmap av = group ? avatarBitmap(c, sAddr, Util.contactName(c, sAddr)) : avatar;
                if (av != null) pb.setIcon(Icon.createWithBitmap(av));
                st.addMessage(new Notification.MessagingStyle.Message(l.text, l.date, pb.build()));
            }
            b.setStyle(st);
        } else if (Build.VERSION.SDK_INT >= 24) {
            @SuppressWarnings("deprecation")
            Notification.MessagingStyle st = new Notification.MessagingStyle(c.getString(R.string.me));
            if (group) st.setConversationTitle(title);
            for (Line l : lines) {
                @SuppressWarnings("deprecation")
                Notification.MessagingStyle.Message msg = new Notification.MessagingStyle.Message(l.text, l.date,
                        group ? Util.contactName(c, l.sender != null ? l.sender : address) : title);
                st.addMessage(msg);
            }
            b.setStyle(st);
            if (avatar != null) b.setLargeIcon(avatar);
        } else {
            b.setStyle(new Notification.BigTextStyle().bigText(last.text));
            if (avatar != null) b.setLargeIcon(avatar);
        }

        // Inline reply
        if (Build.VERSION.SDK_INT >= 24) {
            Intent ri = new Intent(NotifActionReceiver.ACTION_REPLY).setClass(c, NotifActionReceiver.class)
                    .setData(Uri.parse("openmessages://reply/" + threadId)).putExtra("thread_id", threadId);
            PendingIntent rpi = PendingIntent.getBroadcast(c, (int) threadId, ri, SmsSender.mutableFlags());
            RemoteInput input = new RemoteInput.Builder(NotifActionReceiver.KEY_REPLY).setLabel(c.getString(R.string.reply)).build();
            Notification.Action.Builder ab = new Notification.Action.Builder(
                    Icon.createWithResource(c, R.drawable.ic_notif), c.getString(R.string.reply), rpi)
                    .addRemoteInput(input).setAllowGeneratedReplies(true);
            if (Build.VERSION.SDK_INT >= 28) ab.setSemanticAction(Notification.Action.SEMANTIC_ACTION_REPLY);
            b.addAction(ab.build());
        }
        // Copy code
        if (code != null) {
            Intent ci = new Intent(NotifActionReceiver.ACTION_COPY_CODE).setClass(c, NotifActionReceiver.class)
                    .setData(Uri.parse("openmessages://code/" + threadId)).putExtra("thread_id", threadId)
                    .putExtra("code", code).putExtra("msg_key", lastKey);
            PendingIntent cpi = PendingIntent.getBroadcast(c, (int) threadId, ci,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            b.addAction(new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_notif),
                    c.getString(R.string.copy_code, code), cpi).build());
        }
        // Mark as read
        Intent mi = new Intent(NotifActionReceiver.ACTION_MARK_READ).setClass(c, NotifActionReceiver.class)
                .setData(Uri.parse("openmessages://read/" + threadId)).putExtra("thread_id", threadId);
        PendingIntent mpi = PendingIntent.getBroadcast(c, (int) threadId, mi,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Action.Builder mb = new Notification.Action.Builder(Icon.createWithResource(c, R.drawable.ic_notif),
                c.getString(R.string.mark_as_read), mpi);
        if (Build.VERSION.SDK_INT >= 28) mb.setSemanticAction(Notification.Action.SEMANTIC_ACTION_MARK_AS_READ);
        b.addAction(mb.build());

        try { nm(c).notify((int) threadId, b.build()); } catch (Exception ignored) { }
    }

    private static String lastKey;

    private static List<Line> unreadLines(Context c, long tid, boolean group) {
        List<Line> l = new ArrayList<>();
        String[] a = {String.valueOf(tid)};
        long lastDate = 0;
        lastKey = null;
        try (Cursor cur = c.getContentResolver().query(Telephony.Sms.CONTENT_URI, new String[]{"_id", "body", "date", "address"},
                "thread_id=? AND type=1 AND read=0", a, "date DESC")) {
            int n = 0;
            if (cur != null) while (cur.moveToNext() && n++ < 8) {
                Line x = new Line(); x.text = cur.getString(1) == null ? "" : cur.getString(1); x.date = cur.getLong(2); x.sender = cur.getString(3);
                l.add(x);
                if (x.date > lastDate) { lastDate = x.date; lastKey = "s" + cur.getLong(0); }
            }
        } catch (Exception ignored) { }
        try (Cursor cur = c.getContentResolver().query(Telephony.Mms.CONTENT_URI, new String[]{"_id", "date"},
                "thread_id=? AND msg_box=1 AND read=0", a, "date DESC")) {
            int n = 0;
            if (cur != null) while (cur.moveToNext() && n++ < 4) {
                long id = cur.getLong(0);
                Line x = new Line();
                x.date = cur.getLong(1) * 1000;
                StringBuilder t = new StringBuilder();
                boolean img = false;
                for (Pdu.Part p : partsLight(c, id)) {
                    if (p.isText()) { if (t.length() > 0) t.append('\n'); t.append(p.text()); }
                    else if (p.isImage()) img = true;
                }
                String text = t.toString();
                if (img) text = "\uD83D\uDCF7 " + c.getString(R.string.photo) + (text.isEmpty() ? "" : "\n" + text);
                x.text = text;
                if (group) { List<String> f = MmsStore.addresses(c, id, MmsStore.ADDR_FROM); if (!f.isEmpty()) x.sender = f.get(0); }
                l.add(x);
                if (x.date > lastDate) { lastDate = x.date; lastKey = "m" + id; }
            }
        } catch (Exception ignored) { }
        Collections.sort(l, (x, y) -> Long.compare(x.date, y.date));
        return l;
    }

    /** Text of text parts, image parts flagged (no image bytes read). */
    private static List<Pdu.Part> partsLight(Context c, long mid) {
        List<Pdu.Part> r = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(Uri.parse("content://mms/part"), new String[]{"ct", "text"},
                "mid=?", new String[]{String.valueOf(mid)}, null)) {
            if (cur != null) while (cur.moveToNext()) {
                Pdu.Part p = new Pdu.Part();
                p.contentType = cur.getString(0);
                String t = cur.getString(1);
                p.data = t == null ? new byte[0] : t.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                p.charset = 106;
                r.add(p);
            }
        } catch (Exception ignored) { }
        return r;
    }

    public static Bitmap avatarBitmap(Context c, String address, String name) {
        int size = Ui.dp(c, 64);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        Bitmap photo = Util.contactPhoto(c, address);
        if (photo != null) {
            BitmapShader sh = new BitmapShader(photo, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            float s = size / (float) Math.min(photo.getWidth(), photo.getHeight());
            Matrix m = new Matrix();
            m.setScale(s, s);
            m.postTranslate((size - photo.getWidth() * s) / 2f, (size - photo.getHeight() * s) / 2f);
            sh.setLocalMatrix(m);
            p.setShader(sh);
            cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
            return out;
        }
        p.setShader(new LinearGradient(0, 0, 0, size, Color.parseColor("#A5ABB8"), Color.parseColor("#858994"), Shader.TileMode.CLAMP));
        cv.drawCircle(size / 2f, size / 2f, size / 2f, p);
        String ini = Util.initials(name);
        Paint t = new Paint(Paint.ANTI_ALIAS_FLAG);
        t.setColor(Color.WHITE);
        if (!ini.isEmpty()) {
            t.setTextSize(size * 0.4f);
            t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            t.setTextAlign(Paint.Align.CENTER);
            Paint.FontMetrics fm = t.getFontMetrics();
            cv.drawText(ini, size / 2f, size / 2f - (fm.ascent + fm.descent) / 2f, t);
        } else {
            cv.drawCircle(size / 2f, size * 0.39f, size * 0.17f, t);
            cv.drawOval(new android.graphics.RectF(size * 0.2f, size * 0.62f, size * 0.8f, size * 1.1f), t);
        }
        return out;
    }

    public static void sendFailed(Context c, String address) {
        String who = address == null ? "" : (address.contains(",") ? address : Util.contactName(c, address));
        long tid = -1;
        try { if (address != null && !address.contains(",")) tid = Telephony.Threads.getOrCreateThreadId(c, address); } catch (Exception ignored) { }
        Notification.Builder b = builder(c, CH_STATUS)
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(Ui.red(c))
                .setContentTitle(c.getString(R.string.failed_title))
                .setContentText(c.getString(R.string.failed_text, who))
                .setAutoCancel(true);
        if (tid >= 0) b.setContentIntent(openThread(c, tid, address));
        else b.setContentIntent(PendingIntent.getActivity(c, 0, new Intent(c, MainActivity.class), PendingIntent.FLAG_IMMUTABLE));
        try { nm(c).notify(0x51000 + (address == null ? 0 : (address.hashCode() & 0xFFF)), b.build()); } catch (Exception ignored) { }
    }

    public static void mmsDownloadFailed(Context c, String loc, String tx, int sub, String from) {
        if (loc == null) return;
        int id = 0x52000 + (loc.hashCode() & 0xFFF);
        Intent i = new Intent(NotifActionReceiver.ACTION_RETRY_MMS).setClass(c, NotifActionReceiver.class)
                .setData(Uri.parse("openmessages://mmsretry/" + id))
                .putExtra("loc", loc).putExtra("txid", tx).putExtra("sub", sub).putExtra("from", from).putExtra("nid", id);
        PendingIntent pi = PendingIntent.getBroadcast(c, id, i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder b = builder(c, CH_STATUS)
                .setSmallIcon(R.drawable.ic_notif)
                .setColor(Ui.orange(c))
                .setContentTitle(from != null ? Util.contactName(c, from) : c.getString(R.string.app_name))
                .setContentText(c.getString(R.string.mms_dl_failed))
                .setStyle(new Notification.BigTextStyle().bigText(c.getString(R.string.mms_dl_failed)))
                .setContentIntent(pi)
                .setAutoCancel(true);
        try { nm(c).notify(id, b.build()); } catch (Exception ignored) { }
    }
}
