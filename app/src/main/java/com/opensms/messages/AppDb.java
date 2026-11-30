package com.opensms.messages;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** App-private data: pins, mutes, drafts, Recently Deleted, scheduled messages, reply quotes. */
public final class AppDb extends SQLiteOpenHelper {
    private static AppDb inst;

    public static synchronized AppDb get(Context c) {
        if (inst == null) inst = new AppDb(c.getApplicationContext());
        return inst;
    }

    private AppDb(Context c) { super(c, "openmessages.db", null, 1); }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE meta(thread_id INTEGER PRIMARY KEY, pinned INTEGER DEFAULT 0, pin_order INTEGER DEFAULT 0,"
                + " muted INTEGER DEFAULT 0, draft TEXT, draft_date INTEGER DEFAULT 0)");
        db.execSQL("CREATE TABLE deleted(_id INTEGER PRIMARY KEY AUTOINCREMENT, kind TEXT, thread_key TEXT, address TEXT,"
                + " body TEXT, date INTEGER, box INTEGER, sub_id INTEGER, files TEXT, subject TEXT, deleted_at INTEGER)");
        db.execSQL("CREATE TABLE scheduled(_id INTEGER PRIMARY KEY AUTOINCREMENT, thread_id INTEGER, recipients TEXT,"
                + " body TEXT, image TEXT, sub_id INTEGER, at INTEGER)");
        db.execSQL("CREATE TABLE replies(msg_key TEXT PRIMARY KEY, quote TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase db, int o, int n) { }

    // ------------------------------------------------------------ meta

    public static final class Meta { public boolean pinned, muted; public long pinOrder; public String draft; public long draftDate; }

    public synchronized Map<Long, Meta> allMeta() {
        Map<Long, Meta> m = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT thread_id,pinned,pin_order,muted,draft,draft_date FROM meta", null)) {
            while (c.moveToNext()) {
                Meta x = new Meta();
                x.pinned = c.getInt(1) != 0; x.pinOrder = c.getLong(2); x.muted = c.getInt(3) != 0;
                x.draft = c.getString(4); x.draftDate = c.getLong(5);
                m.put(c.getLong(0), x);
            }
        } catch (Exception ignored) { }
        return m;
    }

