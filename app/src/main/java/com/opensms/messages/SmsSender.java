package com.opensms.messages;

import android.app.PendingIntent;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Telephony;
import android.telephony.SmsManager;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * Sending SMS/MMS as the default SMS app: write to outbox, send with sent/delivery PendingIntents,
 * {@link SentReceiver} then updates the row to sent / failed / delivered. Call off the main thread.
 */
public final class SmsSender {
    private SmsSender() {}

    public static final String ACTION_SMS_SENT = "com.opensms.messages.SMS_SENT";
    public static final String ACTION_SMS_DELIVERED = "com.opensms.messages.SMS_DELIVERED";
    public static final String ACTION_MMS_SENT = "com.opensms.messages.MMS_SENT";
    public static final String ACTION_MMS_DOWNLOADED = "com.opensms.messages.MMS_DOWNLOADED";
    public static final String ACTION_IGNORE = "com.opensms.messages.IGNORE";

    /** Result extras (error code, delivery PDU) are filled in by the system, so the intent must be mutable on 31+. */
    static int mutableFlags() {
        return PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
    }

    private static PendingIntent resultIntent(Context c, String action, Uri data, int req, Intent extras) {
        Intent i = new Intent(action);
        i.setClass(c, SentReceiver.class);
        i.setData(data);
        if (extras != null) i.putExtras(extras);
        return PendingIntent.getBroadcast(c, req, i, mutableFlags());
    }

    // ------------------------------------------------------------------------------- SMS

