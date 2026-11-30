package com.opensms.messages;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Data access for conversations and messages (SMS + MMS merged). Every method must run off the main thread. */
public final class Repo {
    private Repo() {}

    public static final Uri THREADS = Uri.parse("content://mms-sms/conversations?simple=true");
    public static final Uri CANONICAL = Uri.parse("content://mms-sms/canonical-addresses");
    public static final Uri MMS_PART = Uri.parse("content://mms/part");

    public static final int ST_NONE = 0, ST_SENDING = 1, ST_SENT = 2, ST_DELIVERED = 3, ST_FAILED = 4, ST_DELIVERY_FAILED = 5;

    public static final class Conv {
        public long id;
        public List<String> addrs = new ArrayList<>();
        public String name = "", snippet = "", draft;
        public long date, pinOrder;
        public boolean unread, pinned, muted, junk, known, hasAttachment;
    }

    public static final class Reaction {
        public final String emoji; public final boolean mine;
        Reaction(String e, boolean m) { emoji = e; mine = m; }
    }

    public static final class Msg {
        public String key;
        public long id, date;
        public boolean mms, out, hidden, notDownloaded, unread;
        public String body = "", subject, sender, quote, code;
        public int box, status = ST_NONE, subId = -1, rawStatus = -1;
        public final List<Long> images = new ArrayList<>();
        public final List<Reaction> reactions = new ArrayList<>();
        Tapback.Parsed tap;
        boolean tapParsed;

        public Uri uri() { return Uri.parse((mms ? "content://mms/" : "content://sms/") + id); }
    }

    public static final class Page { public List<Msg> msgs = new ArrayList<>(); public boolean hasMore; }

    public static final class Hit { public long threadId, date; public String body; public boolean out; }

    // ================================================================== helpers

    private static Cursor query(ContentResolver cr, Uri u, String[] proj, String sel, String[] args, String sort) {
        try { return cr.query(u, proj, sel, args, sort); } catch (Exception e) { return null; }
    }

    /** Tries "sort LIMIT n" and falls back to an unlimited cursor (caller stops after n rows). */
    private static Cursor queryLimited(ContentResolver cr, Uri u, String[] proj, String sel, String[] args, String sort, int limit) {
        try {
            Cursor c = cr.query(u, proj, sel, args, sort + " LIMIT " + limit);
            if (c != null) return c;
        } catch (Exception ignored) { }
        return query(cr, u, proj, sel, args, sort);
    }

    private static int col(Cursor c, String name) { return c.getColumnIndex(name); }
    private static String str(Cursor c, int i) { return i < 0 || c.isNull(i) ? null : c.getString(i); }
    private static long lng(Cursor c, int i, long def) { return i < 0 || c.isNull(i) ? def : c.getLong(i); }

    public static Map<Long, String> canonical(Context c) {
        Map<Long, String> m = new HashMap<>();
        try (Cursor cur = query(c.getContentResolver(), CANONICAL, new String[]{"_id", "address"}, null, null, null)) {
            if (cur != null) while (cur.moveToNext()) m.put(cur.getLong(0), cur.getString(1));
        } catch (Exception ignored) { }
        return m;
    }

    private static List<String> idsToAddrs(String ids, Map<Long, String> canon) {
        List<String> r = new ArrayList<>();
        if (ids == null) return r;
        for (String s : ids.trim().split("\\s+")) {
            try {
                String a = canon.get(Long.parseLong(s));
                if (a != null && !a.trim().isEmpty()) r.add(a);
            } catch (NumberFormatException ignored) { }
        }
        return r;
    }

