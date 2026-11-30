package com.opensms.messages;

import android.content.Context;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;

/** Small on-disk copy of the conversation list so it appears instantly on launch. */
public final class Snapshot {
    private static final int VERSION = 1;
    private Snapshot() {}

    private static File file(Context c) { return new File(c.getFilesDir(), "threads.snap"); }

    private static String s(String v) { return v == null ? "" : v; }

    public static synchronized void write(Context c, List<Repo.Conv> list) {
        File tmp = new File(c.getFilesDir(), "threads.snap.tmp");
        try (DataOutputStream o = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(tmp)))) {
            o.writeInt(VERSION);
            int n = Math.min(list.size(), 300);
            o.writeInt(n);
            for (int i = 0; i < n; i++) {
                Repo.Conv t = list.get(i);
                o.writeLong(t.id); o.writeLong(t.date); o.writeLong(t.pinOrder);
                o.writeUTF(s(t.name)); 
                String snip = s(t.snippet); if (snip.length() > 200) snip = snip.substring(0, 200);
                o.writeUTF(snip); o.writeUTF(s(t.draft));
                o.writeBoolean(t.unread); o.writeBoolean(t.pinned); o.writeBoolean(t.muted);
                o.writeBoolean(t.junk); o.writeBoolean(t.known); o.writeBoolean(t.hasAttachment);
                o.writeInt(t.addrs.size());
                for (String a : t.addrs) o.writeUTF(s(a));
            }
        } catch (Exception e) { tmp.delete(); return; }
        tmp.renameTo(file(c));
    }

    public static List<Repo.Conv> read(Context c) {
        File f = file(c);
        if (!f.exists() || !Util.has(c, android.Manifest.permission.READ_SMS)) return null;
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(new FileInputStream(f)))) {
            if (in.readInt() != VERSION) return null;
            int n = in.readInt();
            List<Repo.Conv> l = new ArrayList<>(n);
            for (int i = 0; i < n; i++) {
                Repo.Conv t = new Repo.Conv();
                t.id = in.readLong(); t.date = in.readLong(); t.pinOrder = in.readLong();
                t.name = in.readUTF(); t.snippet = in.readUTF();
                String d = in.readUTF(); t.draft = d.isEmpty() ? null : d;
                t.unread = in.readBoolean(); t.pinned = in.readBoolean(); t.muted = in.readBoolean();
                t.junk = in.readBoolean(); t.known = in.readBoolean(); t.hasAttachment = in.readBoolean();
                int a = in.readInt();
                for (int j = 0; j < a; j++) t.addrs.add(in.readUTF());
                l.add(t);
            }
            return l;
        } catch (Exception e) { return null; }
    }
}
