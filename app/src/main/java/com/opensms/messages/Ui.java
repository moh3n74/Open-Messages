package com.opensms.messages;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

/** iOS palette (light + dark) and small view helpers. */
public final class Ui {
    private Ui() {}

    public static boolean dark(Context c) {
        return (c.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    public static boolean rtl(Context c) {
        return c.getResources().getConfiguration().getLayoutDirection() == View.LAYOUT_DIRECTION_RTL;
    }

    private static int pick(Context c, String light, String dark) {
        return Color.parseColor(dark(c) ? dark : light);
    }

    public static int bg(Context c) { return pick(c, "#FFFFFF", "#000000"); }
    public static int groupedBg(Context c) { return pick(c, "#F2F2F7", "#000000"); }
    public static int cell(Context c) { return pick(c, "#FFFFFF", "#1C1C1E"); }
    public static int cellPressed(Context c) { return pick(c, "#D1D1D6", "#3A3A3C"); }
    public static int label(Context c) { return pick(c, "#000000", "#FFFFFF"); }
    public static int secondary(Context c) { return pick(c, "#8E8E93", "#8D8D93"); }
    public static int tertiary(Context c) { return pick(c, "#C7C7CC", "#48484A"); }
    public static int separator(Context c) { return pick(c, "#C6C6C8", "#38383A"); }
    public static int incoming(Context c) { return pick(c, "#E9E9EB", "#262629"); }
    public static int green(Context c) { return pick(c, "#34C759", "#30D158"); }
    /** Sent-bubble / accent colour chosen in Settings (Green like iOS SMS, or Blue like iMessage). */
    public static int accent(Context c) { return Util.prefs(c).getInt("accent", 0) == 1 ? blue(c) : green(c); }
    public static int blue(Context c) { return pick(c, "#007AFF", "#0A84FF"); }
    public static int red(Context c) { return pick(c, "#FF3B30", "#FF453A"); }
    public static int indigo(Context c) { return pick(c, "#5856D6", "#5E5CE6"); }
    public static int orange(Context c) { return pick(c, "#FF9500", "#FF9F0A"); }
    public static int fill(Context c) { return pick(c, "#EEEEEF", "#1C1C1E"); }
    public static int bar(Context c) { return pick(c, "#F7F7F7", "#121212"); }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static void systemBars(Activity a, int color) {
        Window w = a.getWindow();
        w.setStatusBarColor(color);
        w.setNavigationBarColor(color);
        int flags = w.getDecorView().getSystemUiVisibility();
        if (!dark(a)) {
            flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        } else {
            flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (Build.VERSION.SDK_INT >= 26) flags &= ~View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
        }
        w.getDecorView().setSystemUiVisibility(flags);
    }

    public static GradientDrawable round(int color, float radiusPx) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(radiusPx);
        return d;
    }

    public static GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    /** Background with touch feedback. */
    public static Drawable pressable(Context c, int color, float radiusPx) {
        Drawable content = radiusPx > 0 ? round(color, radiusPx) : new ColorDrawable(color);
        Drawable mask = round(Color.WHITE, Math.max(radiusPx, 0.01f));
        int press = dark(c) ? 0x33FFFFFF : 0x22000000;
        return new RippleDrawable(ColorStateList.valueOf(press), content, mask);
    }

    public static TextView text(Context c, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    public static TextView link(Context c, String s) {
        TextView t = text(c, 17, blue(c), false);
        t.setText(s);
        t.setGravity(Gravity.CENTER_VERTICAL);
        t.setPadding(dp(c, 8), dp(c, 8), dp(c, 8), dp(c, 8));
        t.setBackground(pressable(c, Color.TRANSPARENT, dp(c, 8)));
        return t;
    }

    public static View separator(Context c, int insetStartDp) {
        View v = new View(c);
        v.setBackgroundColor(separator(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(c, 0.5f)));
        lp.setMarginStart(dp(c, insetStartDp));
        v.setLayoutParams(lp);
        return v;
    }

    public static void ellipsize(TextView t, int lines) {
        t.setMaxLines(lines);
        t.setEllipsize(TextUtils.TruncateAt.END);
    }

    /** Wraps a phone number in Unicode first-strong isolates so it renders correctly in RTL text. */
    public static String isolate(String s) {
        if (s == null) return "";
        return "\u2068" + s + "\u2069";
    }
}
