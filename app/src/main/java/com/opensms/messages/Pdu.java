package com.opensms.messages;

import java.io.ByteArrayOutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Minimal MMS (OMA MMS 1.2 / WAP-230 WSP) PDU encoder and parser.
 * Written for this app after the structure of AOSP com.google.android.mms (Apache-2.0):
 * parses m-notification-ind and m-retrieve-conf, encodes m-send-req and m-notifyresp-ind.
 */
public final class Pdu {
    public static final int T_SEND_REQ = 0x80, T_SEND_CONF = 0x81, T_NOTIFICATION_IND = 0x82,
            T_NOTIFYRESP_IND = 0x83, T_RETRIEVE_CONF = 0x84, T_ACKNOWLEDGE_IND = 0x85, T_DELIVERY_IND = 0x86;

    static final String[] CONTENT_TYPES = {
            "*/*", "text/*", "text/html", "text/plain", "text/x-hdml", "text/x-ttml", "text/x-vCalendar",
            "text/x-vCard", "text/vnd.wap.wml", "text/vnd.wap.wmlscript", "text/vnd.wap.wta-event", "multipart/*",
            "multipart/mixed", "multipart/form-data", "multipart/byterantes", "multipart/alternative", "application/*",
            "application/java-vm", "application/x-www-form-urlencoded", "application/x-hdmlc", "application/vnd.wap.wmlc",
            "application/vnd.wap.wmlscriptc", "application/vnd.wap.wta-eventc", "application/vnd.wap.uaprof",
            "application/vnd.wap.wtls-ca-certificate", "application/vnd.wap.wtls-user-certificate",
            "application/x-x509-ca-cert", "application/x-x509-user-cert", "image/*", "image/gif", "image/jpeg",
            "image/tiff", "image/png", "image/vnd.wap.wbmp", "application/vnd.wap.multipart.*",
            "application/vnd.wap.multipart.mixed", "application/vnd.wap.multipart.form-data",
            "application/vnd.wap.multipart.byteranges", "application/vnd.wap.multipart.alternative", "application/xml",
            "text/xml", "application/vnd.wap.wbxml", "application/x-x968-cross-cert", "application/x-x968-ca-cert",
            "application/x-x968-user-cert", "text/vnd.wap.si", "application/vnd.wap.sic", "text/vnd.wap.sl",
            "application/vnd.wap.slc", "text/vnd.wap.co", "application/vnd.wap.coc", "application/vnd.wap.multipart.related",
            "application/vnd.wap.sia", "text/vnd.wap.connectivity-xml", "application/vnd.wap.connectivity-wbxml",
            "application/pkcs7-mime", "application/vnd.wap.hashed-certificate", "application/vnd.wap.signed-certificate",
            "application/vnd.wap.cert-response", "application/xhtml+xml", "application/wml+xml", "text/css",
            "application/vnd.wap.mms-message", "application/vnd.wap.rollover-certificate", "application/vnd.wap.locc+wbxml",
            "application/vnd.wap.loc+xml", "application/vnd.syncml.dm+wbxml", "application/vnd.syncml.dm+xml",
            "application/vnd.syncml.notification", "application/vnd.wap.xhtml+xml", "application/vnd.wv.csp.cir",
            "application/vnd.oma.dd+xml", "application/vnd.oma.drm.message", "application/vnd.oma.drm.content",
            "application/vnd.oma.drm.rights+xml", "application/vnd.oma.drm.rights+wbxml"};

    public static final class Part {
        public String contentType = "application/octet-stream";
        public String name, contentId, contentLocation;
        public int charset; // IANA MIBenum, 0 = unknown
        public byte[] data;

        public Part() {}
        public Part(String ct, String cid, String loc, byte[] data) {
            contentType = ct; contentId = cid; contentLocation = loc; name = loc; this.data = data;
        }
        public boolean isText() { return contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("text/plain"); }
        public boolean isSmil() { return contentType != null && contentType.toLowerCase(Locale.ROOT).contains("smil"); }
        public boolean isImage() { return contentType != null && contentType.toLowerCase(Locale.ROOT).startsWith("image/"); }
        public String text() { return decode(data, charset); }
    }