    /** Addresses of a thread. */
    public static List<String> recipients(Context c, long tid) {
        List<String> r = new ArrayList<>();
        if (tid < 0) return r;
        ContentResolver cr = c.getContentResolver();
        String ids = null;
        try (Cursor cur = query(cr, THREADS, new String[]{"_id", "recipient_ids"}, "_id=?", new String[]{String.valueOf(tid)}, null)) {
            if (cur != null && cur.moveToFirst()) ids = cur.getString(1);
        } catch (Exception ignored) { }
        if (ids == null) {
            // Some builds ignore the selection: scan
            try (Cursor cur = query(cr, THREADS, new String[]{"_id", "recipient_ids"}, null, null, null)) {
                if (cur != null) while (cur.moveToNext()) if (cur.getLong(0) == tid) { ids = cur.getString(1); break; }
            } catch (Exception ignored) { }
        }
        if (ids != null) r = idsToAddrs(ids, canonical(c));
        if (r.isEmpty()) {
            try (Cursor cur = query(cr, Telephony.Sms.CONTENT_URI, new String[]{"address"}, "thread_id=?",
                    new String[]{String.valueOf(tid)}, "date DESC")) {
                if (cur != null && cur.moveToFirst() && cur.getString(0) != null) r.add(cur.getString(0));
            } catch (Exception ignored) { }
        }
        return r;
    }

    // ================================================================== conversations

    public static List<Conv> loadThreads(Context c) {
        List<Conv> list = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        Map<Long, String> canon = canonical(c);
        boolean ok = false;
        try (Cursor cur = query(cr, THREADS, null, null, null, "date DESC")) {
            if (cur != null) {
                ok = true;
                int iId = col(cur, "_id"), iDate = col(cur, "date"), iCount = col(cur, "message_count"),
                        iRec = col(cur, "recipient_ids"), iSnip = col(cur, "snippet"), iCs = col(cur, "snippet_cs"),
                        iRead = col(cur, "read"), iAtt = col(cur, "has_attachment");
                while (cur.moveToNext()) {
                    if (iCount >= 0 && lng(cur, iCount, 1) == 0) continue;
                    Conv t = new Conv();
                    t.id = lng(cur, iId, -1);
                    t.date = lng(cur, iDate, 0);
                    t.addrs = idsToAddrs(str(cur, iRec), canon);
                    String snip = str(cur, iSnip);
                    int cs = (int) lng(cur, iCs, 0);
                    if (snip != null && cs != 0) snip = MmsStore.fromIso(snip, cs);
                    t.snippet = snip == null ? "" : snip;
                    t.unread = lng(cur, iRead, 1) == 0;
                    t.hasAttachment = lng(cur, iAtt, 0) == 1;
                    if (t.snippet.trim().isEmpty() && t.hasAttachment) t.snippet = "\uD83D\uDCF7 " + c.getString(R.string.photo);
                    if (t.id >= 0 && !t.addrs.isEmpty()) list.add(t);
                }
            }
        } catch (Exception e) { ok = false; list.clear(); }
        if (!ok) list = loadThreadsFallback(c);
        return list;
    }

    /** Builds conversations from the sms/mms tables when the threads URI isn't available. */
    private static List<Conv> loadThreadsFallback(Context c) {
        ContentResolver cr = c.getContentResolver();
        LinkedHashMap<Long, Conv> map = new LinkedHashMap<>();
        try (Cursor cur = query(cr, Telephony.Sms.CONTENT_URI, new String[]{"thread_id", "address", "body", "date", "read", "type"},
                "type<>3", null, "date DESC")) {
            if (cur != null) while (cur.moveToNext()) {
                long tid = cur.getLong(0);
                Conv t = map.get(tid);
                if (t == null) {
                    t = new Conv(); t.id = tid; t.date = cur.getLong(3);
                    if (cur.getString(1) != null) t.addrs.add(cur.getString(1));
                    t.snippet = cur.getString(2) == null ? "" : cur.getString(2);
                    map.put(tid, t);
                }
                if (cur.getInt(4) == 0 && cur.getInt(5) == 1) t.unread = true;
            }
        } catch (Exception ignored) { }
        try (Cursor cur = query(cr, Telephony.Mms.CONTENT_URI, new String[]{"thread_id", "date", "read", "msg_box"}, null, null, "date DESC")) {
            if (cur != null) while (cur.moveToNext()) {
                long tid = cur.getLong(0);
                Conv t = map.get(tid);
                long d = cur.getLong(1) * 1000;
                if (t == null) {
                    t = new Conv(); t.id = tid; t.date = d;
                    t.addrs = recipients(c, tid);
                    t.snippet = "\uD83D\uDCF7 " + c.getString(R.string.photo);
                    map.put(tid, t);
                } else if (d > t.date) { t.date = d; }
                if (cur.getInt(2) == 0 && cur.getInt(3) == 1) t.unread = true;
            }
        } catch (Exception ignored) { }
        List<Conv> l = new ArrayList<>();
        for (Conv t : map.values()) if (!t.addrs.isEmpty()) l.add(t);
        Collections.sort(l, (a, b) -> Long.compare(b.date, a.date));
        return l;
    }

