package com.opensms.messages;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** iOS / Google Messages reaction texts ("Loved “hi”", "Reacted 😂 to “hi”") ⇄ emoji badges. */
public final class Tapback {
    private Tapback() {}

    public static final String[] EMOJIS = {"\u2764\uFE0F", "\uD83D\uDC4D", "\uD83D\uDC4E", "\uD83D\uDE02", "\u203C\uFE0F", "\u2753"};
    private static final String[] VERBS = {"Loved", "Liked", "Disliked", "Laughed at", "Emphasized", "Questioned"};
    private static final String[] NOUNS = {"a heart", "a like", "a dislike", "a laugh", "an exclamation", "a question mark"};

    public static final class Parsed {
        public String emoji;
        public String quoted; // null when the target is an image
        public boolean removal;
        public boolean image;
    }

    private static final String Q_OPEN = "[\u201C\"\u201E\u00AB]";
    private static final String Q_CLOSE = "[\u201D\"\u201C\u00BB]";
    private static final Pattern IOS = Pattern.compile("^(Loved|Liked|Disliked|Laughed at|Emphasized|Questioned) " + Q_OPEN + "(.*)" + Q_CLOSE + "$", Pattern.DOTALL);
    private static final Pattern IOS_IMG = Pattern.compile("^(Loved|Liked|Disliked|Laughed at|Emphasized|Questioned) an? (image|photo|picture|attachment|video)$");
    private static final Pattern IOS_RM = Pattern.compile("^Removed (a heart|a like|a dislike|a laugh|an exclamation|a question mark) from " + Q_OPEN + "(.*)" + Q_CLOSE + "$", Pattern.DOTALL);
    private static final Pattern G = Pattern.compile("^Reacted (\\S{1,12}) to " + Q_OPEN + "(.*)" + Q_CLOSE + "$", Pattern.DOTALL);
    private static final Pattern G_IMG = Pattern.compile("^Reacted (\\S{1,12}) to an? (image|photo|picture|attachment|video)$");
    private static final Pattern G_RM = Pattern.compile("^Removed (\\S{1,12}) from " + Q_OPEN + "(.*)" + Q_CLOSE + "$", Pattern.DOTALL);

    private static int idx(String[] arr, String s) {
        for (int i = 0; i < arr.length; i++) if (arr[i].equals(s)) return i;
        return -1;
    }

    public static Parsed parse(String body) {
        if (body == null || body.length() < 8) return null;
        String s = body.trim().replace("\u200E", "").replace("\u200F", "");
        Matcher m;
        Parsed p = new Parsed();
        if ((m = IOS.matcher(s)).matches()) { p.emoji = EMOJIS[idx(VERBS, m.group(1))]; p.quoted = m.group(2); return p; }
        if ((m = IOS_IMG.matcher(s)).matches()) { p.emoji = EMOJIS[idx(VERBS, m.group(1))]; p.image = true; return p; }
        if ((m = IOS_RM.matcher(s)).matches()) { p.emoji = EMOJIS[idx(NOUNS, m.group(1))]; p.quoted = m.group(2); p.removal = true; return p; }
        if ((m = G.matcher(s)).matches() && isEmoji(m.group(1))) { p.emoji = m.group(1); p.quoted = m.group(2); return p; }
        if ((m = G_IMG.matcher(s)).matches() && isEmoji(m.group(1))) { p.emoji = m.group(1); p.image = true; return p; }
        if ((m = G_RM.matcher(s)).matches() && isEmoji(m.group(1))) { p.emoji = m.group(1); p.quoted = m.group(2); p.removal = true; return p; }
        return null;
    }

    private static boolean isEmoji(String s) {
        if (s == null || s.isEmpty()) return false;
        int cp = s.codePointAt(0);
        return cp > 0x2000 && !Character.isLetterOrDigit(cp);
    }

    /** Text sent over SMS, iOS-compatible. */
    public static String format(String emoji, String targetBody, boolean image, boolean removal) {
        int i = idx(EMOJIS, emoji);
        if (i < 0) i = 0;
        if (removal) return image ? "Removed " + NOUNS[i] + " from an image" : "Removed " + NOUNS[i] + " from \u201C" + targetBody + "\u201D";
        return image ? VERBS[i] + " an image" : VERBS[i] + " \u201C" + targetBody + "\u201D";
    }

    private static String normalize(String s) {
        if (s == null) return "";
        return s.replace("\u200E", "").replace("\u200F", "").replaceAll("\\s+", " ").trim();
    }

    /** Whether a reaction's quoted text refers to the given message body (handles "…" truncation). */
    public static boolean matches(String quoted, String body) {
        String q = normalize(quoted), b = normalize(body);
        if (q.isEmpty() || b.isEmpty()) return false;
        if (q.equals(b)) return true;
        if (q.endsWith("\u2026") || q.endsWith("...")) {
            String pre = q.endsWith("...") ? q.substring(0, q.length() - 3) : q.substring(0, q.length() - 1);
            pre = pre.trim();
            return pre.length() >= 3 && b.startsWith(pre);
        }
        return false;
    }
}