    public static final class Message {
        public int type;
        public String txId, from, subject, contentLocation, messageId, contentType;
        public final List<String> to = new ArrayList<>(), cc = new ArrayList<>();
        public long date, size, expiry;
        public final List<Part> parts = new ArrayList<>();
    }

    // =====================================================================================
    // Parsing
    // =====================================================================================

    private final byte[] b;
    private int p;

    private Pdu(byte[] data) { b = data; }

    public static Message parse(byte[] data) {
        if (data == null || data.length < 3) return null;
        try { return new Pdu(data).message(); } catch (Exception e) { return null; }
    }

    private int u8() { return b[p] & 0xFF; }

    private Message message() {
        Message m = new Message();
        boolean body = false;
        while (p < b.length && !body) {
            int field = u8();
            if (field < 0x80) { readText(); if (p < b.length) readText(); continue; } // application header
            p++;
            switch (field) {
                case 0x8C: m.type = b[p++] & 0xFF; break;
                case 0x98: m.txId = readText(); break;
                case 0x89: m.from = readFrom(); break;
                case 0x97: { String a = cleanAddr(readEncodedString()); if (a != null) m.to.add(a); break; }
                case 0x82: { String a = cleanAddr(readEncodedString()); if (a != null) m.cc.add(a); break; }
                case 0x96: m.subject = readEncodedString(); break;
                case 0x83: m.contentLocation = readText(); break;
                case 0x8B: m.messageId = readText(); break;
                case 0x85: m.date = readLongInt(); break;
                case 0x8E: m.size = readLongInt(); break;
                case 0x84: m.contentType = readContentType(null); body = true; break;
                default: skipValue();
            }
        }
        if (body && p < b.length) {
            String ct = m.contentType == null ? "" : m.contentType.toLowerCase(Locale.ROOT);
            if (ct.startsWith("application/vnd.wap.multipart") || ct.startsWith("multipart/")) multipart(m);
            else {
                Part single = new Part();
                single.contentType = m.contentType;
                single.data = Arrays.copyOfRange(b, p, b.length);
                m.parts.add(single);
            }
        }
        return m;
    }

    private void multipart(Message m) {
        long n = readUintvar();
        for (long i = 0; i < n && p < b.length; i++) {
            int hl = (int) readUintvar();
            int dl = (int) readUintvar();
            int hEnd = Math.min(b.length, p + hl);
            Part part = new Part();
            part.contentType = readContentType(part);
            while (p < hEnd) {
                int f = u8();
                if (f >= 0x80) {
                    p++;
                    int k = f & 0x7F;
                    if (k == 0x0E) part.contentLocation = readText();
                    else if (k == 0x40) part.contentId = readText();
                    else skipValue();
                } else {
                    String name = readText();
                    String val = p < hEnd ? readText() : "";
                    if ("content-id".equalsIgnoreCase(name)) part.contentId = val;
                    else if ("content-location".equalsIgnoreCase(name)) part.contentLocation = val;
                }
            }
            p = hEnd;
            int end = Math.min(b.length, p + dl);
            part.data = Arrays.copyOfRange(b, p, end);
            p = end;
            if (part.name == null) part.name = part.contentLocation;
            m.parts.add(part);
        }
    }

    private long readUintvar() {
        long r = 0;
        for (int i = 0; i < 5 && p < b.length; i++) {
            int x = b[p++] & 0xFF;
            r = (r << 7) | (x & 0x7F);
            if ((x & 0x80) == 0) break;
        }
        return r;
    }

    private int readValueLength() {
        int v = b[p++] & 0xFF;
        if (v < 31) return v;
        if (v == 31) return (int) readUintvar();
        p--; return 0;
    }

    private void skipValue() {
        if (p >= b.length) return;
        int v = u8();
        if (v <= 30) p += 1 + v;
        else if (v == 31) { p++; int len = (int) readUintvar(); p += len; }
        else if (v < 128) readText();
        else p++;
    }