    // ================================================================== messages

    private static int smsStatus(int type, int status) {
        switch (type) {
            case Telephony.Sms.MESSAGE_TYPE_OUTBOX:
            case Telephony.Sms.MESSAGE_TYPE_QUEUED: return ST_SENDING;
            case Telephony.Sms.MESSAGE_TYPE_FAILED: return ST_FAILED;
            case Telephony.Sms.MESSAGE_TYPE_SENT:
                if (status == Telephony.Sms.STATUS_COMPLETE) return ST_DELIVERED;
                if (status >= Telephony.Sms.STATUS_FAILED) return ST_DELIVERY_FAILED;
                return ST_SENT;
            default: return ST_NONE;
        }
    }

    /**
     * Loads up to {@code limit} newest messages older than {@code before} (ms), ascending.
     * If minDate &gt; 0, loads everything newer than minDate instead (used to jump to a search hit).
     */
    public static Page loadMessages(Context c, long tid, long before, int limit, long minDate, boolean group) {
        ContentResolver cr = c.getContentResolver();
        Page page = new Page();
        List<Msg> all = new ArrayList<>();
        int cap = minDate > 0 ? 5000 : limit;

        // ---- SMS
        StringBuilder sel = new StringBuilder("thread_id=? AND type<>3");
        List<String> args = new ArrayList<>();
        args.add(String.valueOf(tid));
        if (before < Long.MAX_VALUE) { sel.append(" AND date<?"); args.add(String.valueOf(before)); }
        if (minDate > 0) { sel.append(" AND date>=?"); args.add(String.valueOf(minDate)); }
        int smsCount = 0;
        String[] smsProj = {"_id", "address", "body", "date", "type", "status", "sub_id", "read"};
        Cursor sc = queryLimited(cr, Telephony.Sms.CONTENT_URI, smsProj, sel.toString(), args.toArray(new String[0]), "date DESC", cap);
        if (sc == null) sc = queryLimited(cr, Telephony.Sms.CONTENT_URI, null, sel.toString(), args.toArray(new String[0]), "date DESC", cap);
        try (Cursor cur = sc) {
            if (cur != null) {
                int iId = col(cur, "_id"), iAddr = col(cur, "address"), iBody = col(cur, "body"), iDate = col(cur, "date"),
                        iType = col(cur, "type"), iSt = col(cur, "status"), iSub = col(cur, "sub_id"), iRead = col(cur, "read");
                while (cur.moveToNext() && smsCount < cap) {
                    Msg m = new Msg();
                    m.id = lng(cur, iId, 0);
                    m.key = "s" + m.id;
                    m.sender = str(cur, iAddr);
                    String body = str(cur, iBody);
                    m.body = body == null ? "" : body;
                    m.date = lng(cur, iDate, 0);
                    m.box = (int) lng(cur, iType, 1);
                    m.rawStatus = (int) lng(cur, iSt, -1);
                    m.subId = (int) lng(cur, iSub, -1);
                    m.out = m.box != Telephony.Sms.MESSAGE_TYPE_INBOX;
                    m.status = smsStatus(m.box, m.rawStatus);
                    m.unread = !m.out && lng(cur, iRead, 1) == 0;
                    all.add(m);
                    smsCount++;
                }
            }
        } catch (Exception ignored) { }

        // ---- MMS
        StringBuilder msel = new StringBuilder("thread_id=? AND (m_type IS NULL OR m_type IN (128,130,132))");
        List<String> margs = new ArrayList<>();
        margs.add(String.valueOf(tid));
        if (before < Long.MAX_VALUE) { msel.append(" AND date<=?"); margs.add(String.valueOf(before / 1000)); }
        if (minDate > 0) { msel.append(" AND date>=?"); margs.add(String.valueOf(minDate / 1000)); }
        List<Msg> mmsList = new ArrayList<>();
        int mmsCount = 0;
        String[] mmsProj = {"_id", "date", "msg_box", "sub", "sub_cs", "m_type", "sub_id", "read"};
        Cursor mc = queryLimited(cr, Telephony.Mms.CONTENT_URI, mmsProj, msel.toString(), margs.toArray(new String[0]), "date DESC", cap);
        if (mc == null) mc = queryLimited(cr, Telephony.Mms.CONTENT_URI, null, msel.toString(), margs.toArray(new String[0]), "date DESC", cap);
        try (Cursor cur = mc) {
            if (cur != null) {
                int iId = col(cur, "_id"), iDate = col(cur, "date"), iBox = col(cur, "msg_box"), iSubj = col(cur, "sub"),
                        iCs = col(cur, "sub_cs"), iMt = col(cur, "m_type"), iSub = col(cur, "sub_id"), iRead = col(cur, "read");
                while (cur.moveToNext() && mmsCount < cap) {
                    Msg m = new Msg();
                    m.mms = true;
                    m.id = lng(cur, iId, 0);
                    m.key = "m" + m.id;
                    m.date = lng(cur, iDate, 0) * 1000;
                    if (before < Long.MAX_VALUE && m.date >= before) continue;
                    m.box = (int) lng(cur, iBox, 1);
                    String sub = str(cur, iSubj);
                    if (sub != null && !sub.isEmpty()) m.subject = MmsStore.fromIso(sub, (int) lng(cur, iCs, 0));
                    m.notDownloaded = lng(cur, iMt, 0) == MmsStore.MT_NOTIFICATION_IND;
                    m.subId = (int) lng(cur, iSub, -1);
                    m.out = m.box != Telephony.Mms.MESSAGE_BOX_INBOX;
                    m.unread = !m.out && lng(cur, iRead, 1) == 0;
                    switch (m.box) {
                        case Telephony.Mms.MESSAGE_BOX_OUTBOX: m.status = ST_SENDING; break;
                        case Telephony.Mms.MESSAGE_BOX_FAILED: m.status = ST_FAILED; break;
                        case Telephony.Mms.MESSAGE_BOX_SENT: m.status = ST_SENT; break;
                        default: m.status = ST_NONE;
                    }
                    mmsList.add(m);
                    mmsCount++;
                }
            }
        } catch (Exception ignored) { }
        if (!mmsList.isEmpty()) {
            loadParts(c, mmsList);
            if (group) for (Msg m : mmsList) if (!m.out) {
                List<String> f = MmsStore.addresses(c, m.id, MmsStore.ADDR_FROM);
                if (!f.isEmpty()) m.sender = f.get(0);
            }
            all.addAll(mmsList);
        }

        Collections.sort(all, (a, b) -> Long.compare(b.date, a.date));
        if (minDate <= 0 && all.size() > limit) {
            all = new ArrayList<>(all.subList(0, limit));
            page.hasMore = true;
        } else {
            page.hasMore = smsCount >= cap || mmsCount >= cap;
            if (minDate > 0) page.hasMore = true;
        }
        Collections.reverse(all);

        Map<String, String> replies = AppDb.get(c).replies();
        for (Msg m : all) {
            m.quote = replies.get(m.key);
            if (!m.out && m.body != null && !m.body.isEmpty()) m.code = Util.findCode(m.body);
        }
        page.msgs = all;
        return page;
    }

