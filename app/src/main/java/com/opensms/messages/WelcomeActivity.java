package com.opensms.messages;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/** First-run screen: make Messages the default SMS app (required on Android 10+), then runtime permissions. */
public class WelcomeActivity extends Activity {
    static final int REQ_DEFAULT = 11, REQ_PERMS = 12;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.systemBars(this, Ui.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setBackgroundColor(Ui.bg(this));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 28);
        root.setPadding(p, Ui.dp(this, 56), p, Ui.dp(this, 24));
        sv.addView(root);

        ImageView icon = new ImageView(this);
        icon.setImageResource(R.mipmap.ic_launcher);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 88), Ui.dp(this, 88));
        ilp.gravity = Gravity.CENTER_HORIZONTAL;
        root.addView(icon, ilp);

        TextView title = Ui.text(this, 32, Ui.label(this), true);
        title.setText(R.string.welcome_title);
        title.setGravity(Gravity.CENTER);
        title.setPadding(0, Ui.dp(this, 20), 0, Ui.dp(this, 28));
        root.addView(title);

        feature(root, Icon.BUBBLE, R.string.welcome_f1_t, R.string.welcome_f1_s);
        feature(root, Icon.PIN, R.string.welcome_f2_t, R.string.welcome_f2_s);
        feature(root, Icon.CLOCK, R.string.welcome_f3_t, R.string.welcome_f3_s);

        TextView sub = Ui.text(this, 14, Ui.secondary(this), false);
        sub.setText(R.string.welcome_sub);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, 0, 1);
        root.addView(new android.view.View(this), sp);
        root.addView(sub);

        TextView btn = Ui.text(this, 17, Color.WHITE, true);
        btn.setText(R.string.set_default);
        btn.setGravity(Gravity.CENTER);
        btn.setBackground(Ui.pressable(this, Ui.accent(this), Ui.dp(this, 14)));
        btn.setOnClickListener(v -> {
            if (Util.isDefault(this)) askPermissions();
            else Util.requestDefault(this, REQ_DEFAULT);
        });
        root.addView(btn, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));

        TextView later = Ui.link(this, getString(R.string.not_now));
        later.setGravity(Gravity.CENTER);
        later.setOnClickListener(v -> finishToMain());
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 48));
        llp.topMargin = Ui.dp(this, 6);
        root.addView(later, llp);
        setContentView(sv);
    }

    private void feature(LinearLayout root, int iconType, int t, int s) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, 0, 0, Ui.dp(this, 22));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(this, iconType, Ui.accent(this), 32));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(Ui.dp(this, 40), Ui.dp(this, 40));
        ip.setMarginEnd(Ui.dp(this, 16));
        row.addView(iv, ip);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView a = Ui.text(this, 16, Ui.label(this), true);
        a.setText(t);
        TextView b = Ui.text(this, 15, Ui.secondary(this), false);
        b.setText(s);
        col.addView(a);
        col.addView(b);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(row);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DEFAULT) {
            if (Util.isDefault(this)) askPermissions();
            else new AlertDialog.Builder(this).setTitle(R.string.not_default_title).setMessage(R.string.not_default_msg)
                    .setPositiveButton(R.string.try_again, (d, w) -> Util.requestDefault(this, REQ_DEFAULT))
                    .setNegativeButton(R.string.not_now, (d, w) -> finishToMain()).show();
        }
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        String[] perms = {Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE};
        for (String s : perms) if (!Util.has(this, s)) need.add(s);
        if (Build.VERSION.SDK_INT >= 33 && !Util.has(this, Manifest.permission.POST_NOTIFICATIONS))
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        Util.prefs(this).edit().putBoolean("perms_asked", true).apply();
        if (need.isEmpty()) finishToMain();
        else requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) { finishToMain(); }

    private void finishToMain() {
        Util.prefs(this).edit().putBoolean("welcome_done", true).apply();
        Util.clearCache();
        startActivity(new Intent(this, MainActivity.class).putExtra("from_welcome", true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP));
        finish();
    }

    @Override public void onBackPressed() { finishToMain(); }
}
