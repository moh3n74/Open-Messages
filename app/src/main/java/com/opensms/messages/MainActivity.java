package com.opensms.messages;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Telephony;
import android.text.Editable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.view.Gravity;
import android.view.Menu;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Conversation list, styled like iOS Messages. */
public class MainActivity extends Activity {
    static final int REQ_DEFAULT = 2, REQ_PERMS = 3;
    static final int F_ALL = 0, F_KNOWN = 1, F_UNKNOWN = 2, F_UNREAD = 3, F_JUNK = 4;
    private static boolean welcomeShown;

    private int filter = F_ALL;
    private final List<Repo.Conv> all = new ArrayList<>();
    private final List<Object> items = new ArrayList<>();
    private List<Repo.Hit> hits = new ArrayList<>();
    private boolean editMode;
    private final Set<Long> selected = new HashSet<>();

    private SwipeListView list;
    private LinearLayout pinsHeader, pinsGrid, editBar;
    private TextView title, editBtn, empty, banner, editRead, editDelete;
    private EditText search;
    private ImageView clearSearch;
    private Adapter adapter;
    private int loadGen, searchGen;
    private boolean loadedOnce;
    private final Runnable loadRunnable = this::load;
    private final Runnable searchRunnable = this::runSearch;
    private final ContentObserver observer = new ContentObserver(Util.MAIN) {
        @Override public void onChange(boolean self) {
            Util.MAIN.removeCallbacks(loadRunnable);
            Util.MAIN.postDelayed(loadRunnable, 350);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!getIntent().getBooleanExtra("from_welcome", false) && !welcomeShown
                && (!Util.isDefault(this) || !Util.prefs(this).getBoolean("welcome_done", false))) {
            welcomeShown = true;
            startActivity(new Intent(this, WelcomeActivity.class));
            finish();
            return;
        }
        welcomeShown = true;
        Ui.systemBars(this, Ui.bg(this));
        Notifier.ensureChannels(this);
        buildUi();
        final Context app = getApplicationContext();
        Util.BG.execute(() -> Repo.maintenance(app, false));
        // Show the last known list instantly, then refresh in the background.
        List<Repo.Conv> snap = Snapshot.read(this);
        if (snap != null && all.isEmpty()) {
            all.addAll(snap);
            loadedOnce = true;
            rebuild();
        }
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.bg(this));
        int p = Ui.dp(this, 16);