    private static void loadParts(Context c, List<Msg> mms) {
        Map<Long, Msg> byId = new HashMap<>();
        for (Msg m : mms) byId.put(m.id, m);
        List<Long> ids = new ArrayList<>(byId.keySet());
        ContentResolver cr = c.getContentResolver();
        for (int start = 0; start < ids.size(); start += 300) {
            StringBuilder in = new StringBuilder();
            for (int i = start; i < Math.min(ids.size(), start + 300); i++) { if (in.length() > 0) in.append(','); in.append(ids.get(i)); }
            try (Cursor cur = query(cr, MMS_PART, new String[]{"_id", "mid", "ct", "text", "_data"},
                    "mid IN (" + in + ")", null, "seq ASC")) {
                if (cur == null) continue;
                while (cur.moveToNext()) {
                    Msg m = byId.get(cur.getLong(1));
                    if (m == null) continue;
                    String ct = cur.getString(2) == null ? "" : cur.getString(2).toLowerCase();
                    long pid = cur.getLong(0);
                    if (ct.startsWith("text/plain")) {
                        String t = cur.getString(3);
                        if (t == null && cur.getString(4) != null) {
                            byte[] d = ImageUtil.readUri(c, Uri.parse("content://mms/part/" + pid));
                            if (d != null) t = new String(d, StandardCharsets.UTF_8);
                        }
                        if (t != null && !t.isEmpty()) m.body = m.body.isEmpty() ? t : m.body + "\n" + t;
                    } else if (ct.startsWith("image/")) {
                        m.images.add(pid);
                    }
                }
            } catch (Exception ignored) { }
        }
    }