    public synchronized Meta meta(long tid) {
        Meta x = new Meta();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT pinned,pin_order,muted,draft,draft_date FROM meta WHERE thread_id=?",
                new String[]{String.valueOf(tid)})) {
            if (c.moveToFirst()) {
                x.pinned = c.getInt(0) != 0; x.pinOrder = c.getLong(1); x.muted = c.getInt(2) != 0;
                x.draft = c.getString(3); x.draftDate = c.getLong(4);
            }
        } catch (Exception ignored) { }
        return x;
    }

    private void upsert(long tid, ContentValues v) {
        SQLiteDatabase db = getWritableDatabase();
        if (db.update("meta", v, "thread_id=?", new String[]{String.valueOf(tid)}) == 0) {
            v.put("thread_id", tid);
            db.insert("meta", null, v);
        }
    }

    public synchronized void setPinned(long tid, boolean pinned) {
        ContentValues v = new ContentValues();
        v.put("pinned", pinned ? 1 : 0);
        v.put("pin_order", System.currentTimeMillis());
        upsert(tid, v);
    }

    public synchronized void setMuted(long tid, boolean muted) {
        ContentValues v = new ContentValues();
        v.put("muted", muted ? 1 : 0);
        upsert(tid, v);
    }

    public boolean isMuted(long tid) { return meta(tid).muted; }

    public synchronized void setDraft(long tid, String draft) {
        if (tid < 0) return;
        ContentValues v = new ContentValues();
        boolean empty = draft == null || draft.trim().isEmpty();
        if (empty) v.putNull("draft"); else v.put("draft", draft);
        v.put("draft_date", empty ? 0 : System.currentTimeMillis());
        upsert(tid, v);
    }

    // ------------------------------------------------------------ recently deleted

    public static final class Deleted {
        public long id; public String kind, threadKey, address, body, files, subject;
        public long date, deletedAt; public int box, subId;
    }

    public synchronized long addDeleted(Deleted d) {
        ContentValues v = new ContentValues();
        v.put("kind", d.kind); v.put("thread_key", d.threadKey); v.put("address", d.address); v.put("body", d.body);
        v.put("date", d.date); v.put("box", d.box); v.put("sub_id", d.subId); v.put("files", d.files);
        v.put("subject", d.subject); v.put("deleted_at", System.currentTimeMillis());
        return getWritableDatabase().insert("deleted", null, v);
    }

    public synchronized List<Deleted> deleted() {
        List<Deleted> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT _id,kind,thread_key,address,body,date,box,sub_id,files,subject,deleted_at"
                + " FROM deleted ORDER BY date DESC", null)) {
            while (c.moveToNext()) {
                Deleted d = new Deleted();
                d.id = c.getLong(0); d.kind = c.getString(1); d.threadKey = c.getString(2); d.address = c.getString(3);
                d.body = c.getString(4); d.date = c.getLong(5); d.box = c.getInt(6); d.subId = c.getInt(7);
                d.files = c.getString(8); d.subject = c.getString(9); d.deletedAt = c.getLong(10);
                r.add(d);
            }
        } catch (Exception ignored) { }
        return r;
    }

    public synchronized void removeDeleted(long id) {
        getWritableDatabase().delete("deleted", "_id=?", new String[]{String.valueOf(id)});
    }

    // ------------------------------------------------------------ scheduled

    public static final class Scheduled {
        public long id, threadId, at; public String recipients, body, image; public int subId;
    }

    public synchronized long addScheduled(Scheduled s) {
        ContentValues v = new ContentValues();
        v.put("thread_id", s.threadId); v.put("recipients", s.recipients); v.put("body", s.body);
        v.put("image", s.image); v.put("sub_id", s.subId); v.put("at", s.at);
        return getWritableDatabase().insert("scheduled", null, v);
    }

    private List<Scheduled> querySched(String where, String[] args) {
        List<Scheduled> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT _id,thread_id,recipients,body,image,sub_id,at FROM scheduled"
                + (where == null ? "" : " WHERE " + where) + " ORDER BY at ASC", args)) {
            while (c.moveToNext()) {
                Scheduled s = new Scheduled();
                s.id = c.getLong(0); s.threadId = c.getLong(1); s.recipients = c.getString(2); s.body = c.getString(3);
                s.image = c.getString(4); s.subId = c.getInt(5); s.at = c.getLong(6);
                r.add(s);
            }
        } catch (Exception ignored) { }
        return r;
    }

    public synchronized List<Scheduled> scheduled(long tid) { return querySched("thread_id=?", new String[]{String.valueOf(tid)}); }
    public synchronized List<Scheduled> allScheduled() { return querySched(null, null); }

    public synchronized Scheduled scheduledById(long id) {
        List<Scheduled> l = querySched("_id=?", new String[]{String.valueOf(id)});
        return l.isEmpty() ? null : l.get(0);
    }

    public synchronized void removeScheduled(long id) {
        getWritableDatabase().delete("scheduled", "_id=?", new String[]{String.valueOf(id)});
    }

    // ------------------------------------------------------------ reply quotes (local only; SMS has no threading)

    public synchronized void putReply(String key, String quote) {
        ContentValues v = new ContentValues();
        v.put("msg_key", key); v.put("quote", quote);
        getWritableDatabase().insertWithOnConflict("replies", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    public synchronized Map<String, String> replies() {
        Map<String, String> m = new HashMap<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT msg_key,quote FROM replies", null)) {
            while (c.moveToNext()) m.put(c.getString(0), c.getString(1));
        } catch (Exception ignored) { }
        return m;
    }
}
