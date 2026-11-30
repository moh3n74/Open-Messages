package com.opensms.messages;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/** Reads and writes MMS rows in the system Telephony provider (content://mms). Call off the main thread. */
public final class MmsStore {
    private MmsStore() {}

    public static final int ADDR_FROM = 137, ADDR_TO = 151, ADDR_CC = 130;
    public static final int MT_SEND_REQ = 128, MT_NOTIFICATION_IND = 130, MT_RETRIEVE_CONF = 132;

    /** Strings stored in mms text columns (subject) are ISO-8859-1-wrapped UTF-8 bytes, like AOSP PduPersister. */
    static String toIso(String s) {
        return s == null ? null : new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    static String fromIso(String s, int charset) {
        if (s == null) return null;
        if (charset == 0) return s;
        try { return Pdu.decode(s.getBytes(StandardCharsets.ISO_8859_1), charset); } catch (Exception e) { return s; }
    }

    /** Thread recipients for an MMS: sender + all To/Cc, minus our own numbers. */
    public static Set<String> threadRecipients(Context c, String from, List<String> to, List<String> cc) {
        Set<String> own = Util.ownNumbers(c);
        LinkedHashSet<String> r = new LinkedHashSet<>();
        if (from != null) r.add(from);
        List<String> others = new ArrayList<>();
        if (to != null) others.addAll(to);
        if (cc != null) others.addAll(cc);
        boolean single = others.size() <= 1; // only us
        if (!single) {
            Set<String> seen = new java.util.HashSet<>();
            if (from != null) seen.add(Util.norm(from));
            for (String a : others) {
                String n = Util.norm(a);
                if (own.contains(n) || seen.contains(n)) continue;
                seen.add(n);
                r.add(a);
            }
        }
        return r;
    }

    /**
     * Inserts an MMS with its parts and addresses. box = Telephony.Mms.MESSAGE_BOX_*.
     * For incoming, from = sender; for outgoing, from = null and to = recipients.
     */
    public static Uri insert(Context c, int box, String from, List<String> to, List<String> cc, String subject,
                             List<Pdu.Part> parts, long dateMs, int subId, boolean read,
                             String trId, String mId, String contentLocation) {
        ContentResolver cr = c.getContentResolver();
        Set<String> recips;
        if (box == Telephony.Mms.MESSAGE_BOX_INBOX) recips = threadRecipients(c, from, to, cc);
        else recips = new LinkedHashSet<>(to);
        if (recips.isEmpty()) recips.add(from != null ? from : "unknown");
        long tid;
        try { tid = Telephony.Threads.getOrCreateThreadId(c, recips); } catch (Exception e) { tid = -1; }

        boolean hasMedia = false;
        int size = 0;
        for (Pdu.Part p : parts) { if (!p.isText() && !p.isSmil()) hasMedia = true; if (p.data != null) size += p.data.length; }

        ContentValues v = new ContentValues();
        if (tid >= 0) v.put(Telephony.Mms.THREAD_ID, tid);
        v.put(Telephony.Mms.DATE, dateMs / 1000);
        v.put(Telephony.Mms.DATE_SENT, dateMs / 1000);
        v.put(Telephony.Mms.MESSAGE_BOX, box);
        v.put(Telephony.Mms.READ, read ? 1 : 0);
        v.put(Telephony.Mms.SEEN, read ? 1 : 0);
        v.put(Telephony.Mms.MESSAGE_TYPE, box == Telephony.Mms.MESSAGE_BOX_INBOX ? MT_RETRIEVE_CONF : MT_SEND_REQ);
        v.put(Telephony.Mms.MMS_VERSION, 0x12);
        v.put(Telephony.Mms.CONTENT_TYPE, "application/vnd.wap.multipart.related");
        v.put(Telephony.Mms.MESSAGE_CLASS, "personal");
        v.put(Telephony.Mms.PRIORITY, 129);
        v.put(Telephony.Mms.READ_REPORT, 129);
        v.put(Telephony.Mms.DELIVERY_REPORT, 129);
        v.put(Telephony.Mms.MESSAGE_SIZE, size);
        v.put(Telephony.Mms.TEXT_ONLY, hasMedia ? 0 : 1);
        if (subject != null && !subject.isEmpty()) {
            v.put(Telephony.Mms.SUBJECT, toIso(subject));
            v.put(Telephony.Mms.SUBJECT_CHARSET, 106);
        }
        if (trId != null) v.put(Telephony.Mms.TRANSACTION_ID, trId);
        if (mId != null) v.put(Telephony.Mms.MESSAGE_ID, mId);
        if (contentLocation != null) v.put(Telephony.Mms.CONTENT_LOCATION, contentLocation);
        if (subId >= 0) v.put(Telephony.Mms.SUBSCRIPTION_ID, subId);
        Uri uri;
        try { uri = cr.insert(Telephony.Mms.CONTENT_URI, v); } catch (Exception e) { return null; }
        if (uri == null) return null;
        long id = ContentUris.parseId(uri);

        Uri addrUri = Uri.parse("content://mms/" + id + "/addr");
        try {
            ContentValues a = new ContentValues();
            a.put(Telephony.Mms.Addr.ADDRESS, box == Telephony.Mms.MESSAGE_BOX_INBOX && from != null ? from : "insert-address-token");
            a.put(Telephony.Mms.Addr.TYPE, ADDR_FROM);
            a.put(Telephony.Mms.Addr.CHARSET, 106);
            cr.insert(addrUri, a);
            if (to != null) for (String t : to) {
                ContentValues x = new ContentValues();
                x.put(Telephony.Mms.Addr.ADDRESS, t);
                x.put(Telephony.Mms.Addr.TYPE, ADDR_TO);
                x.put(Telephony.Mms.Addr.CHARSET, 106);
                cr.insert(addrUri, x);
            }
            if (cc != null) for (String t : cc) {
                ContentValues x = new ContentValues();
                x.put(Telephony.Mms.Addr.ADDRESS, t);
                x.put(Telephony.Mms.Addr.TYPE, ADDR_CC);
                x.put(Telephony.Mms.Addr.CHARSET, 106);
                cr.insert(addrUri, x);
            }
        } catch (Exception ignored) { }

        Uri partsUri = Uri.parse("content://mms/" + id + "/part");
        int seq = 0;
        for (Pdu.Part p : parts) {
            try {
                ContentValues pv = new ContentValues();
                String ct = p.contentType == null ? "application/octet-stream" : p.contentType;
                pv.put(Telephony.Mms.Part.CONTENT_TYPE, ct);
                pv.put(Telephony.Mms.Part.SEQ, p.isSmil() ? -1 : seq++);
                if (p.contentId != null) pv.put(Telephony.Mms.Part.CONTENT_ID, p.contentId.startsWith("<") ? p.contentId : "<" + p.contentId + ">");
                if (p.contentLocation != null) pv.put(Telephony.Mms.Part.CONTENT_LOCATION, p.contentLocation);
                if (p.name != null) pv.put(Telephony.Mms.Part.NAME, p.name);
                if (p.isText() || p.isSmil()) {
                    pv.put(Telephony.Mms.Part.CHARSET, 106);
                    pv.put(Telephony.Mms.Part.TEXT, p.text());
                    cr.insert(partsUri, pv);
                } else {
                    Uri pu = cr.insert(partsUri, pv);
                    if (pu != null && p.data != null) {
                        try (OutputStream os = cr.openOutputStream(pu)) { if (os != null) os.write(p.data); }
                    }
                }
            } catch (Exception ignored) { }
        }
        return uri;
    }

    /** Inserts a downloaded m-retrieve-conf. */
    public static Uri insertIncoming(Context c, Pdu.Message m, int subId, String fallbackFrom) {
        String from = m.from != null ? m.from : fallbackFrom;
        long date = m.date > 0 ? m.date * 1000 : System.currentTimeMillis();
        // Use receive time like the SMS provider does (date_sent keeps the original).
        long now = System.currentTimeMillis();
        List<Pdu.Part> parts = new ArrayList<>();
        for (Pdu.Part p : m.parts) if (p.data != null) parts.add(p);
        Uri u = insert(c, Telephony.Mms.MESSAGE_BOX_INBOX, from, m.to, m.cc, m.subject, parts, now, subId, false,
                m.txId, m.messageId, m.contentLocation);
        if (u != null && m.date > 0) {
            try {
                ContentValues v = new ContentValues();
                v.put(Telephony.Mms.DATE_SENT, date / 1000);
                c.getContentResolver().update(u, v, null, null);
            } catch (Exception ignored) { }
        }
        return u;
    }

    /** Parts of a stored MMS (text and binary data), for resending, forwarding or Recently Deleted. */
    public static List<Pdu.Part> readParts(Context c, long mmsId) {
        List<Pdu.Part> r = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        try (Cursor cur = cr.query(Uri.parse("content://mms/part"),
                new String[]{"_id", "ct", "text", "cid", "cl", "name", "_data"}, "mid=?",
                new String[]{String.valueOf(mmsId)}, "seq ASC")) {
            if (cur != null) while (cur.moveToNext()) {
                Pdu.Part p = new Pdu.Part();
                p.contentType = cur.getString(1);
                p.contentId = strip(cur.getString(3));
                p.contentLocation = cur.getString(4);
                p.name = cur.getString(5);
                long pid = cur.getLong(0);
                if (p.isText() || p.isSmil()) {
                    String t = cur.getString(2);
                    if (t == null && cur.getString(6) != null) {
                        byte[] d = ImageUtil.readUri(c, Uri.parse("content://mms/part/" + pid));
                        t = d == null ? "" : new String(d, StandardCharsets.UTF_8);
                    }
                    p.data = (t == null ? "" : t).getBytes(StandardCharsets.UTF_8);
                    p.charset = 106;
                } else {
                    p.data = ImageUtil.readUri(c, Uri.parse("content://mms/part/" + pid));
                }
                if (p.data != null) r.add(p);
            }
        } catch (Exception ignored) { }
        return r;
    }

    private static String strip(String cid) {
        if (cid == null) return null;
        if (cid.startsWith("<") && cid.endsWith(">") && cid.length() > 2) return cid.substring(1, cid.length() - 1);
        return cid;
    }

    /** Addresses of one MMS: type 137 (from) and 151/130 (to/cc). */
    public static List<String> addresses(Context c, long mmsId, int type) {
        List<String> r = new ArrayList<>();
        try (Cursor cur = c.getContentResolver().query(Uri.parse("content://mms/" + mmsId + "/addr"),
                new String[]{"address", "type"}, "type=?", new String[]{String.valueOf(type)}, null)) {
            if (cur != null) while (cur.moveToNext()) {
                String a = cur.getString(0);
                if (a != null && !"insert-address-token".equalsIgnoreCase(a)) r.add(a);
            }
        } catch (Exception ignored) { }
        return r;
    }

    public static void setBox(Context c, Uri u, int box) {
        try {
            ContentValues v = new ContentValues();
            v.put(Telephony.Mms.MESSAGE_BOX, box);
            c.getContentResolver().update(u, v, null, null);
        } catch (Exception ignored) { }
    }
}