    /** Hides reaction messages and attaches them as badges to the message they refer to. */
    public static void applyReactions(List<Msg> list) {
        for (Msg m : list) { m.hidden = false; m.reactions.clear(); }
        for (int i = 0; i < list.size(); i++) {
            Msg m = list.get(i);
            if (!m.tapParsed) { m.tap = m.images.isEmpty() ? Tapback.parse(m.body) : null; m.tapParsed = true; }
            Tapback.Parsed t = m.tap;
            if (t == null) continue;
            Msg target = null;
            for (int j = i - 1; j >= 0 && j >= i - 400; j--) {
                Msg x = list.get(j);
                if (x.hidden || x.tap != null) continue;
                if (t.image ? !x.images.isEmpty() : Tapback.matches(t.quoted, x.body)) { target = x; break; }
            }
            if (target == null) continue;
            m.hidden = true;
            boolean mine = m.out;
            for (int k = target.reactions.size() - 1; k >= 0; k--) {
                Reaction r = target.reactions.get(k);
                if (r.mine == mine && (!t.removal || r.emoji.equals(t.emoji))) target.reactions.remove(k);
            }
            if (!t.removal) target.reactions.add(new Reaction(t.emoji, mine));
        }
    }

    // ================================================================== search

    public static List<Hit> search(Context c, String q) {
        List<Hit> hits = new ArrayList<>();
        if (q == null || q.trim().isEmpty()) return hits;
        ContentResolver cr = c.getContentResolver();
        String like = "%" + q.trim().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
        try (Cursor cur = queryLimited(cr, Telephony.Sms.CONTENT_URI, new String[]{"thread_id", "body", "date", "type"},
                "body LIKE ? ESCAPE '\\' AND type<>3", new String[]{like}, "date DESC", 150)) {
            int n = 0;
            if (cur != null) while (cur.moveToNext() && n++ < 150) {
                Hit h = new Hit();
                h.threadId = cur.getLong(0); h.body = cur.getString(1); h.date = cur.getLong(2); h.out = cur.getInt(3) != 1;
                hits.add(h);
            }
        } catch (Exception ignored) { }
        Map<Long, String> texts = new LinkedHashMap<>();
        try (Cursor cur = query(cr, MMS_PART, new String[]{"mid", "text"}, "ct='text/plain' AND text LIKE ? ESCAPE '\\'",
                new String[]{like}, null)) {
            int n = 0;
            if (cur != null) while (cur.moveToNext() && n++ < 60) texts.put(cur.getLong(0), cur.getString(1));
        } catch (Exception ignored) { }
        if (!texts.isEmpty()) {
            StringBuilder in = new StringBuilder();
            for (Long id : texts.keySet()) { if (in.length() > 0) in.append(','); in.append(id); }
            try (Cursor cur = query(cr, Telephony.Mms.CONTENT_URI, new String[]{"_id", "thread_id", "date", "msg_box"},
                    "_id IN (" + in + ")", null, null)) {
                if (cur != null) while (cur.moveToNext()) {
                    Hit h = new Hit();
                    h.threadId = cur.getLong(1); h.date = cur.getLong(2) * 1000; h.out = cur.getInt(3) != 1;
                    h.body = texts.get(cur.getLong(0));
                    hits.add(h);
                }
            } catch (Exception ignored) { }
        }
        Collections.sort(hits, (a, b) -> Long.compare(b.date, a.date));
        return hits;
    }