    private String readText() {
        int start = p;
        while (p < b.length && b[p] != 0) p++;
        int end = p;
        if (p < b.length) p++; // skip NUL
        if (start < end && ((b[start] & 0xFF) == 0x7F || b[start] == '"')) start++;
        return new String(b, start, Math.max(0, end - start), StandardCharsets.UTF_8);
    }

    private long readLongInt() {
        int len = b[p++] & 0xFF;
        if (len > 8) { p--; skipValue(); return 0; }
        long r = 0;
        for (int i = 0; i < len && p < b.length; i++) r = (r << 8) | (b[p++] & 0xFF);
        return r;
    }

    private long readIntegerValue() {
        int v = u8();
        if (v >= 0x80) { p++; return v & 0x7F; }
        return readLongInt();
    }

    private String readEncodedString() {
        int v = u8();
        if (v <= 31) {
            int len = readValueLength();
            int end = Math.min(b.length, p + len);
            int charset = (int) readIntegerValue();
            int s = p, e = end;
            if (s < e && (b[s] & 0xFF) == 0x7F) s++;
            while (e > s && b[e - 1] == 0) e--;
            String r = decode(Arrays.copyOfRange(b, s, e), charset);
            p = end;
            return r;
        }
        return readText();
    }

    private String readFrom() {
        int len = readValueLength();
        int end = Math.min(b.length, p + len);
        String r = null;
        if (p < end && u8() == 0x80) { p++; r = cleanAddr(readEncodedString()); }
        p = end;
        return r;
    }

    private String readMedia() {
        int v = u8();
        if (v >= 0x80) { p++; return wellKnown(v & 0x7F); }
        if (v <= 30) return wellKnown((int) readLongInt());
        return readText();
    }

    /** Parses a Content-Type value; fills charset/name on the part if given. */
    private String readContentType(Part part) {
        int v = u8();
        if (v <= 31) {
            int len = readValueLength();
            int end = Math.min(b.length, p + len);
            String t = readMedia();
            while (p < end) readParam(part);
            p = end;
            return t;
        }
        if (v >= 0x80) { p++; return wellKnown(v & 0x7F); }
        return readText();
    }

    private void readParam(Part part) {
        int v = u8();
        int key;
        String keyName = null;
        if (v >= 0x80) { p++; key = v & 0x7F; }
        else if (v <= 30) key = (int) readLongInt();
        else { keyName = readText().toLowerCase(Locale.ROOT); key = -1; }
        if (p >= b.length) return;
        if (key == 0x01 || "charset".equals(keyName)) {
            int x = u8();
            if (x >= 0x80 || x <= 30) { int cs = (int) readIntegerValue(); if (part != null) part.charset = cs; }
            else { String cs = readText(); if (part != null) part.charset = mibFor(cs); }
        } else if (key == 0x05 || key == 0x06 || key == 0x17 || key == 0x18 || "name".equals(keyName) || "filename".equals(keyName)) {
            String n = readTextOrSkip();
            if (part != null && part.name == null) part.name = n;
        } else {
            int x = u8();
            if (x >= 0x80) p++;
            else if (x <= 30) readLongInt();
            else if (x == 31) skipValue();
            else readText();
        }
    }

    private String readTextOrSkip() {
        int x = u8();
        if (x >= 0x80) { p++; return null; }
        if (x <= 31) { skipValue(); return null; }
        return readText();
    }

    private static String wellKnown(int i) {
        return i >= 0 && i < CONTENT_TYPES.length ? CONTENT_TYPES[i] : "application/octet-stream";
    }

    private static int wellKnownIndex(String ct) {
        for (int i = 0; i < CONTENT_TYPES.length; i++) if (CONTENT_TYPES[i].equalsIgnoreCase(ct)) return i;
        return -1;
    }

    static String cleanAddr(String a) {
        if (a == null) return null;
        int i = a.indexOf("/TYPE=");
        if (i < 0) i = a.indexOf("/type=");
        if (i >= 0) a = a.substring(0, i);
        a = a.trim();
        if (a.isEmpty() || a.equalsIgnoreCase("insert-address-token")) return null;
        return a;
    }

