package com.opensms.messages;

import android.Manifest;
import android.app.Activity;
import android.app.role.RoleManager;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.BlockedNumberContract;
import android.provider.ContactsContract;
import android.provider.Telephony;
import android.telephony.PhoneNumberUtils;
import android.telephony.SmsManager;
import android.telephony.SubscriptionInfo;
import android.telephony.SubscriptionManager;
import android.text.format.DateUtils;
import android.util.LruCache;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Shared helpers: prefs, contacts, SIMs, junk, dates, one-time codes, default SMS role. */
public final class Util {
    private Util() {}

    /** All content-provider work runs on this single background thread. */
    public static final ExecutorService IO = Executors.newSingleThreadExecutor();
    /** Image decoding (contact photos, MMS pictures). */
    public static final ExecutorService IMG = Executors.newFixedThreadPool(2);
    /** Broadcast receivers (incoming SMS, send results) so they never wait behind UI loads. */
    public static final ExecutorService RX = Executors.newSingleThreadExecutor();
    /** Low-priority housekeeping, never blocks screen loading. */
    public static final ExecutorService BG = Executors.newSingleThreadExecutor();
    public static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final HashMap<String, String> nameCache = new HashMap<>();
    private static final HashMap<String, Long> contactIdCache = new HashMap<>();
    private static final HashSet<String> noPhoto = new HashSet<>();
    public static final LruCache<String, Bitmap> BITMAPS = new LruCache<String, Bitmap>(
            (int) Math.min(Runtime.getRuntime().maxMemory() / 8, 48L * 1024 * 1024)) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };

    public static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("opensms", Context.MODE_PRIVATE);
    }

    public static boolean has(Context c, String perm) {
        return c.checkSelfPermission(perm) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------------------------------------------------------------- numbers

    /** Last 10 digits, so +98912..., 0912... and 912... match. */
    public static String norm(String a) {
        if (a == null) return "";
        String d = digits(a);
        if (d.isEmpty()) return a.trim().toLowerCase(Locale.ROOT);
        return d.length() > 10 ? d.substring(d.length() - 10) : d;
    }

    /** ASCII digits only (Persian/Arabic digits converted). */
    public static String digits(String a) {
        if (a == null) return "";
        String s = toAsciiDigits(a);
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < s.length(); i++) { char ch = s.charAt(i); if (ch >= '0' && ch <= '9') b.append(ch); }
        return b.toString();
    }

    public static String toAsciiDigits(String s) {
        if (s == null) return null;
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch >= '\u06F0' && ch <= '\u06F9') ch = (char) ('0' + (ch - '\u06F0'));
            else if (ch >= '\u0660' && ch <= '\u0669') ch = (char) ('0' + (ch - '\u0660'));
            b.append(ch);
        }
        return b.toString();
    }

    public static boolean isPhoneLike(String a) {
        return a != null && a.matches("[+0-9\u06F0-\u06F9 ()\\-.]+") && digits(a).length() >= 3;
    }

    /** Formatted number wrapped in bidi isolates (safe inside RTL text). */
    public static String pretty(String a) {
        if (a == null) return "";
        if (!isPhoneLike(a)) return a;
        String f = null;
        try { f = PhoneNumberUtils.formatNumber(a, Locale.getDefault().getCountry().isEmpty() ? "IR" : Locale.getDefault().getCountry()); }
        catch (Exception ignored) { }
        return Ui.isolate(f != null ? f : a);
    }

    public static String joinAddrs(Collection<String> a) {
        StringBuilder b = new StringBuilder();
        for (String s : a) { if (b.length() > 0) b.append(','); b.append(s); }
        return b.toString();
    }

    public static List<String> splitAddrs(String s) {
        List<String> r = new ArrayList<>();
        if (s == null) return r;
        for (String p : s.split("[,;]")) { p = p.trim(); if (!p.isEmpty()) r.add(p); }
        return r;
    }

    // ---------------------------------------------------------------- default SMS app

    public static boolean isDefault(Context c) {
        try { return c.getPackageName().equals(Telephony.Sms.getDefaultSmsPackage(c)); }
        catch (Exception e) { return false; }
    }

    public static void requestDefault(Activity a, int code) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                RoleManager rm = a.getSystemService(RoleManager.class);
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS)) {
                    if (!rm.isRoleHeld(RoleManager.ROLE_SMS))
                        a.startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), code);
                    return;
                }
            }
            Intent i = new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT);
            i.putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, a.getPackageName());
            a.startActivityForResult(i, code);
        } catch (Exception e) {
            try { a.startActivity(new Intent(android.provider.Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); }
            catch (Exception ignored) { }
        }
    }

    // ---------------------------------------------------------------- SIM cards

    public static List<SubscriptionInfo> sims(Context c) {
        try {
            if (!has(c, Manifest.permission.READ_PHONE_STATE)) return new ArrayList<>();
            SubscriptionManager sm = c.getSystemService(SubscriptionManager.class);
            List<SubscriptionInfo> l = sm == null ? null : sm.getActiveSubscriptionInfoList();
            return l == null ? new ArrayList<>() : new ArrayList<>(l);
        } catch (Exception e) { return new ArrayList<>(); }
    }

    /** 1-based SIM slot for a subscription id, or 0 if unknown. */
    public static int simSlot(List<SubscriptionInfo> sims, int subId) {
        for (SubscriptionInfo s : sims) if (s.getSubscriptionId() == subId) return s.getSimSlotIndex() + 1;
        return 0;
    }

    public static String simLabel(Context c, SubscriptionInfo s) {
        String n = s.getDisplayName() == null ? "" : s.getDisplayName().toString();
        return c.getString(R.string.sim_n, s.getSimSlotIndex() + 1) + (n.isEmpty() ? "" : " \u00B7 " + n);
    }

    @SuppressWarnings("deprecation")
    public static int resolveSub(Context c, int subId) {
        if (subId >= 0) return subId;
        try {
            int d = Build.VERSION.SDK_INT >= 24 ? SubscriptionManager.getDefaultSmsSubscriptionId()
                    : SmsManager.getDefaultSmsSubscriptionId();
            if (d >= 0) return d;
        } catch (Exception ignored) { }
        List<SubscriptionInfo> l = sims(c);
        return l.isEmpty() ? -1 : l.get(0).getSubscriptionId();
    }

    @SuppressWarnings("deprecation")
    public static SmsManager smsManager(Context c, int subId) {
        if (Build.VERSION.SDK_INT >= 31) {
            SmsManager m = c.getSystemService(SmsManager.class);
            if (m == null) m = SmsManager.getDefault();
            return subId >= 0 ? m.createForSubscriptionId(subId) : m;
        }
        return subId >= 0 ? SmsManager.getSmsManagerForSubscriptionId(subId) : SmsManager.getDefault();
    }

    public static int preferredSim(Context c, String key) {
        int v = prefs(c).getInt("sim_" + key, -1);
        return v >= 0 ? v : prefs(c).getInt("sim_last", -1);
    }

    @SuppressWarnings("deprecation")
    public static Set<String> ownNumbers(Context c) {
        Set<String> r = new HashSet<>();
        try {
            for (SubscriptionInfo s : sims(c)) {
                String n = s.getNumber();
                if (n != null && digits(n).length() >= 6) r.add(norm(n));
            }
        } catch (Exception ignored) { }
        return r;
    }

    // ---------------------------------------------------------------- contacts

    // Whole phone book in memory: one query instead of one lookup per number.
    private static volatile HashMap<String, Object[]> contactDir;
    private static boolean contactObserver;

    private static HashMap<String, Object[]> dir(Context c) {
        HashMap<String, Object[]> d = contactDir;
        if (d != null) return d;
        synchronized (Util.class) {
            if (contactDir != null) return contactDir;
            d = new HashMap<>();
            if (has(c, Manifest.permission.READ_CONTACTS)) {
                try (Cursor cur = c.getContentResolver().query(ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                        new String[]{ContactsContract.CommonDataKinds.Phone.NUMBER,
                                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                                ContactsContract.CommonDataKinds.Phone.CONTACT_ID}, null, null, null)) {
                    if (cur != null) while (cur.moveToNext()) {
                        String num = cur.getString(0), name = cur.getString(1);
                        if (num == null || name == null || name.trim().isEmpty()) continue;
                        String k = norm(num);
                        if (!k.isEmpty() && !d.containsKey(k)) d.put(k, new Object[]{name, cur.getLong(2)});
                    }
                } catch (Exception ignored) { }
                if (!contactObserver) {
                    contactObserver = true;
                    try {
                        final Context app = c.getApplicationContext();
                        app.getContentResolver().registerContentObserver(ContactsContract.Contacts.CONTENT_URI, true,
                                new android.database.ContentObserver(new android.os.Handler(android.os.Looper.getMainLooper())) {
                                    @Override public void onChange(boolean self) { clearCache(); }
                                });
                    } catch (Exception ignored) { }
                }
            }
            contactDir = d;
            return d;
        }
    }

    public static String contactName(Context c, String address) {
        if (address == null) return "";
        synchronized (nameCache) { String n = nameCache.get(address); if (n != null) return n; }
        String name = pretty(address);
        long id = -1;
        if (has(c, Manifest.permission.READ_CONTACTS) && !address.isEmpty()) {
            Object[] hit = dir(c).get(norm(address));
            if (hit != null) { name = (String) hit[0]; id = (Long) hit[1]; }
            else if (norm(address).length() < 7) {
                // Short codes / alphanumeric senders: exact lookup (rare, cheap)
                try {
                    Uri uri = Uri.withAppendedPath(ContactsContract.PhoneLookup.CONTENT_FILTER_URI, Uri.encode(address));
                    try (Cursor cur = c.getContentResolver().query(uri,
                            new String[]{ContactsContract.PhoneLookup.DISPLAY_NAME, ContactsContract.PhoneLookup._ID},
                            null, null, null)) {
                        if (cur != null && cur.moveToFirst()) {
                            String n = cur.getString(0);
                            if (n != null && !n.trim().isEmpty()) name = n;
                            id = cur.getLong(1);
                        }
                    }
                } catch (Exception ignored) { }
            }
        }
        synchronized (nameCache) { nameCache.put(address, name); }
        synchronized (contactIdCache) { contactIdCache.put(address, id); }
        return name;
    }

    /** Name if cached, else formatted number (never touches the provider: safe on the main thread). */
    public static String cachedName(String address) {
        synchronized (nameCache) { String n = nameCache.get(address); if (n != null) return n; }
        return pretty(address);
    }

    public static long contactId(Context c, String address) {
        if (address == null) return -1;
        synchronized (contactIdCache) { Long v = contactIdCache.get(address); if (v != null) return v; }
        contactName(c, address);
        synchronized (contactIdCache) { Long v = contactIdCache.get(address); return v == null ? -1 : v; }
    }

    public static boolean isKnown(Context c, String address) { return contactId(c, address) >= 0; }

    public static String firstName(String name) {
        if (name == null) return "";
        if (name.startsWith("\u2068")) return name;
        int sp = name.indexOf(' ');
        return sp > 0 ? name.substring(0, sp) : name;
    }

    public static String groupName(Context c, List<String> addrs) {
        if (addrs == null || addrs.isEmpty()) return "";
        if (addrs.size() == 1) return contactName(c, addrs.get(0));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < addrs.size(); i++) {
            if (i > 0) b.append(", ");
            b.append(firstName(contactName(c, addrs.get(i))));
        }
        return b.toString();
    }

    /** Contact photo (cached). Call off the main thread. */
    public static Bitmap contactPhoto(Context c, String address) {
        if (address == null) return null;
        String key = "photo:" + norm(address);
        Bitmap b = BITMAPS.get(key);
        if (b != null) return b;
        synchronized (noPhoto) { if (noPhoto.contains(key)) return null; }
        long id = contactId(c, address);
        if (id >= 0) {
            try (InputStream in = ContactsContract.Contacts.openContactPhotoInputStream(c.getContentResolver(),
                    ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, id), true)) {
                if (in != null) {
                    BitmapFactory.Options o = new BitmapFactory.Options();
                    o.inSampleSize = 2;
                    b = BitmapFactory.decodeStream(in, null, o);
                }
            } catch (Exception ignored) { }
        }
        if (b != null) BITMAPS.put(key, b);
        else synchronized (noPhoto) { noPhoto.add(key); }
        return b;
    }

    public static void clearCache() {
        contactDir = null;
        synchronized (nameCache) { nameCache.clear(); }
        synchronized (contactIdCache) { contactIdCache.clear(); }
        synchronized (noPhoto) { noPhoto.clear(); }
    }

    public static String initials(String name) {
        if (name == null) return "";
        name = name.replace("\u2068", "").replace("\u2069", "").trim();
        if (name.isEmpty()) return "";
        char ch = name.charAt(0);
        if (ch == '+' || Character.isDigit(ch)) return "";
        String[] parts = name.split("\\s+");
        StringBuilder b = new StringBuilder();
        b.appendCodePoint(parts[0].codePointAt(0));
        if (parts.length > 1 && !parts[parts.length - 1].isEmpty() && Character.isLetter(parts[parts.length - 1].charAt(0)))
            b.appendCodePoint(parts[parts.length - 1].codePointAt(0));
        return b.toString().toUpperCase(Locale.getDefault());
    }

    // ---------------------------------------------------------------- junk / block

    public static Set<String> spamSet(Context c) {
        return new HashSet<>(prefs(c).getStringSet("spam", new HashSet<>()));
    }

    public static void setSpam(Context c, String address, boolean spam) {
        Set<String> s = spamSet(c);
        Set<String> ok = new HashSet<>(prefs(c).getStringSet("notspam", new HashSet<>()));
        if (spam) { s.add(norm(address)); ok.remove(norm(address)); }
        else { s.remove(norm(address)); ok.add(norm(address)); }
        prefs(c).edit().putStringSet("spam", s).putStringSet("notspam", ok).apply();
    }

    public static boolean autoFilter(Context c) { return prefs(c).getBoolean("autofilter", false); }

    /** Manual junk list plus (optionally) unknown Iranian advertising lines (1000/2000/3000/5000/9000…). */
    public static boolean isSpam(Context c, String address, Set<String> spam) {
        if (address == null) return false;
        String n = norm(address);
        if (spam.contains(n)) return true;
        if (!autoFilter(c)) return false;
        if (prefs(c).getStringSet("notspam", new HashSet<>()).contains(n)) return false;
        return isAdLine(address) && !isKnown(c, address);
    }

    public static boolean isAdLine(String address) {
        String d = digits(address);
        if (d.startsWith("0098")) d = d.substring(4);
        else if (d.startsWith("98") && d.length() > 10) d = d.substring(2);
        return d.length() >= 7 && (d.startsWith("1000") || d.startsWith("2000") || d.startsWith("3000")
                || d.startsWith("5000") || d.startsWith("9000"));
    }

    public static boolean block(Context c, String address) {
        try {
            if (Build.VERSION.SDK_INT >= 24 && BlockedNumberContract.canCurrentUserBlockNumbers(c)) {
                ContentValues v = new ContentValues();
                v.put(BlockedNumberContract.BlockedNumbers.COLUMN_ORIGINAL_NUMBER, address);
                c.getContentResolver().insert(BlockedNumberContract.BlockedNumbers.CONTENT_URI, v);
                return true;
            }
        } catch (Exception ignored) { }
        return false;
    }

    public static boolean unblock(Context c, String address) {
        try {
            if (Build.VERSION.SDK_INT >= 24) { BlockedNumberContract.unblock(c, address); return true; }
        } catch (Exception ignored) { }
        return false;
    }

    public static boolean isBlocked(Context c, String address) {
        try {
            if (Build.VERSION.SDK_INT >= 24 && address != null) return BlockedNumberContract.isBlocked(c, address);
        } catch (Exception ignored) { }
        return false;
    }

    // ---------------------------------------------------------------- dates

    private static boolean persianCalendar() {
        return Build.VERSION.SDK_INT >= 24 && "fa".equals(Locale.getDefault().getLanguage());
    }

    public static String fmt(String pattern, long t) {
        if (persianCalendar()) {
            try {
                android.icu.text.SimpleDateFormat f = new android.icu.text.SimpleDateFormat(pattern,
                        new android.icu.util.ULocale("fa_IR@calendar=persian"));
                return f.format(new Date(t));
            } catch (Exception ignored) { }
        }
        return new java.text.SimpleDateFormat(pattern, Locale.getDefault()).format(new Date(t));
    }

    public static String time(long t) { return fmt("HH:mm", t); }

    private static boolean sameYear(long t) {
        Calendar a = Calendar.getInstance(), b = Calendar.getInstance();
        b.setTimeInMillis(t);
        return a.get(Calendar.YEAR) == b.get(Calendar.YEAR);
    }

    /** Conversation list date. */
    public static String shortDate(Context c, long t) {
        if (DateUtils.isToday(t)) return time(t);
        if (DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS)) return c.getString(R.string.yesterday);
        if (System.currentTimeMillis() - t < 6 * DateUtils.DAY_IN_MILLIS) return fmt("EEEE", t);
        return fmt("yy/MM/dd", t);
    }

    /** Centered time header inside a chat, like iOS ("Today 14:05"). */
    public static String headerDate(Context c, long t) {
        if (DateUtils.isToday(t)) return c.getString(R.string.today) + " " + time(t);
        if (DateUtils.isToday(t + DateUtils.DAY_IN_MILLIS)) return c.getString(R.string.yesterday) + " " + time(t);
        if (System.currentTimeMillis() - t < 6 * DateUtils.DAY_IN_MILLIS) return fmt("EEEE", t) + " " + time(t);
        return fmt(sameYear(t) ? "EEE d MMM" : "EEE d MMM yyyy", t) + "  " + time(t);
    }

    public static String scheduleDate(Context c, long t) {
        if (DateUtils.isToday(t)) return c.getString(R.string.today) + " " + time(t);
        if (DateUtils.isToday(t - DateUtils.DAY_IN_MILLIS)) return fmt("EEEE", t) + " " + time(t);
        return fmt("EEE d MMM", t) + " " + time(t);
    }

    // ---------------------------------------------------------------- one-time codes

    private static final Pattern CODE_KEYWORDS = Pattern.compile(
            "(code|otp|password|passcode|pin\\b|verification|verify|token|کد|رمز|پین|تایید|تأیید|یکبار|یک بار|پویا|اعتبارسنجی)",
            Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    private static final Pattern CODE_NUM = Pattern.compile("(?<![0-9+/:.,])([0-9]{4,8})(?![0-9/:.,]?[0-9])");

    /** Returns a 4–8 digit one-time code if the message looks like a verification message. */
    public static String findCode(String body) {
        if (body == null || body.length() > 600) return null;
        String s = toAsciiDigits(body);
        Matcher k = CODE_KEYWORDS.matcher(s);
        List<Integer> kw = new ArrayList<>();
        while (k.find()) kw.add(k.start());
        if (kw.isEmpty()) return null;
        Matcher m = CODE_NUM.matcher(s);
        String best = null;
        int bestDist = Integer.MAX_VALUE;
        while (m.find()) {
            String num = m.group(1);
            // skip things that look like amounts ("500000 ریال") or years near the date
            String after = s.substring(m.end(), Math.min(s.length(), m.end() + 8));
            if (after.matches("(?s)\\s*(ریال|تومان|rial|toman|irr).*")) continue;
            for (int pos : kw) {
                int d = Math.abs(m.start() - pos);
                if (m.start() > pos) d = d / 2; // prefer numbers that follow the keyword
                if (d < bestDist) { bestDist = d; best = num; }
            }
        }
        return bestDist <= 120 ? best : null;
    }
}