    // ================================================================== read state

    public static void markRead(Context c, long tid) {
        if (tid < 0 || !Util.isDefault(c)) return;
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put("read", 1);
        v.put("seen", 1);
        String[] a = {String.valueOf(tid)};
        try { cr.update(Telephony.Sms.CONTENT_URI, v, "thread_id=? AND (read=0 OR seen=0)", a); } catch (Exception ignored) { }
        try { cr.update(Telephony.Mms.CONTENT_URI, v, "thread_id=? AND (read=0 OR seen=0)", a); } catch (Exception ignored) { }
    }

    public static void markUnread(Context c, long tid) {
        if (tid < 0 || !Util.isDefault(c)) return;
        ContentResolver cr = c.getContentResolver();
        ContentValues v = new ContentValues();
        v.put("read", 0);
        long smsId = -1, smsDate = 0, mmsId = -1, mmsDate = 0;
        try (Cursor cur = queryLimited(cr, Telephony.Sms.CONTENT_URI, new String[]{"_id", "date"}, "thread_id=? AND type=1",
                new String[]{String.valueOf(tid)}, "date DESC", 1)) {
            if (cur != null && cur.moveToFirst()) { smsId = cur.getLong(0); smsDate = cur.getLong(1); }
        } catch (Exception ignored) { }
        try (Cursor cur = queryLimited(cr, Telephony.Mms.CONTENT_URI, new String[]{"_id", "date"}, "thread_id=? AND msg_box=1",
                new String[]{String.valueOf(tid)}, "date DESC", 1)) {
            if (cur != null && cur.moveToFirst()) { mmsId = cur.getLong(0); mmsDate = cur.getLong(1) * 1000; }
        } catch (Exception ignored) { }
        try {
            if (smsId >= 0 && smsDate >= mmsDate) cr.update(Uri.parse("content://sms/" + smsId), v, null, null);
            else if (mmsId >= 0) cr.update(Uri.parse("content://mms/" + mmsId), v, null, null);
        } catch (Exception ignored) { }
    }

    // ================================================================== delete / Recently Deleted

