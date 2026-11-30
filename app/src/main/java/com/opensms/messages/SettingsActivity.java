package com.opensms.messages;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.widget.TextView;

/** iOS-style Messages settings. */
public class SettingsActivity extends Activity {
    private TextView defaultValue, keepValue, accentValue;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        final SharedPreferences sp = Util.prefs(this);
        Grouped g = new Grouped(this, getString(R.string.settings));

        g.section(getString(R.string.sec_general));
        defaultValue = g.value(getString(R.string.default_status), "", () -> {
            if (!Util.isDefault(this)) Util.requestDefault(this, 1);
        });
        g.value(getString(R.string.blocked_contacts), "", () -> startActivity(new Intent(this, BlockedActivity.class)));
        g.value(getString(R.string.recently_deleted), "", () -> startActivity(new Intent(this, RecentlyDeletedActivity.class)));

        g.section(getString(R.string.sec_appearance));
        accentValue = g.value(getString(R.string.bubble_color), "", this::chooseAccent);

        g.section(getString(R.string.sec_sms));
        g.toggle(getString(R.string.group_messaging), getString(R.string.group_messaging_sub), sp.getBoolean("group_mms", true),
                (v, on) -> sp.edit().putBoolean("group_mms", on).apply());
        g.toggle(getString(R.string.delivery_reports), null, sp.getBoolean("delivery_reports", true),
                (v, on) -> sp.edit().putBoolean("delivery_reports", on).apply());
        g.toggle(getString(R.string.show_subject), null, sp.getBoolean("show_subject", false),
                (v, on) -> sp.edit().putBoolean("show_subject", on).apply());
        g.toggle(getString(R.string.show_count), null, sp.getBoolean("show_count", true),
                (v, on) -> sp.edit().putBoolean("show_count", on).apply());

        g.section(getString(R.string.sec_filtering));
        g.toggle(getString(R.string.filter_unknown), getString(R.string.filter_unknown_sub), sp.getBoolean("filter_unknown", false),
                (v, on) -> sp.edit().putBoolean("filter_unknown", on).apply());
        g.toggle(getString(R.string.auto_junk), getString(R.string.auto_junk_sub), sp.getBoolean("autofilter", false),
                (v, on) -> sp.edit().putBoolean("autofilter", on).apply());

        g.section(getString(R.string.sec_history));
        keepValue = g.value(getString(R.string.keep_messages), "", this::chooseKeep);

        g.section(getString(R.string.sec_codes));
        g.toggle(getString(R.string.delete_codes), getString(R.string.delete_codes_sub), sp.getBoolean("delete_codes", false),
                (v, on) -> sp.edit().putBoolean("delete_codes", on).apply());

        g.footer(getString(R.string.about));
        setContentView(g.root);
    }

    private String keepLabel(int k) {
        return getString(k == 1 ? R.string.one_year : k == 2 ? R.string.thirty_days : R.string.forever);
    }

    private void chooseKeep() {
        final String[] opts = {getString(R.string.forever), getString(R.string.one_year), getString(R.string.thirty_days)};
        int cur = Util.prefs(this).getInt("keep", 0);
        new AlertDialog.Builder(this).setTitle(R.string.keep_messages).setSingleChoiceItems(opts, cur, (d, w) -> {
            d.dismiss();
            if (w == 0) { Util.prefs(this).edit().putInt("keep", 0).apply(); refresh(); return; }
            new AlertDialog.Builder(this).setMessage(getString(R.string.keep_confirm, opts[w]))
                    .setPositiveButton(R.string.delete, (d2, w2) -> {
                        Util.prefs(this).edit().putInt("keep", w).apply();
                        refresh();
                        final Context app = getApplicationContext();
                        Util.IO.execute(() -> Repo.applyRetention(app));
                    }).setNegativeButton(R.string.cancel, null).show();
        }).show();
    }

    private void chooseAccent() {
        final String[] opts = {getString(R.string.color_green), getString(R.string.color_blue)};
        new AlertDialog.Builder(this).setTitle(R.string.bubble_color)
                .setSingleChoiceItems(opts, Util.prefs(this).getInt("accent", 0), (d, w) -> {
                    Util.prefs(this).edit().putInt("accent", w).apply();
                    d.dismiss();
                    refresh();
                }).show();
    }

    private void refresh() {
        accentValue.setText(Util.prefs(this).getInt("accent", 0) == 1 ? R.string.color_blue : R.string.color_green);
        defaultValue.setText(Util.isDefault(this) ? R.string.yes_default : R.string.no_default);
        defaultValue.setTextColor(Util.isDefault(this) ? Ui.secondary(this) : Ui.red(this));
        keepValue.setText(keepLabel(Util.prefs(this).getInt("keep", 0)));
    }

    @Override protected void onResume() { super.onResume(); refresh(); }
}
