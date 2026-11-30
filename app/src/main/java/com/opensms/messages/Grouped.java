package com.opensms.messages;

import android.app.Activity;
import android.graphics.Color;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;

/** iOS "inset grouped" table builder for settings-like screens. */
public class Grouped {
    public final Activity a;
    public final LinearLayout root, body;
    private LinearLayout section;

    public Grouped(Activity a, String title) {
        this.a = a;
        Ui.systemBars(a, Ui.groupedBg(a));
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.groupedBg(a));
        FrameLayout bar = new FrameLayout(a);
        ImageView back = new ImageView(a);
        back.setImageDrawable(new Icon(a, Icon.CHEVRON_LEFT, Ui.blue(a), 26));
        back.setScaleType(ImageView.ScaleType.CENTER);
        if (Ui.rtl(a)) back.setScaleX(-1);
        back.setBackground(Ui.pressable(a, Color.TRANSPARENT, Ui.dp(a, 22)));
        back.setOnClickListener(v -> a.finish());
        bar.addView(back, new FrameLayout.LayoutParams(Ui.dp(a, 48), Ui.dp(a, 48), Gravity.START | Gravity.CENTER_VERTICAL));
        TextView t = Ui.text(a, 17, Ui.label(a), true);
        t.setText(title);
        t.setMaxLines(1);
        bar.addView(t, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(a, 48)));
        ScrollView sv = new ScrollView(a);
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(a, 16), 0, Ui.dp(a, 16), Ui.dp(a, 32));
        sv.addView(body);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
    }

    public Grouped section(String header) {
        if (header != null) {
            TextView h = Ui.text(a, 13, Ui.secondary(a), false);
            h.setText(header);
            h.setPadding(Ui.dp(a, 16), Ui.dp(a, 22), Ui.dp(a, 16), Ui.dp(a, 6));
            body.addView(h);
        } else {
            View sp = new View(a);
            body.addView(sp, new LinearLayout.LayoutParams(-1, Ui.dp(a, 22)));
        }
        section = new LinearLayout(a);
        section.setOrientation(LinearLayout.VERTICAL);
        section.setBackground(Ui.round(Ui.cell(a), Ui.dp(a, 10)));
        section.setClipToOutline(true);
        body.addView(section, new LinearLayout.LayoutParams(-1, -2));
        return this;
    }

    public void footer(String text) {
        TextView f = Ui.text(a, 13, Ui.secondary(a), false);
        f.setText(text);
        f.setPadding(Ui.dp(a, 16), Ui.dp(a, 6), Ui.dp(a, 16), 0);
        body.addView(f);
    }

    private LinearLayout row() {
        if (section.getChildCount() > 0) section.addView(Ui.separator(a, 16));
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(Ui.dp(a, 46));
        r.setPadding(Ui.dp(a, 16), Ui.dp(a, 8), Ui.dp(a, 12), Ui.dp(a, 8));
        section.addView(r, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private LinearLayout labels(LinearLayout r, String title, String sub, int color) {
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView t = Ui.text(a, 17, color, false);
        t.setText(title);
        col.addView(t);
        if (sub != null) {
            TextView s = Ui.text(a, 13, Ui.secondary(a), false);
            s.setText(sub);
            col.addView(s);
        }
        r.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        return col;
    }

    public Switch toggle(String title, String sub, boolean value, Switch.OnCheckedChangeListener l) {
        LinearLayout r = row();
        labels(r, title, sub, Ui.label(a));
        Switch sw = new Switch(a);
        sw.setChecked(value);
        sw.setOnCheckedChangeListener(l);
        r.addView(sw);
        r.setOnClickListener(v -> sw.toggle());
        return sw;
    }

    public TextView value(String title, String value, Runnable onClick) {
        LinearLayout r = row();
        labels(r, title, null, Ui.label(a));
        TextView v = Ui.text(a, 17, Ui.secondary(a), false);
        v.setText(value);
        r.addView(v);
        if (onClick != null) {
            ImageView chev = new ImageView(a);
            chev.setImageDrawable(new Icon(a, Icon.CHEVRON_RIGHT, Ui.tertiary(a), 14));
            if (Ui.rtl(a)) chev.setScaleX(-1);
            r.addView(chev, new LinearLayout.LayoutParams(Ui.dp(a, 18), Ui.dp(a, 18)));
            r.setBackground(Ui.pressable(a, Color.TRANSPARENT, 0));
            r.setOnClickListener(x -> onClick.run());
        }
        return v;
    }

    public TextView action(String title, int color, Runnable onClick) {
        LinearLayout r = row();
        TextView t = Ui.text(a, 17, color, false);
        t.setText(title);
        r.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        r.setBackground(Ui.pressable(a, Color.TRANSPARENT, 0));
        r.setOnClickListener(x -> onClick.run());
        return t;
    }

    public LinearLayout custom(View v) {
        LinearLayout r = row();
        r.addView(v, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }
}
