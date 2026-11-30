package com.opensms.messages;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.util.List;

/**
 * Serves files from cache/mms (PDUs exchanged with the system MMS service) and cache/share
 * (pictures shared with other apps / camera output). Not exported; access only via URI grants.
 */
public class MmsFileProvider extends ContentProvider {
    public static final String AUTH = "com.opensms.messages.files";

    public static File dir(Context c, String name) {
        File d = new File(c.getCacheDir(), name);
        if (!d.exists()) d.mkdirs();
        return d;
    }

    public static Uri uriFor(File f) {
        return new Uri.Builder().scheme("content").authority(AUTH)
                .appendPath(f.getParentFile().getName()).appendPath(f.getName()).build();
    }

    /** Grants the system phone / MMS service packages access to a URI. */
    public static void grantToSystem(Context c, Uri u, boolean write) {
        int flags = Intent.FLAG_GRANT_READ_URI_PERMISSION | (write ? Intent.FLAG_GRANT_WRITE_URI_PERMISSION : 0);
        String[] pkgs = {"com.android.phone", "com.android.mms.service", "com.samsung.android.mms.service",
                "com.android.providers.telephony"};
        for (String p : pkgs) {
            try { c.grantUriPermission(p, u, flags); } catch (Exception ignored) { }
        }
    }

    private File fileFor(Uri uri) throws FileNotFoundException {
        List<String> seg = uri.getPathSegments();
        if (seg.size() != 2) throw new FileNotFoundException(uri.toString());
        String d = seg.get(0), n = seg.get(1);
        if (!("mms".equals(d) || "share".equals(d)) || n.contains("/") || n.contains(".."))
            throw new FileNotFoundException(uri.toString());
        return new File(dir(getContext(), d), n);
    }

    @Override public boolean onCreate() { return true; }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        File f = fileFor(uri);
        int m = ParcelFileDescriptor.parseMode(mode);
        return ParcelFileDescriptor.open(f, m);
    }

    @Override
    public String getType(Uri uri) {
        String s = uri.getLastPathSegment();
        if (s == null) return null;
        if (s.endsWith(".jpg") || s.endsWith(".jpeg")) return "image/jpeg";
        if (s.endsWith(".png")) return "image/png";
        if (s.endsWith(".gif")) return "image/gif";
        return "application/octet-stream";
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String sel, String[] args, String sort) {
        File f;
        try { f = fileFor(uri); } catch (FileNotFoundException e) { return null; }
        String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
        MatrixCursor c = new MatrixCursor(cols);
        Object[] row = new Object[cols.length];
        for (int i = 0; i < cols.length; i++) {
            if (OpenableColumns.DISPLAY_NAME.equals(cols[i])) row[i] = f.getName();
            else if (OpenableColumns.SIZE.equals(cols[i])) row[i] = f.length();
        }
        c.addRow(row);
        return c;
    }

    @Override public Uri insert(Uri uri, ContentValues values) { return null; }
    @Override public int delete(Uri uri, String sel, String[] args) { return 0; }
    @Override public int update(Uri uri, ContentValues v, String sel, String[] args) { return 0; }
}