    private static File deletedDir(Context c) {
        File d = new File(c.getFilesDir(), "deleted");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    /** Copies messages into Recently Deleted, then removes them from the system provider. */
    public static int softDelete(Context c, List<Msg> msgs, List<String> recipients) {
        ContentResolver cr = c.getContentResolver();
        AppDb db = AppDb.get(c);
        int n = 0;
        String key = Util.joinAddrs(recipients);
        for (Msg m : msgs) {
            AppDb.Deleted d = new AppDb.Deleted();
            d.kind = m.mms ? "mms" : "sms";
            d.threadKey = key;
            d.address = m.out ? key : (m.sender != null ? m.sender : (recipients.isEmpty() ? "" : recipients.get(0)));
            d.body = m.body;
            d.date = m.date;
            d.box = m.box;
            d.subId = m.subId;
            d.subject = m.subject;
            if (m.mms) {
                StringBuilder files = new StringBuilder();
                StringBuilder text = new StringBuilder();
                int k = 0;
                for (Pdu.Part p : MmsStore.readParts(c, m.id)) {
                    if (p.isSmil()) continue;
                    if (p.isText()) { if (text.length() > 0) text.append('\n'); text.append(p.text()); continue; }
                    String ext = p.contentType != null && p.contentType.contains("png") ? ".png"
                            : p.contentType != null && p.contentType.contains("gif") ? ".gif" : ".jpg";
                    File f = new File(deletedDir(c), System.nanoTime() + "_" + (k++) + ext);
                    try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(p.data); files.append(f.getPath()).append('\n'); }
                    catch (Exception ignored) { }
                }
                d.body = text.toString();
                d.files = files.toString();
            }
            long rowId = db.addDeleted(d);
            int del = 0;
            try { del = cr.delete(m.uri(), null, null); } catch (Exception ignored) { }
            if (del > 0) n++;
            else { db.removeDeleted(rowId); deleteFiles(d.files); }
        }
        return n;
    }

    public static void softDeleteThread(Context c, long tid) {
        List<String> rec = recipients(c, tid);
        Page all = loadMessages(c, tid, Long.MAX_VALUE, 100000, 0, rec.size() > 1);
        softDelete(c, all.msgs, rec);
        try { c.getContentResolver().delete(Uri.parse("content://mms-sms/conversations/" + tid), null, null); }
        catch (Exception ignored) { }
        AppDb.get(c).setDraft(tid, null);
        AppDb.get(c).setPinned(tid, false);
    }

    private static void deleteFiles(String files) {
        if (files == null) return;
        for (String p : files.split("\n")) if (!p.trim().isEmpty()) new File(p.trim()).delete();
    }

    public static void purge(Context c, AppDb.Deleted d) {
        deleteFiles(d.files);
        AppDb.get(c).removeDeleted(d.id);
    }

    public static boolean recover(Context c, AppDb.Deleted d) {
        ContentResolver cr = c.getContentResolver();
        try {
            if ("sms".equals(d.kind)) {
                ContentValues v = new ContentValues();
                v.put("address", d.address);
                v.put("body", d.body);
                v.put("date", d.date);
                int type = d.box;
                if (type == 4 || type == 6) type = 5;
                v.put("type", type);
                v.put("read", 1);
                v.put("seen", 1);
                if (d.subId >= 0) v.put("sub_id", d.subId);
                try { v.put("thread_id", Telephony.Threads.getOrCreateThreadId(c, d.address)); } catch (Exception ignored) { }
                if (cr.insert(Telephony.Sms.CONTENT_URI, v) == null) return false;
            } else {
                List<Pdu.Part> parts = new ArrayList<>();
                int k = 0;
                if (d.files != null) for (String p : d.files.split("\n")) {
                    p = p.trim();
                    if (p.isEmpty()) continue;
                    byte[] data = ImageUtil.readFile(new File(p));
                    if (data == null) continue;
                    String ct = p.endsWith(".png") ? "image/png" : p.endsWith(".gif") ? "image/gif" : "image/jpeg";
                    parts.add(new Pdu.Part(ct, "image" + k, "image" + (k++) + (p.endsWith(".png") ? ".png" : ".jpg"), data));
                }
                if (d.body != null && !d.body.isEmpty()) {
                    Pdu.Part t = new Pdu.Part("text/plain", "text0", "text0.txt", d.body.getBytes(StandardCharsets.UTF_8));
                    t.charset = 106;
                    parts.add(t);
                }
                List<String> rec = Util.splitAddrs(d.threadKey);
                Uri u;
                if (d.box == Telephony.Mms.MESSAGE_BOX_INBOX) {
                    List<String> to = new ArrayList<>();
                    for (String a : rec) if (!Util.norm(a).equals(Util.norm(d.address))) to.add(a);
                    u = MmsStore.insert(c, 1, d.address, to, null, d.subject, parts, d.date, d.subId, true, null, null, null);
                } else {
                    int box = d.box == 2 ? 2 : 5;
                    u = MmsStore.insert(c, box, null, rec, null, d.subject, parts, d.date, d.subId, true, null, null, null);
                }
                if (u == null) return false;
            }
        } catch (Exception e) { return false; }
        purge(c, d);
        return true;
    }