    /** Inserts into the outbox and sends. Returns the provider URI (or null). */
    public static Uri sendSms(Context c, String address, String body, int subId) {
        subId = Util.resolveSub(c, subId);
        Uri uri = null;
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.ADDRESS, address);
            v.put(Telephony.Sms.BODY, body);
            v.put(Telephony.Sms.DATE, System.currentTimeMillis());
            v.put(Telephony.Sms.READ, 1);
            v.put(Telephony.Sms.SEEN, 1);
            v.put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE);
            if (subId >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, subId);
            try { v.put(Telephony.Sms.THREAD_ID, Telephony.Threads.getOrCreateThreadId(c, address)); } catch (Exception ignored) { }
            uri = c.getContentResolver().insert(Telephony.Sms.Outbox.CONTENT_URI, v);
        } catch (Exception ignored) { }
        dispatchSms(c, uri, address, body, subId);
        return uri;
    }

    /** Re-sends a failed SMS in place. */
    public static void retrySms(Context c, Uri uri, String address, String body, int subId) {
        subId = Util.resolveSub(c, subId);
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_OUTBOX);
            v.put(Telephony.Sms.STATUS, Telephony.Sms.STATUS_NONE);
            v.put(Telephony.Sms.DATE, System.currentTimeMillis());
            c.getContentResolver().update(uri, v, null, null);
        } catch (Exception ignored) { }
        dispatchSms(c, uri, address, body, subId);
    }

    private static void dispatchSms(Context c, Uri uri, String address, String body, int subId) {
        Uri data = uri != null ? uri : Uri.parse("openmessages://sms/" + System.nanoTime());
        try {
            SmsManager sm = Util.smsManager(c, subId);
            ArrayList<String> parts = sm.divideMessage(body);
            if (parts == null || parts.isEmpty()) { parts = new ArrayList<>(); parts.add(body); }
            int n = parts.size();
            boolean dr = Util.prefs(c).getBoolean("delivery_reports", true);
            ArrayList<PendingIntent> sent = new ArrayList<>(), del = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                Intent ex = new Intent();
                ex.putExtra("part", i);
                ex.putExtra("parts", n);
                ex.putExtra("address", address);
                sent.add(resultIntent(c, ACTION_SMS_SENT, data, i, ex));
                del.add(dr && i == n - 1 ? resultIntent(c, ACTION_SMS_DELIVERED, data, 100 + i, ex) : null);
            }
            if (n > 1) sm.sendMultipartTextMessage(address, null, parts, sent, dr ? del : null);
            else sm.sendTextMessage(address, null, parts.get(0), sent.get(0), dr ? del.get(0) : null);
        } catch (Exception e) {
            markSmsFailed(c, uri, -1);
            Notifier.sendFailed(c, address);
        }
    }

    static void markSmsFailed(Context c, Uri uri, int error) {
        if (uri == null || !"content".equals(uri.getScheme())) return;
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_FAILED);
            v.put(Telephony.Sms.ERROR_CODE, error);
            v.put(Telephony.Sms.READ, 1);
            c.getContentResolver().update(uri, v, null, null);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------------------- MMS

    /** Sends a picture and/or group MMS. jpeg may be null (text-only group message). */
    public static Uri sendMms(Context c, List<String> recipients, String text, String subject, byte[] jpeg, int subId) {
        subId = Util.resolveSub(c, subId);
        List<Pdu.Part> parts = Pdu.buildParts(text, jpeg);
        Uri uri = MmsStore.insert(c, Telephony.Mms.MESSAGE_BOX_OUTBOX, null, recipients, null, subject, parts,
                System.currentTimeMillis(), subId, true, null, null, null);
        dispatchMms(c, uri, recipients, subject, parts, subId);
        return uri;
    }

    public static void retryMms(Context c, Uri uri, int subId) {
        long id = ContentUris.parseId(uri);
        List<Pdu.Part> parts = MmsStore.readParts(c, id);
        List<String> to = MmsStore.addresses(c, id, MmsStore.ADDR_TO);
        if (to.isEmpty() || parts.isEmpty()) return;
        MmsStore.setBox(c, uri, Telephony.Mms.MESSAGE_BOX_OUTBOX);
        dispatchMms(c, uri, to, null, parts, Util.resolveSub(c, subId));
    }

    private static void dispatchMms(Context c, Uri uri, List<String> recipients, String subject, List<Pdu.Part> parts, int subId) {
        try {
            byte[] pdu = Pdu.encodeSendReq(new ArrayList<>(new LinkedHashSet<>(recipients)), subject, parts);
            File f = new File(MmsFileProvider.dir(c, "mms"), "send_" + System.nanoTime() + ".pdu");
            try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(pdu); }
            Uri content = MmsFileProvider.uriFor(f);
            MmsFileProvider.grantToSystem(c, content, false);
            Intent ex = new Intent();
            ex.putExtra("file", f.getPath());
            ex.putExtra("address", Util.joinAddrs(recipients));
            Uri data = uri != null ? uri : Uri.parse("openmessages://mms/" + System.nanoTime());
            PendingIntent pi = resultIntent(c, ACTION_MMS_SENT, data, 0, ex);
            Util.smsManager(c, subId).sendMultimediaMessage(c, content, null, null, pi);
        } catch (Exception e) {
            if (uri != null) MmsStore.setBox(c, uri, Telephony.Mms.MESSAGE_BOX_FAILED);
            Notifier.sendFailed(c, Util.joinAddrs(recipients));
        }
    }

    /** Starts downloading an MMS announced by a WAP push m-notification-ind. */
    public static void downloadMms(Context c, String location, String txId, int subId, String from) {
        downloadMms(c, location, txId, subId, from, -1);
    }

    public static void downloadMms(Context c, String location, String txId, int subId, String from, long placeholderId) {
        try {
            File f = new File(MmsFileProvider.dir(c, "mms"), "dl_" + System.nanoTime() + ".pdu");
            if (!f.exists()) f.createNewFile();
            Uri content = MmsFileProvider.uriFor(f);
            MmsFileProvider.grantToSystem(c, content, true);
            Intent ex = new Intent();
            ex.putExtra("file", f.getPath());
            ex.putExtra("loc", location);
            ex.putExtra("txid", txId);
            ex.putExtra("sub", subId);
            ex.putExtra("from", from);
            ex.putExtra("placeholder", placeholderId);
            PendingIntent pi = resultIntent(c, ACTION_MMS_DOWNLOADED, Uri.parse("openmessages://dl/" + System.nanoTime()), 0, ex);
            Util.smsManager(c, Util.resolveSub(c, subId)).downloadMultimediaMessage(c, location, content, null, pi);
        } catch (Exception e) {
            Notifier.mmsDownloadFailed(c, location, txId, subId, from);
        }
    }

    /** Acknowledges a retrieved MMS to the carrier MMSC (m-notifyresp-ind). Best effort. */
    public static void acknowledge(Context c, String txId, int subId) {
        if (txId == null) return;
        try {
            File f = new File(MmsFileProvider.dir(c, "mms"), "ack_" + System.nanoTime() + ".pdu");
            try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(Pdu.encodeNotifyResp(txId)); }
            Uri content = MmsFileProvider.uriFor(f);
            MmsFileProvider.grantToSystem(c, content, false);
            Intent ex = new Intent();
            ex.putExtra("file", f.getPath());
            PendingIntent pi = resultIntent(c, ACTION_IGNORE, Uri.parse("openmessages://ack/" + System.nanoTime()), 0, ex);
            Util.smsManager(c, Util.resolveSub(c, subId)).sendMultimediaMessage(c, content, null, null, pi);
        } catch (Exception ignored) { }
    }

    // ------------------------------------------------------------------------------- high level

    /**
     * Sends to a conversation: single recipient → SMS (or MMS with picture/subject);
     * several recipients → group MMS (or individual SMS if group messaging is off). Returns the first URI.
     */
    public static Uri sendToConversation(Context c, List<String> recipients, String text, String subject, byte[] jpeg, int subId) {
        boolean group = recipients.size() > 1;
        boolean groupMms = Util.prefs(c).getBoolean("group_mms", true);
        boolean mms = jpeg != null || (subject != null && !subject.isEmpty()) || (group && groupMms);
        if (mms) return sendMms(c, recipients, text, subject, jpeg, subId);
        Uri first = null;
        for (String a : recipients) {
            Uri u = sendSms(c, a, text, subId);
            if (first == null) first = u;
        }
        return first;
    }

    public static String keyOf(Uri u) {
        if (u == null) return null;
        String s = u.toString();
        try {
            if (s.startsWith("content://sms")) return "s" + ContentUris.parseId(u);
            if (s.startsWith("content://mms")) return "m" + ContentUris.parseId(u);
        } catch (Exception ignored) { }
        return null;
    }
}