    static int mibFor(String name) {
        if (name == null) return 0;
        switch (name.trim().toLowerCase(Locale.ROOT)) {
            case "utf-8": return 106;
            case "us-ascii": return 3;
            case "iso-8859-1": return 4;
            case "utf-16": return 1015;
            case "iso-10646-ucs-2": return 1000;
            default: return 0;
        }
    }

    public static String decode(byte[] data, int charset) {
        if (data == null) return "";
        Charset cs;
        switch (charset) {
            case 3: cs = StandardCharsets.US_ASCII; break;
            case 4: cs = StandardCharsets.ISO_8859_1; break;
            case 1000: cs = StandardCharsets.UTF_16BE; break;
            case 1013: cs = StandardCharsets.UTF_16BE; break;
            case 1014: cs = StandardCharsets.UTF_16LE; break;
            case 1015: cs = StandardCharsets.UTF_16; break;
            default: cs = StandardCharsets.UTF_8;
        }
        int len = data.length;
        while (len > 0 && data[len - 1] == 0 && cs == StandardCharsets.UTF_8) len--;
        return new String(data, 0, len, cs);
    }

    // =====================================================================================
    // Encoding
    // =====================================================================================

    private static void writeUintvar(ByteArrayOutputStream o, long v) {
        byte[] tmp = new byte[5];
        int i = 4;
        tmp[i] = (byte) (v & 0x7F);
        v >>>= 7;
        while (v > 0 && i > 0) { i--; tmp[i] = (byte) (0x80 | (v & 0x7F)); v >>>= 7; }
        o.write(tmp, i, 5 - i);
    }

    private static void writeValueLength(ByteArrayOutputStream o, int len) {
        if (len < 31) o.write(len);
        else { o.write(31); writeUintvar(o, len); }
    }

    private static void writeText(ByteArrayOutputStream o, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        if (bytes.length > 0 && (bytes[0] & 0xFF) >= 0x80) o.write(0x7F);
        o.write(bytes, 0, bytes.length);
        o.write(0);
    }

    private static void writeEncodedUtf8(ByteArrayOutputStream o, String s) {
        byte[] bytes = s.getBytes(StandardCharsets.UTF_8);
        boolean quote = bytes.length > 0 && (bytes[0] & 0xFF) >= 0x80;
        writeValueLength(o, 1 + (quote ? 1 : 0) + bytes.length + 1);
        o.write(0xEA); // charset utf-8 (106 | 0x80)
        if (quote) o.write(0x7F);
        o.write(bytes, 0, bytes.length);
        o.write(0);
    }

    private static void writeLongInt(ByteArrayOutputStream o, long v) {
        int n = 0;
        long t = v;
        do { n++; t >>>= 8; } while (t != 0 && n < 8);
        o.write(n);
        for (int i = n - 1; i >= 0; i--) o.write((int) ((v >>> (8 * i)) & 0xFF));
    }

    static String encAddr(String a) {
        if (a.contains("@")) return a;
        String d = Util.toAsciiDigits(a).replaceAll("[^0-9+]", "");
        return d + "/TYPE=PLMN";
    }

    private static void writePartContentType(ByteArrayOutputStream o, Part pt) {
        ByteArrayOutputStream ct = new ByteArrayOutputStream();
        int wk = wellKnownIndex(pt.contentType);
        if (wk >= 0) ct.write(0x80 | wk); else writeText(ct, pt.contentType);
        if (pt.isText() || pt.isSmil()) { ct.write(0x81); ct.write(0xEA); } // charset=utf-8
        if (pt.name != null) { ct.write(0x85); writeText(ct, pt.name); }
        writeValueLength(o, ct.size());
        byte[] x = ct.toByteArray();
        o.write(x, 0, x.length);
    }