        FrameLayout top = new FrameLayout(this);
        top.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), 0);
        editBtn = Ui.link(this, getString(R.string.edit));
        editBtn.setOnClickListener(this::onEditClicked);
        top.addView(editBtn, new FrameLayout.LayoutParams(-2, -1, Gravity.START | Gravity.CENTER_VERTICAL));
        LinearLayout right = new LinearLayout(this);
        right.setGravity(Gravity.CENTER_VERTICAL);
        ImageView filterBtn = iconButton(Icon.FILTER, 26);
        filterBtn.setOnClickListener(this::showFilters);
        right.addView(filterBtn, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        ImageView compose = iconButton(Icon.COMPOSE, 26);
        compose.setOnClickListener(v -> startActivity(new Intent(this, ChatActivity.class)));
        right.addView(compose, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        top.addView(right, new FrameLayout.LayoutParams(-2, -1, Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(top, new LinearLayout.LayoutParams(-1, Ui.dp(this, 48)));

        title = Ui.text(this, 34, Ui.label(this), true);
        title.setText(R.string.messages);
        title.setPadding(p, 0, p, Ui.dp(this, 6));
        root.addView(title);

        // Search field
        LinearLayout sbox = new LinearLayout(this);
        sbox.setGravity(Gravity.CENTER_VERTICAL);
        sbox.setBackground(Ui.round(Ui.fill(this), Ui.dp(this, 10)));
        sbox.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 6), 0);
        ImageView sicon = new ImageView(this);
        sicon.setImageDrawable(new Icon(this, Icon.SEARCH, Ui.secondary(this), 18));
        sbox.addView(sicon, new LinearLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22)));
        search = new EditText(this);
        search.setHint(R.string.search);
        search.setHintTextColor(Ui.secondary(this));
        search.setTextColor(Ui.label(this));
        search.setSingleLine(true);
        search.setTextSize(17);
        search.setBackground(null);
        search.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        search.setPadding(Ui.dp(this, 6), Ui.dp(this, 7), Ui.dp(this, 6), Ui.dp(this, 7));
        sbox.addView(search, new LinearLayout.LayoutParams(0, -2, 1));
        clearSearch = new ImageView(this);
        clearSearch.setImageDrawable(new Icon(this, Icon.CLOSE, Ui.secondary(this), 16));
        clearSearch.setVisibility(View.GONE);
        clearSearch.setOnClickListener(v -> { search.setText(""); hideKeyboard(); search.clearFocus(); });
        sbox.addView(clearSearch, new LinearLayout.LayoutParams(Ui.dp(this, 28), Ui.dp(this, 28)));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(p, 0, p, Ui.dp(this, 8));
        root.addView(sbox, slp);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable e) {
                clearSearch.setVisibility(e.length() > 0 ? View.VISIBLE : View.GONE);
                Util.MAIN.removeCallbacks(searchRunnable);
                if (e.toString().trim().isEmpty()) { hits = new ArrayList<>(); rebuild(); }
                else Util.MAIN.postDelayed(searchRunnable, 250);
            }
        });

        banner = Ui.text(this, 15, Color.WHITE, true);
        banner.setText(R.string.default_banner);
        banner.setGravity(Gravity.CENTER);
        banner.setPadding(p, Ui.dp(this, 12), p, Ui.dp(this, 12));
        banner.setBackground(Ui.pressable(this, Ui.blue(this), Ui.dp(this, 12)));
        banner.setOnClickListener(v -> Util.requestDefault(this, REQ_DEFAULT));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.setMargins(p, 0, p, Ui.dp(this, 8));
        root.addView(banner, blp);

        FrameLayout listWrap = new FrameLayout(this);
        list = new SwipeListView(this);
        list.setDivider(null);
        list.setSelector(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
        list.setCacheColorHint(Color.TRANSPARENT);
        pinsHeader = new LinearLayout(this);
        pinsHeader.setOrientation(LinearLayout.VERTICAL);
        pinsGrid = new LinearLayout(this);
        pinsGrid.setOrientation(LinearLayout.VERTICAL);
        pinsGrid.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 8));
        pinsHeader.addView(pinsGrid);
        list.addHeaderView(pinsHeader, null, false);
        adapter = new Adapter();
        list.setAdapter(adapter);
        list.setOnScrollListener(new android.widget.AbsListView.OnScrollListener() {
            public void onScrollStateChanged(android.widget.AbsListView v, int s) {
                if (s == SCROLL_STATE_TOUCH_SCROLL) { list.closeOpen(); if (search.hasFocus() && search.length() == 0) hideKeyboard(); }
            }
            public void onScroll(android.widget.AbsListView v, int a, int b2, int c) { }
        });
        listWrap.addView(list);
        empty = Ui.text(this, 17, Ui.secondary(this), false);
        empty.setGravity(Gravity.CENTER);
        empty.setVisibility(View.GONE);
        listWrap.addView(empty, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        root.addView(listWrap, new LinearLayout.LayoutParams(-1, 0, 1));

        editBar = new LinearLayout(this);
        editBar.setGravity(Gravity.CENTER_VERTICAL);
        editBar.setBackgroundColor(Ui.bar(this));
        editBar.setPadding(p, 0, p, 0);
        editRead = Ui.link(this, getString(R.string.read_all));
        editRead.setOnClickListener(v -> editMarkRead());
        editBar.addView(editRead);
        editBar.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        editDelete = Ui.link(this, getString(R.string.delete));
        editDelete.setOnClickListener(v -> editDelete());
        editBar.addView(editDelete);
        editBar.setVisibility(View.GONE);
        root.addView(editBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 50)));
        setContentView(root);
    }

    private ImageView iconButton(int type, int sizeDp) {
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(this, type, Ui.blue(this), sizeDp));
        iv.setScaleType(ImageView.ScaleType.CENTER);
        iv.setBackground(Ui.pressable(this, Color.TRANSPARENT, Ui.dp(this, 22)));
        return iv;
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) imm.hideSoftInputFromWindow(search.getWindowToken(), 0);
    }

    // ------------------------------------------------------------------ lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        if (list == null) return;
        banner.setVisibility(Util.isDefault(this) ? View.GONE : View.VISIBLE);
        try {
            getContentResolver().registerContentObserver(Uri.parse("content://mms-sms/"), true, observer);
            getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer);
            getContentResolver().registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer);
        } catch (Exception ignored) { }
        if (Util.isDefault(this) && !Util.prefs(this).getBoolean("perms_asked", false)) askPermissions();
        load();
    }

    @Override
    protected void onPause() {
        super.onPause();
        try { getContentResolver().unregisterContentObserver(observer); } catch (Exception ignored) { }
    }

    private void askPermissions() {
        Util.prefs(this).edit().putBoolean("perms_asked", true).apply();
        List<String> need = new ArrayList<>();
        for (String s : new String[]{Manifest.permission.READ_CONTACTS, Manifest.permission.READ_PHONE_STATE})
            if (!Util.has(this, s)) need.add(s);
        if (Build.VERSION.SDK_INT >= 33 && !Util.has(this, Manifest.permission.POST_NOTIFICATIONS))
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ_PERMS);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) { Util.clearCache(); load(); }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_DEFAULT) {
            banner.setVisibility(Util.isDefault(this) ? View.GONE : View.VISIBLE);
            if (Util.isDefault(this)) askPermissions();
            load();
        }
    }

    @Override
    public void onBackPressed() {
        if (editMode) { setEditMode(false); return; }
        if (search.length() > 0) { search.setText(""); return; }
        if (filter != F_ALL) { filter = F_ALL; rebuild(); return; }
        super.onBackPressed();
    }

    // ------------------------------------------------------------------ data

    private void load() {
        if (!Util.has(this, Manifest.permission.READ_SMS)) {
            all.clear(); rebuild(); return;
        }
        final int gen = ++loadGen;
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            List<Repo.Conv> res = Repo.loadThreads(app);
            Map<Long, AppDb.Meta> meta = AppDb.get(app).allMeta();
            Set<String> spam = Util.spamSet(app);
            for (Repo.Conv t : res) {
                t.name = Util.groupName(app, t.addrs);
                AppDb.Meta m = meta.get(t.id);
                if (m != null) {
                    t.pinned = m.pinned; t.pinOrder = m.pinOrder; t.muted = m.muted;
                    if (m.draft != null && !m.draft.trim().isEmpty()) { t.draft = m.draft; t.date = Math.max(t.date, m.draftDate); }
                }
                t.junk = t.addrs.size() == 1 && Util.isSpam(app, t.addrs.get(0), spam);
                boolean known = true;
                for (String a : t.addrs) if (!Util.isKnown(app, a)) { known = false; break; }
                t.known = known;
            }
            Collections.sort(res, (a, b2) -> Long.compare(b2.date, a.date));
            Snapshot.write(app, res);
            Util.MAIN.post(() -> {
                if (gen != loadGen || isFinishing()) return;
                all.clear();
                all.addAll(res);
                loadedOnce = true;
                rebuild();
            });
        });
    }

    private void runSearch() {
        final String q = search.getText().toString().trim();
        if (q.isEmpty()) return;
        final int gen = ++searchGen;
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            List<Repo.Hit> res = Repo.search(app, q);
            Util.MAIN.post(() -> {
                if (gen != searchGen || isFinishing()) return;
                hits = res;
                rebuild();
            });
        });
    }

    private boolean inFilter(Repo.Conv t) {
        switch (filter) {
            case F_KNOWN: return !t.junk && t.known;
            case F_UNKNOWN: return !t.junk && !t.known;
            case F_UNREAD: return !t.junk && t.unread;
            case F_JUNK: return t.junk;
            default:
                if (t.junk) return false;
                if (Util.prefs(this).getBoolean("filter_unknown", false) && !t.known) return false;
                return true;
        }
    }

    private void rebuild() {
        items.clear();
        String q = search.getText().toString().trim();
        int[] titles = {R.string.messages, R.string.known_senders, R.string.unknown_senders, R.string.unread_messages, R.string.junk};
        title.setText(titles[filter]);
        List<Repo.Conv> pins = new ArrayList<>();
        if (!q.isEmpty()) {
            String ql = Util.toAsciiDigits(q).toLowerCase(Locale.getDefault());
            List<Repo.Conv> convs = new ArrayList<>();
            Map<Long, Repo.Conv> byId = new HashMap<>();
            for (Repo.Conv t : all) {
                byId.put(t.id, t);
                String hay = (t.name + " " + Util.joinAddrs(t.addrs)).toLowerCase(Locale.getDefault());
                if (hay.contains(ql) || Util.toAsciiDigits(hay).contains(ql)) convs.add(t);
            }
            if (!convs.isEmpty()) { items.add(getString(R.string.conversations)); items.addAll(convs); }
            List<Repo.Hit> hs = new ArrayList<>();
            for (Repo.Hit h : hits) if (byId.containsKey(h.threadId)) hs.add(h);
            if (!hs.isEmpty()) { items.add(getString(R.string.messages)); items.addAll(hs); }
            empty.setText(R.string.no_results);
        } else {
            for (Repo.Conv t : all) {
                if (!inFilter(t)) continue;
                if (filter == F_ALL && t.pinned && !editMode) pins.add(t);
                else items.add(t);
            }
            empty.setText(R.string.no_messages);
        }
        Collections.sort(pins, (a, b) -> Long.compare(a.pinOrder, b.pinOrder));
        buildPins(pins);
        empty.setVisibility(loadedOnce && items.isEmpty() && pins.isEmpty() ? View.VISIBLE : View.GONE);
        editRead.setText(selected.isEmpty() ? R.string.read_all : R.string.read_short);
        editDelete.setEnabled(!selected.isEmpty());
        editDelete.setAlpha(selected.isEmpty() ? 0.4f : 1f);
        adapter.notifyDataSetChanged();
    }

    // ------------------------------------------------------------------ pins

    private void buildPins(List<Repo.Conv> pins) {
        pinsGrid.removeAllViews();
        pinsGrid.setVisibility(pins.isEmpty() ? View.GONE : View.VISIBLE);
        LinearLayout row = null;
        for (int i = 0; i < pins.size(); i++) {
            if (i % 3 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                pinsGrid.addView(row, new LinearLayout.LayoutParams(-1, -2));
            }
            row.addView(pinCell(pins.get(i)), new LinearLayout.LayoutParams(0, -2, 1));
        }
        if (row != null) while (row.getChildCount() < 3) row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
    }

    private View pinCell(final Repo.Conv t) {
        LinearLayout cell = new LinearLayout(this);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setGravity(Gravity.CENTER_HORIZONTAL);
        cell.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        cell.setBackground(Ui.pressable(this, Color.TRANSPARENT, Ui.dp(this, 12)));
        FrameLayout fr = new FrameLayout(this);
        AvatarView av = new AvatarView(this);
        av.bind(t.addrs, t.name);
        int s = Ui.dp(this, 76);
        fr.addView(av, new FrameLayout.LayoutParams(s, s, Gravity.CENTER));
        if (t.unread) {
            View dot = new View(this);
            dot.setBackground(Ui.circle(Ui.blue(this)));
            int d = Ui.dp(this, 16);
            FrameLayout.LayoutParams dl = new FrameLayout.LayoutParams(d, d, Gravity.TOP | Gravity.START);
            fr.addView(dot, dl);
        }
        if (t.muted) {
            ImageView mi = new ImageView(this);
            mi.setImageDrawable(new Icon(this, Icon.BELL_SLASH, Ui.secondary(this), 14));
            mi.setBackground(Ui.circle(Ui.bg(this)));
            mi.setScaleType(ImageView.ScaleType.CENTER);
            int d = Ui.dp(this, 22);
            fr.addView(mi, new FrameLayout.LayoutParams(d, d, Gravity.BOTTOM | Gravity.END));
        }
        cell.addView(fr, new LinearLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 80)));
        TextView name = Ui.text(this, 12, Ui.secondary(this), false);
        name.setText(t.addrs.size() > 1 ? t.name : Util.firstName(t.name));
        name.setGravity(Gravity.CENTER);
        Ui.ellipsize(name, 1);
        name.setPadding(Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4), 0);
        cell.addView(name, new LinearLayout.LayoutParams(-1, -2));
        cell.setOnClickListener(v -> open(t));
        cell.setOnLongClickListener(v -> { showMenu(t); return true; });
        return cell;
    }

    // ------------------------------------------------------------------ actions

    private void open(Repo.Conv t) {
        Intent i = new Intent(this, ChatActivity.class);
        i.putExtra("thread_id", t.id);
        i.putExtra("address", Util.joinAddrs(t.addrs));
        startActivity(i);
    }

    private void onEditClicked(View anchor) {
        if (editMode) { setEditMode(false); return; }
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        m.add(0, 1, 0, R.string.select_messages);
        m.add(0, 2, 1, R.string.recently_deleted);
        m.add(0, 3, 2, R.string.settings);
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 1) setEditMode(true);
            else if (it.getItemId() == 2) startActivity(new Intent(this, RecentlyDeletedActivity.class));
            else startActivity(new Intent(this, SettingsActivity.class));
            return true;
        });
        pm.show();
    }

    private void setEditMode(boolean on) {
        editMode = on;
        selected.clear();
        list.closeOpen();
        list.swipeEnabled = !on;
        editBtn.setText(on ? R.string.done : R.string.edit);
        editBar.setVisibility(on ? View.VISIBLE : View.GONE);
        rebuild();
    }

    private void showFilters(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        int[] labels = {R.string.all_messages, R.string.known_senders, R.string.unknown_senders, R.string.unread_messages, R.string.junk};
        for (int i = 0; i < labels.length; i++) {
            m.add(0, i, i, labels[i]).setCheckable(true).setChecked(filter == i);
        }
        m.setGroupCheckable(0, true, true);
        m.add(1, 10, 10, R.string.recently_deleted);
        pm.setOnMenuItemClickListener(it -> {
            if (it.getItemId() == 10) { startActivity(new Intent(this, RecentlyDeletedActivity.class)); return true; }
            filter = it.getItemId();
            if (editMode) setEditMode(false); else rebuild();
            list.setSelection(0);
            return true;
        });
        pm.show();
    }

    private boolean requireDefault() {
        if (Util.isDefault(this)) return true;
        new AlertDialog.Builder(this).setTitle(R.string.not_default_title).setMessage(R.string.not_default_msg)
                .setPositiveButton(R.string.set_default, (d, w) -> Util.requestDefault(this, REQ_DEFAULT))
                .setNegativeButton(R.string.cancel, null).show();
        return false;
    }

    private void showMenu(final Repo.Conv t) {
        final List<String> labels = new ArrayList<>();
        final List<Runnable> acts = new ArrayList<>();
        labels.add(getString(t.pinned ? R.string.unpin : R.string.pin));
        acts.add(() -> setPinned(t, !t.pinned));
        labels.add(getString(t.muted ? R.string.show_alerts : R.string.hide_alerts));
        acts.add(() -> setMuted(t, !t.muted));
        labels.add(getString(t.unread ? R.string.mark_read : R.string.mark_unread));
        acts.add(() -> setRead(t, t.unread));
        if (t.addrs.size() == 1) {
            labels.add(getString(t.junk ? R.string.not_junk : R.string.report_junk));
            acts.add(() -> setJunk(t, !t.junk));
            labels.add(getString(R.string.block));
            acts.add(() -> confirmBlock(t));
        }
        labels.add(getString(R.string.delete));
        acts.add(() -> confirmDelete(Collections.singletonList(t)));
        new AlertDialog.Builder(this).setTitle(t.name)
                .setItems(labels.toArray(new String[0]), (d, w) -> acts.get(w).run()).show();
    }

    private void setPinned(Repo.Conv t, boolean on) {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> { AppDb.get(app).setPinned(t.id, on); Util.MAIN.post(this::load); });
    }

    private void setMuted(Repo.Conv t, boolean on) {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> { AppDb.get(app).setMuted(t.id, on); if (on) Notifier.cancel(app, t.id); Util.MAIN.post(this::load); });
    }

    private void setRead(Repo.Conv t, boolean read) {
        if (!requireDefault()) return;
        t.unread = !read;
        adapter.notifyDataSetChanged();
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            if (read) { Repo.markRead(app, t.id); Notifier.cancel(app, t.id); } else Repo.markUnread(app, t.id);
            Util.MAIN.post(this::load);
        });
    }

    private void setJunk(Repo.Conv t, boolean junk) {
        for (String a : t.addrs) Util.setSpam(this, a, junk);
        Toast.makeText(this, junk ? R.string.junk_reported : R.string.moved_to_messages, Toast.LENGTH_SHORT).show();
        load();
    }

    private void confirmBlock(final Repo.Conv t) {
        new AlertDialog.Builder(this).setTitle(getString(R.string.block_q, t.name)).setMessage(R.string.block_msg)
                .setPositiveButton(R.string.block, (d, w) -> {
                    if (!requireDefault()) return;
                    final Context app = getApplicationContext();
                    Util.IO.execute(() -> {
                        boolean ok = true;
                        for (String a : t.addrs) ok &= Util.block(app, a);
                        final boolean fok = ok;
                        Util.MAIN.post(() -> Toast.makeText(this, fok ? R.string.blocked_done : R.string.need_default, Toast.LENGTH_SHORT).show());
                    });
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void confirmDelete(final List<Repo.Conv> convs) {
        if (convs.isEmpty()) return;
        if (!requireDefault()) return;
        new AlertDialog.Builder(this).setTitle(R.string.delete_conv_q).setMessage(R.string.delete_conv_msg)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    final Context app = getApplicationContext();
                    Set<Long> ids = new HashSet<>();
                    for (Repo.Conv t : convs) ids.add(t.id);
                    for (int i = all.size() - 1; i >= 0; i--) if (ids.contains(all.get(i).id)) all.remove(i);
                    rebuild();
                    Util.IO.execute(() -> {
                        for (Repo.Conv t : convs) { Repo.softDeleteThread(app, t.id); Notifier.cancel(app, t.id); }
                        Util.MAIN.post(this::load);
                    });
                    if (editMode) setEditMode(false);
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void editMarkRead() {
        if (!requireDefault()) return;
        final List<Long> ids = new ArrayList<>();
        for (Repo.Conv t : all) if (t.unread && (selected.isEmpty() || selected.contains(t.id))) ids.add(t.id);
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            for (Long id : ids) { Repo.markRead(app, id); Notifier.cancel(app, id); }
            Util.MAIN.post(this::load);
        });
        setEditMode(false);
    }

    private void editDelete() {
        List<Repo.Conv> l = new ArrayList<>();
        for (Repo.Conv t : all) if (selected.contains(t.id)) l.add(t);
        confirmDelete(l);
    }

    // ------------------------------------------------------------------ adapter

    private CharSequence highlight(String text, String q) {
        if (text == null) return "";
        String one = text.replace('\n', ' ');
        SpannableString s = new SpannableString(one);
        if (q.isEmpty()) return s;
        String lower = one.toLowerCase(Locale.getDefault()), ql = q.toLowerCase(Locale.getDefault());
        int i = lower.indexOf(ql);
        if (i >= 0) {
            if (i > 40) { // keep the match visible
                String cut = "\u2026" + one.substring(i - 20);
                return highlight(cut, q);
            }
            s.setSpan(new StyleSpan(Typeface.BOLD), i, i + ql.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            s.setSpan(new ForegroundColorSpan(Ui.label(this)), i, i + ql.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return s;
    }

    class Adapter extends BaseAdapter {
        public int getCount() { return items.size(); }
        public Object getItem(int i) { return items.get(i); }
        public long getItemId(int i) { return i; }
        public int getViewTypeCount() { return 3; }
        public int getItemViewType(int i) {
            Object o = items.get(i);
            return o instanceof Repo.Conv ? 0 : o instanceof String ? 1 : 2;
        }
        public boolean areAllItemsEnabled() { return false; }
        public boolean isEnabled(int i) { return false; }

        public View getView(int pos, View convert, ViewGroup parent) {
            Object o = items.get(pos);
            if (o instanceof Repo.Conv) {
                ConvRow r = convert instanceof ConvRow ? (ConvRow) convert : new ConvRow();
                r.bind((Repo.Conv) o);
                return r;
            }
            if (o instanceof String) {
                TextView t = convert instanceof TextView ? (TextView) convert : Ui.text(MainActivity.this, 20, Ui.label(MainActivity.this), true);
                t.setPadding(Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 14), Ui.dp(MainActivity.this, 16), Ui.dp(MainActivity.this, 6));
                t.setText((String) o);
                return t;
            }
            HitRow h = convert instanceof HitRow ? (HitRow) convert : new HitRow();
            h.bind((Repo.Hit) o);
            return h;
        }
    }

    class ConvRow extends SwipeRow {
        final FrameLayout mark;
        final View dot;
        final ImageView check;
        final AvatarView avatar;
        final TextView name, date, snippet;
        final ImageView muteIcon;
        Repo.Conv conv;

        ConvRow() {
            super(MainActivity.this);
            Context c = getContext();
            fg.setBackgroundColor(Ui.bg(c));
            LinearLayout row = new LinearLayout(c);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.pressable(c, Ui.bg(c), 0));
            mark = new FrameLayout(c);
            dot = new View(c);
            dot.setBackground(Ui.circle(Ui.blue(c)));
            int ds = Ui.dp(c, 10);
            mark.addView(dot, new FrameLayout.LayoutParams(ds, ds, Gravity.CENTER));
            check = new ImageView(c);
            check.setScaleType(ImageView.ScaleType.CENTER);
            int cs = Ui.dp(c, 22);
            mark.addView(check, new FrameLayout.LayoutParams(cs, cs, Gravity.CENTER));
            row.addView(mark, new LinearLayout.LayoutParams(Ui.dp(c, 26), -1));
            avatar = new AvatarView(c);
            int as = Ui.dp(c, 50);
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(as, as);
            alp.setMarginEnd(Ui.dp(c, 12));
            row.addView(avatar, alp);

            LinearLayout col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setPadding(0, Ui.dp(c, 10), 0, 0);
            LinearLayout l1 = new LinearLayout(c);
            l1.setGravity(Gravity.CENTER_VERTICAL);
            name = Ui.text(c, 17, Ui.label(c), true);
            Ui.ellipsize(name, 1);
            name.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
            l1.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            muteIcon = new ImageView(c);
            muteIcon.setImageDrawable(new Icon(c, Icon.BELL_SLASH, Ui.secondary(c), 14));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16));
            mlp.setMarginStart(Ui.dp(c, 4));
            l1.addView(muteIcon, mlp);
            date = Ui.text(c, 15, Ui.secondary(c), false);
            date.setMaxLines(1);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
            dlp.setMarginStart(Ui.dp(c, 6));
            l1.addView(date, dlp);
            ImageView chev = new ImageView(c);
            chev.setImageDrawable(new Icon(c, Icon.CHEVRON_RIGHT, Ui.tertiary(c), 14));
            if (Ui.rtl(c)) chev.setScaleX(-1);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(c, 16), Ui.dp(c, 16));
            clp.setMarginStart(Ui.dp(c, 2));
            clp.setMarginEnd(Ui.dp(c, 12));
            l1.addView(chev, clp);
            col.addView(l1, new LinearLayout.LayoutParams(-1, -2));
            snippet = Ui.text(c, 15, Ui.secondary(c), false);
            Ui.ellipsize(snippet, 2);
            snippet.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
            snippet.setPadding(0, 0, Ui.dp(c, 16), 0);
            LinearLayout.LayoutParams snp = new LinearLayout.LayoutParams(-1, -2);
            snp.bottomMargin = Ui.dp(c, 10);
            col.addView(snippet, snp);
            View sep = new View(c);
            sep.setBackgroundColor(Ui.separator(c));
            col.addView(sep, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(c, 0.5f))));
            row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
            fg.addView(row, new FrameLayout.LayoutParams(-1, -2));

            row.setOnClickListener(v -> {
                if (isOpen()) { close(); list.closeOpen(); return; }
                if (conv == null) return;
                if (editMode) {
                    if (!selected.remove(conv.id)) selected.add(conv.id);
                    rebuild();
                } else open(conv);
            });
            row.setOnLongClickListener(v -> { if (conv != null && !editMode) showMenu(conv); return true; });
            fullSwipe = left -> {
                if (conv == null) return;
                if (left) setRead(conv, conv.unread); else confirmDelete(Collections.singletonList(conv));
            };
        }

        void bind(Repo.Conv t) {
            conv = t;
            reset();
            Context c = getContext();
            clearActions();
            addAction(true, getString(t.unread ? R.string.read_short : R.string.unread_short), Ui.blue(c),
                    new Icon(c, Icon.BUBBLE, Color.WHITE, 22), v -> setRead(t, t.unread));
            addAction(false, getString(t.muted ? R.string.show_alerts : R.string.hide_alerts), Ui.indigo(c),
                    new Icon(c, Icon.BELL_SLASH, Color.WHITE, 22), v -> setMuted(t, !t.muted));
            addAction(false, getString(R.string.delete), Ui.red(c),
                    new Icon(c, Icon.TRASH, Color.WHITE, 22), v -> confirmDelete(Collections.singletonList(t)));
            if (editMode) {
                dot.setVisibility(GONE);
                check.setVisibility(VISIBLE);
                boolean sel = selected.contains(t.id);
                android.graphics.drawable.GradientDrawable g = Ui.circle(sel ? Ui.blue(c) : Color.TRANSPARENT);
                if (!sel) g.setStroke(Ui.dp(c, 1.5f), Ui.tertiary(c));
                check.setBackground(g);
                check.setImageDrawable(sel ? new Icon(c, Icon.CHECK, Color.WHITE, 14) : null);
            } else {
                check.setVisibility(GONE);
                dot.setVisibility(t.unread ? VISIBLE : INVISIBLE);
            }
            avatar.bind(t.addrs, t.name);
            name.setText(t.name);
            muteIcon.setVisibility(t.muted ? VISIBLE : GONE);
            date.setText(Util.shortDate(c, t.date));
            if (t.draft != null) {
                SpannableString s = new SpannableString(getString(R.string.draft) + "  " + t.draft.replace('\n', ' '));
                s.setSpan(new ForegroundColorSpan(Ui.red(c)), 0, getString(R.string.draft).length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                snippet.setText(s);
            } else {
                snippet.setText(TextUtils.isEmpty(t.snippet) ? "" : t.snippet.replace('\n', ' '));
            }
        }
    }

    class HitRow extends LinearLayout {
        final AvatarView avatar;
        final TextView name, date, body;
        Repo.Hit hit;

        HitRow() {
            super(MainActivity.this);
            Context c = getContext();
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(Ui.dp(c, 16), Ui.dp(c, 8), Ui.dp(c, 16), Ui.dp(c, 8));
            setBackground(Ui.pressable(c, Ui.bg(c), 0));
            avatar = new AvatarView(c);
            int as = Ui.dp(c, 40);
            LayoutParams alp = new LayoutParams(as, as);
            alp.setMarginEnd(Ui.dp(c, 12));
            addView(avatar, alp);
            LinearLayout col = new LinearLayout(c);
            col.setOrientation(VERTICAL);
            LinearLayout l1 = new LinearLayout(c);
            name = Ui.text(c, 16, Ui.label(c), true);
            Ui.ellipsize(name, 1);
            l1.addView(name, new LayoutParams(0, -2, 1));
            date = Ui.text(c, 14, Ui.secondary(c), false);
            l1.addView(date);
            col.addView(l1);
            body = Ui.text(c, 15, Ui.secondary(c), false);
            Ui.ellipsize(body, 2);
            body.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
            col.addView(body);
            addView(col, new LayoutParams(0, -2, 1));
            setOnClickListener(v -> {
                if (hit == null) return;
                Repo.Conv t = null;
                for (Repo.Conv x : all) if (x.id == hit.threadId) t = x;
                if (t == null) return;
                Intent i = new Intent(MainActivity.this, ChatActivity.class);
                i.putExtra("thread_id", t.id);
                i.putExtra("address", Util.joinAddrs(t.addrs));
                i.putExtra("focus_date", hit.date);
                startActivity(i);
            });
        }

        void bind(Repo.Hit h) {
            hit = h;
            Repo.Conv t = null;
            for (Repo.Conv x : all) if (x.id == h.threadId) { t = x; break; }
            if (t != null) { avatar.bind(t.addrs, t.name); name.setText(t.name); }
            date.setText(Util.shortDate(getContext(), h.date));
            body.setText(highlight(h.body, search.getText().toString().trim()));
        }
    }
}