    /** Daily housekeeping: purge Recently Deleted after 30 days, apply "Keep Messages". */
    public static void maintenance(Context c, boolean force) {
        long last = Util.prefs(c).getLong("maint", 0);
        long now = System.currentTimeMillis();
        if (!force && now - last < 12L * 3600 * 1000) return;
        Util.prefs(c).edit().putLong("maint", now).apply();
        long cutoff = now - 30L * 24 * 3600 * 1000;
        for (AppDb.Deleted d : AppDb.get(c).deleted()) if (d.deletedAt < cutoff) purge(c, d);
        applyRetention(c);
    }

    public static void applyRetention(Context c) {
        int keep = Util.prefs(c).getInt("keep", 0);
        if (keep == 0 || !Util.isDefault(c)) return;
        long days = keep == 1 ? 365 : 30;
        long cutoff = System.currentTimeMillis() - days * 24 * 3600 * 1000;
        ContentResolver cr = c.getContentResolver();
        try { cr.delete(Telephony.Sms.CONTENT_URI, "date<?", new String[]{String.valueOf(cutoff)}); } catch (Exception ignored) { }
        try { cr.delete(Telephony.Mms.CONTENT_URI, "date<?", new String[]{String.valueOf(cutoff / 1000)}); } catch (Exception ignored) { }
    }

    /** Image part ids of a conversation, newest first. */
    public static List<Long> imageParts(Context c, long tid, int max) {
        List<Long> r = new ArrayList<>();
        ContentResolver cr = c.getContentResolver();
        List<Long> mids = new ArrayList<>();
        try (Cursor cur = query(cr, Telephony.Mms.CONTENT_URI, new String[]{"_id"}, "thread_id=?",
                new String[]{String.valueOf(tid)}, "date DESC")) {
            if (cur != null) while (cur.moveToNext()) mids.add(cur.getLong(0));
        } catch (Exception ignored) { }
        for (int start = 0; start < mids.size() && r.size() < max; start += 300) {
            StringBuilder in = new StringBuilder();
            for (int i = start; i < Math.min(mids.size(), start + 300); i++) { if (in.length() > 0) in.append(','); in.append(mids.get(i)); }
            Map<Long, List<Long>> byMid = new HashMap<>();
            try (Cursor cur = query(cr, MMS_PART, new String[]{"_id", "mid", "ct"}, "mid IN (" + in + ")", null, null)) {
                if (cur != null) while (cur.moveToNext()) {
                    String ct = cur.getString(2);
                    if (ct == null || !ct.toLowerCase().startsWith("image/")) continue;
                    List<Long> l = byMid.get(cur.getLong(1));
                    if (l == null) { l = new ArrayList<>(); byMid.put(cur.getLong(1), l); }
                    l.add(cur.getLong(0));
                }
            } catch (Exception ignored) { }
            for (int i = start; i < Math.min(mids.size(), start + 300); i++) {
                List<Long> l = byMid.get(mids.get(i));
                if (l != null) for (Long pid : l) if (r.size() < max) r.add(pid);
            }
        }
        return r;
    }

    public static Set<Long> unreadThreads(List<Conv> l) {
        Set<Long> s = new HashSet<>();
        for (Conv t : l) if (t.unread) s.add(t.id);
        return s;
    }
}