    /** m-send-req (multipart/related with SMIL as start part). */
    public static byte[] encodeSendReq(List<String> to, String subject, List<Part> parts) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x8C); o.write(T_SEND_REQ);
        o.write(0x98); writeText(o, "T" + Long.toHexString(System.currentTimeMillis()) + Integer.toHexString((int) (Math.random() * 0xFFFF)));
        o.write(0x8D); o.write(0x92); // MMS 1.2
        o.write(0x85); writeLongInt(o, System.currentTimeMillis() / 1000);
        o.write(0x89); o.write(0x01); o.write(0x81); // From: insert-address-token
        for (String a : to) { o.write(0x97); writeText(o, encAddr(a)); }
        if (subject != null && !subject.isEmpty()) { o.write(0x96); writeEncodedUtf8(o, subject); }
        o.write(0x8A); o.write(0x80); // class personal
        o.write(0x8F); o.write(0x81); // priority normal
        o.write(0x86); o.write(0x81); // delivery report: no
        o.write(0x90); o.write(0x81); // read report: no
        // Content-Type: application/vnd.wap.multipart.related; start=<smil>; type=application/smil
        boolean hasSmil = false;
        for (Part pt : parts) if (pt.isSmil()) hasSmil = true;
        o.write(0x84);
        if (hasSmil) {
            ByteArrayOutputStream ct = new ByteArrayOutputStream();
            ct.write(0xB3);
            ct.write(0x8A); writeText(ct, "<smil>");
            ct.write(0x89); writeText(ct, "application/smil");
            writeValueLength(o, ct.size());
            byte[] x = ct.toByteArray();
            o.write(x, 0, x.length);
        } else {
            o.write(0xA3); // application/vnd.wap.multipart.mixed
        }
        writeUintvar(o, parts.size());
        for (Part pt : parts) {
            ByteArrayOutputStream h = new ByteArrayOutputStream();
            writePartContentType(h, pt);
            if (pt.contentId != null) {
                h.write(0xC0); h.write('"');
                byte[] cid = ("<" + pt.contentId + ">").getBytes(StandardCharsets.US_ASCII);
                h.write(cid, 0, cid.length);
                h.write(0);
            }
            if (pt.contentLocation != null) { h.write(0x8E); writeText(h, pt.contentLocation); }
            byte[] hb = h.toByteArray();
            byte[] data = pt.data == null ? new byte[0] : pt.data;
            writeUintvar(o, hb.length);
            writeUintvar(o, data.length);
            o.write(hb, 0, hb.length);
            o.write(data, 0, data.length);
        }
        return o.toByteArray();
    }

    /** m-notifyresp-ind with X-Mms-Status = Retrieved (acknowledges an auto-downloaded MMS). */
    public static byte[] encodeNotifyResp(String txId) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        o.write(0x8C); o.write(T_NOTIFYRESP_IND);
        o.write(0x98); writeText(o, txId == null ? "0" : txId);
        o.write(0x8D); o.write(0x92);
        o.write(0x95); o.write(0x81); // status retrieved
        return o.toByteArray();
    }

    /** Builds SMIL + parts for a picture/text MMS. */
    public static List<Part> buildParts(String text, byte[] jpeg) {
        List<Part> parts = new ArrayList<>();
        boolean hasText = text != null && !text.isEmpty();
        StringBuilder smil = new StringBuilder("<smil><head><layout><root-layout width=\"320px\" height=\"480px\"/>");
        if (jpeg != null) smil.append("<region id=\"Image\" left=\"0\" top=\"0\" width=\"320px\" height=\"320px\" fit=\"meet\"/>");
        if (hasText) smil.append("<region id=\"Text\" left=\"0\" top=\"320\" width=\"320px\" height=\"160px\" fit=\"meet\"/>");
        smil.append("</layout></head><body><par dur=\"5000ms\">");
        if (jpeg != null) smil.append("<img src=\"image000.jpg\" region=\"Image\"/>");
        if (hasText) smil.append("<text src=\"text000.txt\" region=\"Text\"/>");
        smil.append("</par></body></smil>");
        parts.add(new Part("application/smil", "smil", "smil.xml", smil.toString().getBytes(StandardCharsets.UTF_8)));
        if (jpeg != null) parts.add(new Part("image/jpeg", "image000", "image000.jpg", jpeg));
        if (hasText) {
            Part t = new Part("text/plain", "text000", "text000.txt", text.getBytes(StandardCharsets.UTF_8));
            t.charset = 106;
            parts.add(t);
        }
        return parts;
    }
}
