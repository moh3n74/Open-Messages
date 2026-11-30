package com.opensms.messages;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.DatePickerDialog;
import android.app.Dialog;
import android.app.TimePickerDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Telephony;
import android.telephony.SmsMessage;
import android.telephony.SubscriptionInfo;
import android.text.Editable;
import android.text.InputType;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.method.LinkMovementMethod;
import android.text.style.StyleSpan;
import android.text.util.Linkify;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.Window;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.AbsListView;
import android.widget.AutoCompleteTextView;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.Filter;
import android.widget.Filterable;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** A conversation (or New Message) with iOS-style bubbles, tapbacks, replies, MMS, Send Later and dual SIM. */
public class ChatActivity extends Activity {
    static final int REQ_DEFAULT = 21, REQ_PICK = 22, REQ_CAMERA = 23, REQ_CONTACT = 24, REQ_DETAILS = 25;
    /** Thread currently on screen (no notification for it). */
    public static volatile long visibleThread = -1;

    private long threadId = -1;
    private final List<String> recipients = new ArrayList<>();
    private final List<String[]> pending = new ArrayList<>(); // New Message chips: {address, label}
    private boolean newMode;

    private final List<Repo.Msg> raw = new ArrayList<>();
    private final List<Object> rows = new ArrayList<>();
    private List<AppDb.Scheduled> scheduled = new ArrayList<>();
    private boolean hasMore, loadingMore, firstLoad = true;
    private long focusDate;
    private String flashKey, lastOutKey;
    private int loadGen;

    private Repo.Msg replyTo;
    private File attachment;
    private File cameraFile;
    private int subId = -1;
    private List<SubscriptionInfo> sims = new ArrayList<>();
    private boolean selecting;
    private final Set<String> selectedKeys = new HashSet<>();

    // views
    private AvatarView headAvatar;
    private TextView headName, headSub, headRight, simChip, counter, replyText, selectCount;
    private LinearLayout headCenter, toRow, replyBar, composer, selectBar, attachBar;
    private FlowLayout chips;
    private AutoCompleteTextView toField;
    private ChatListView list;
    private MsgAdapter adapter;
    private EditText input, subjectField;
    private ImageView sendBtn, attachThumb;
    private int bubbleMax;

    private final Runnable loadRunnable = () -> load(false);
    private final ContentObserver observer = new ContentObserver(Util.MAIN) {
        @Override public void onChange(boolean self) {
            Util.MAIN.removeCallbacks(loadRunnable);
            Util.MAIN.postDelayed(loadRunnable, 250);
        }
    };

    // ====================================================================== setup

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.systemBars(this, Ui.bar(this));
        getWindow().getDecorView().setBackgroundColor(Ui.bg(this));
        bubbleMax = (int) (getResources().getDisplayMetrics().widthPixels * 0.74f);

        Intent it = getIntent();
        threadId = it.getLongExtra("thread_id", -1);
        focusDate = it.getLongExtra("focus_date", 0);
        String addr = it.getStringExtra("address");
        String prefill = null;
        Uri data = it.getData();
        if (data != null && addr == null && data.getScheme() != null && data.getScheme().matches("smsto|sms|mmsto|mms")) {
            String ssp = data.getSchemeSpecificPart();
            if (ssp != null) {
                int q = ssp.indexOf('?');
                addr = q >= 0 ? ssp.substring(0, q) : ssp;
                if (q >= 0) {
                    for (String kv : ssp.substring(q + 1).split("&"))
                        if (kv.startsWith("body=")) prefill = Uri.decode(kv.substring(5));
                }
            }
        }
        if (addr != null) for (String a : Util.splitAddrs(addr.replace(" ", ""))) recipients.add(a);
        if (it.hasExtra("sms_body")) prefill = it.getStringExtra("sms_body");
        else if (it.hasExtra(Intent.EXTRA_TEXT)) prefill = it.getStringExtra(Intent.EXTRA_TEXT);
        if (it.hasExtra("forward_text")) prefill = it.getStringExtra("forward_text");
        newMode = threadId < 0 && recipients.isEmpty();

        setContentView(buildUi());
        if (prefill != null) input.setText(prefill);

        Uri stream = it.getParcelableExtra(Intent.EXTRA_STREAM);
        if (stream != null) attachImage(stream);
        String fwdImage = it.getStringExtra("forward_image");
        if (fwdImage != null) attachImage(Uri.fromFile(new File(fwdImage)));

        refreshHeader();
        resolveThread();
    }

    private void resolveThread() {
        final Context app = getApplicationContext();
        final long tid0 = threadId;
        final List<String> rec0 = new ArrayList<>(recipients);
        if (newMode) { setupSims(); return; }
        Util.IO.execute(() -> {
            long tid = tid0;
            List<String> rec = rec0;
            if (tid < 0 && !rec.isEmpty()) {
                try { tid = Telephony.Threads.getOrCreateThreadId(app, new LinkedHashSet<>(rec)); } catch (Exception ignored) { }
            }
            if (tid >= 0) {
                List<String> fromThread = Repo.recipients(app, tid);
                if (!fromThread.isEmpty()) rec = fromThread;
            }
            for (String a : rec) Util.contactName(app, a);
            final String draft = tid >= 0 ? AppDb.get(app).meta(tid).draft : null;
            final long ftid = tid;
            final List<String> frec = rec;
            Util.MAIN.post(() -> {
                if (isFinishing()) return;
                threadId = ftid;
                recipients.clear();
                recipients.addAll(frec);
                if (draft != null && input.length() == 0) { input.setText(draft); input.setSelection(input.length()); }
                visibleThread = threadId;
                refreshHeader();
                setupSims();
                load(true);
            });
        });
    }

    private View buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Ui.bg(this));

        // ---- header
        FrameLayout header = new FrameLayout(this);
        header.setBackgroundColor(Ui.bar(this));
        ImageView back = new ImageView(this);
        back.setImageDrawable(new Icon(this, Icon.CHEVRON_LEFT, Ui.blue(this), 26));
        back.setScaleType(ImageView.ScaleType.CENTER);
        if (Ui.rtl(this)) back.setScaleX(-1);
        back.setBackground(Ui.pressable(this, Color.TRANSPARENT, Ui.dp(this, 22)));
        back.setOnClickListener(v -> onBackPressed());
        header.addView(back, new FrameLayout.LayoutParams(Ui.dp(this, 48), Ui.dp(this, 48), Gravity.START | Gravity.CENTER_VERTICAL));
        headCenter = new LinearLayout(this);
        headCenter.setOrientation(LinearLayout.VERTICAL);
        headCenter.setGravity(Gravity.CENTER_HORIZONTAL);
        headAvatar = new AvatarView(this);
        headCenter.addView(headAvatar, new LinearLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42)));
        headName = Ui.text(this, 12, Ui.label(this), false);
        headName.setGravity(Gravity.CENTER);
        headName.setMaxLines(1);
        headName.setEllipsize(android.text.TextUtils.TruncateAt.END);
        headName.setPadding(0, Ui.dp(this, 2), 0, 0);
        headCenter.addView(headName, new LinearLayout.LayoutParams(-2, -2));
        headSub = Ui.text(this, 11, Ui.secondary(this), false);
        headSub.setGravity(Gravity.CENTER);
        headSub.setVisibility(View.GONE);
        headCenter.addView(headSub, new LinearLayout.LayoutParams(-2, -2));
        headCenter.setOnClickListener(v -> openDetails());
        FrameLayout.LayoutParams cp = new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER);
        cp.topMargin = Ui.dp(this, 4); cp.bottomMargin = Ui.dp(this, 4);
        cp.leftMargin = Ui.dp(this, 64); cp.rightMargin = Ui.dp(this, 64);
        header.addView(headCenter, cp);
        headRight = Ui.link(this, getString(R.string.cancel));
        headRight.setVisibility(View.GONE);
        headRight.setOnClickListener(v -> { if (selecting) setSelecting(false); else finish(); });
        header.addView(headRight, new FrameLayout.LayoutParams(-2, -2, Gravity.END | Gravity.CENTER_VERTICAL));
        root.addView(header, new LinearLayout.LayoutParams(-1, -2));
        View hs = new View(this);
        hs.setBackgroundColor(Ui.separator(this));
        root.addView(hs, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 0.5f))));

        // ---- To: row (new message)
        toRow = new LinearLayout(this);
        toRow.setGravity(Gravity.CENTER_VERTICAL);
        toRow.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 4), Ui.dp(this, 4));
        TextView toLabel = Ui.text(this, 16, Ui.secondary(this), false);
        toLabel.setText(R.string.to);
        toRow.addView(toLabel);
        chips = new FlowLayout(this);
        chips.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), 0, Ui.dp(this, 4));
        toField = new AutoCompleteTextView(this);
        toField.setHint(R.string.enter_name_number);
        toField.setHintTextColor(Ui.tertiary(this));
        toField.setTextColor(Ui.label(this));
        toField.setBackground(null);
        toField.setTextSize(16);
        toField.setSingleLine(true);
        toField.setThreshold(1);
        toField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        toField.setImeOptions(EditorInfo.IME_ACTION_NEXT);
        toField.setPadding(Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6));
        toField.setDropDownBackgroundDrawable(new ColorDrawable(Ui.cell(this)));
        final ContactAdapter ca = new ContactAdapter();
        toField.setAdapter(ca);
        toField.setOnItemClickListener((p, v, pos, id) -> {
            String[] e = ca.getItem(pos);
            addChip(e[1], e[0]);
            toField.setText("");
        });
        toField.setOnEditorActionListener((v, a, e) -> { commitTyped(); input.requestFocus(); return true; });
        toField.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable e) {
                String s = e.toString();
                if (s.endsWith(",") || s.endsWith(";") || s.endsWith("\u060C")) commitTyped();
            }
        });
        toField.setOnKeyListener((v, code, ev) -> {
            if (code == KeyEvent.KEYCODE_DEL && ev.getAction() == KeyEvent.ACTION_DOWN && toField.length() == 0 && !pending.isEmpty()) {
                pending.remove(pending.size() - 1);
                renderChips();
                return true;
            }
            return false;
        });
        chips.addView(toField, new ViewGroup.MarginLayoutParams(-1, -2));
        toRow.addView(chips, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView addContact = new ImageView(this);
        addContact.setImageDrawable(new Icon(this, Icon.PLUS, Ui.blue(this), 22));
        addContact.setScaleType(ImageView.ScaleType.CENTER);
        GradientDrawable acg = Ui.circle(Color.TRANSPARENT);
        acg.setStroke(Ui.dp(this, 1.5f), Ui.blue(this));
        addContact.setBackground(acg);
        addContact.setOnClickListener(v -> {
            try { startActivityForResult(new Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI), REQ_CONTACT); }
            catch (Exception e) { Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show(); }
        });
        LinearLayout.LayoutParams aclp = new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        aclp.setMargins(Ui.dp(this, 6), 0, Ui.dp(this, 10), 0);
        toRow.addView(addContact, aclp);
        root.addView(toRow, new LinearLayout.LayoutParams(-1, -2));

        // ---- messages
        list = new ChatListView(this);
        list.setDivider(null);
        list.setSelector(new ColorDrawable(Color.TRANSPARENT));
        list.setStackFromBottom(true);
        list.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_NORMAL);
        list.setClipToPadding(false);
        list.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        list.setCacheColorHint(Color.TRANSPARENT);
        adapter = new MsgAdapter();
        list.setAdapter(adapter);
        list.listener = off -> {
            for (int i = 0; i < list.getChildCount(); i++) {
                View ch = list.getChildAt(i);
                if (ch instanceof MsgRow) ((MsgRow) ch).applyReveal(off);
            }
        };
        list.setOnScrollListener(new AbsListView.OnScrollListener() {
            public void onScrollStateChanged(AbsListView v, int s) {
                if (s == SCROLL_STATE_TOUCH_SCROLL) hideKeyboardIfScrollingUp();
            }
            public void onScroll(AbsListView v, int first, int visible, int total) {
                if (!firstLoad && first <= 2 && hasMore && !loadingMore && total > 0) loadMore();
            }
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));

        // ---- SIM chip
        simChip = Ui.text(this, 13, Ui.blue(this), false);
        simChip.setPadding(Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4));
        simChip.setBackground(Ui.pressable(this, Ui.fill(this), Ui.dp(this, 12)));
        simChip.setOnClickListener(v -> pickSim());
        simChip.setVisibility(View.GONE);
        LinearLayout.LayoutParams scp = new LinearLayout.LayoutParams(-2, -2);
        scp.setMargins(Ui.dp(this, 56), Ui.dp(this, 4), 0, 0);
        scp.gravity = Gravity.START;
        root.addView(simChip, scp);

        // ---- reply bar
        replyBar = new LinearLayout(this);
        replyBar.setGravity(Gravity.CENTER_VERTICAL);
        replyBar.setPadding(Ui.dp(this, 16), Ui.dp(this, 6), Ui.dp(this, 8), 0);
        View rline = new View(this);
        rline.setBackgroundColor(Ui.accent(this));
        replyBar.addView(rline, new LinearLayout.LayoutParams(Ui.dp(this, 3), Ui.dp(this, 34)));
        LinearLayout rcol = new LinearLayout(this);
        rcol.setOrientation(LinearLayout.VERTICAL);
        rcol.setPadding(Ui.dp(this, 8), 0, 0, 0);
        TextView rt = Ui.text(this, 12, Ui.accent(this), true);
        rt.setText(R.string.replying_to);
        rcol.addView(rt);
        replyText = Ui.text(this, 14, Ui.secondary(this), false);
        Ui.ellipsize(replyText, 1);
        rcol.addView(replyText);
        replyBar.addView(rcol, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView rclose = new ImageView(this);
        rclose.setImageDrawable(new Icon(this, Icon.CLOSE, Ui.secondary(this), 18));
        rclose.setScaleType(ImageView.ScaleType.CENTER);
        rclose.setOnClickListener(v -> setReply(null));
        replyBar.addView(rclose, new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36)));
        replyBar.setVisibility(View.GONE);
        root.addView(replyBar, new LinearLayout.LayoutParams(-1, -2));

        // ---- attachment preview
        attachBar = new LinearLayout(this);
        attachBar.setPadding(Ui.dp(this, 56), Ui.dp(this, 6), Ui.dp(this, 8), 0);
        attachBar.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout af = new FrameLayout(this);
        attachThumb = new ImageView(this);
        attachThumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
        roundClip(attachThumb, Ui.dp(this, 12));
        af.addView(attachThumb, new FrameLayout.LayoutParams(Ui.dp(this, 84), Ui.dp(this, 84)));
        ImageView aclose = new ImageView(this);
        aclose.setImageDrawable(new Icon(this, Icon.CLOSE, Color.WHITE, 12));
        aclose.setScaleType(ImageView.ScaleType.CENTER);
        aclose.setBackground(Ui.circle(0xAA000000));
        aclose.setOnClickListener(v -> setAttachment(null));
        FrameLayout.LayoutParams acl = new FrameLayout.LayoutParams(Ui.dp(this, 22), Ui.dp(this, 22), Gravity.TOP | Gravity.END);
        acl.setMargins(0, Ui.dp(this, 4), Ui.dp(this, 4), 0);
        af.addView(aclose, acl);
        attachBar.addView(af);
        attachBar.setVisibility(View.GONE);
        root.addView(attachBar, new LinearLayout.LayoutParams(-1, -2));

        // ---- composer
        composer = new LinearLayout(this);
        composer.setGravity(Gravity.BOTTOM);
        composer.setPadding(Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 10), Ui.dp(this, 8));
        ImageView plus = new ImageView(this);
        plus.setImageDrawable(new Icon(this, Icon.PLUS, Ui.secondary(this), 20));
        plus.setScaleType(ImageView.ScaleType.CENTER);
        plus.setBackground(Ui.pressable(this, Ui.fill(this), Ui.dp(this, 18)));
        plus.setOnClickListener(v -> pickAttachment());
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36));
        plp.setMarginEnd(Ui.dp(this, 8));
        composer.addView(plus, plp);

        LinearLayout pill = new LinearLayout(this);
        pill.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable outline = Ui.round(Ui.bg(this), Ui.dp(this, 18));
        outline.setStroke(Math.max(1, Ui.dp(this, 1)), Ui.tertiary(this));
        pill.setBackground(outline);
        subjectField = new EditText(this);
        subjectField.setHint(R.string.subject);
        subjectField.setHintTextColor(Ui.tertiary(this));
        subjectField.setTextColor(Ui.label(this));
        subjectField.setTypeface(Typeface.DEFAULT_BOLD);
        subjectField.setBackground(null);
        subjectField.setTextSize(16);
        subjectField.setSingleLine(true);
        subjectField.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 14), Ui.dp(this, 2));
        subjectField.setVisibility(Util.prefs(this).getBoolean("show_subject", false) ? View.VISIBLE : View.GONE);
        pill.addView(subjectField, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout inRow = new LinearLayout(this);
        inRow.setGravity(Gravity.BOTTOM);
        input = new EditText(this);
        input.setHint(R.string.text_message);
        input.setHintTextColor(Ui.tertiary(this));
        input.setTextColor(Ui.label(this));
        input.setBackground(null);
        input.setTextSize(16);
        input.setMaxLines(6);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        input.setPadding(Ui.dp(this, 14), Ui.dp(this, 8), Ui.dp(this, 6), Ui.dp(this, 8));
        inRow.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout sendCol = new LinearLayout(this);
        sendCol.setOrientation(LinearLayout.VERTICAL);
        sendCol.setGravity(Gravity.CENTER_HORIZONTAL);
        counter = Ui.text(this, 11, Ui.secondary(this), false);
        counter.setVisibility(View.GONE);
        sendCol.addView(counter);
        sendBtn = new ImageView(this);
        sendBtn.setImageDrawable(new Icon(this, Icon.ARROW_UP, Color.WHITE, 18));
        sendBtn.setScaleType(ImageView.ScaleType.CENTER);
        sendBtn.setBackground(Ui.circle(Ui.accent(this)));
        sendBtn.setOnClickListener(v -> doSend());
        sendBtn.setOnLongClickListener(v -> { scheduleSend(); return true; });
        LinearLayout.LayoutParams sbl = new LinearLayout.LayoutParams(Ui.dp(this, 30), Ui.dp(this, 30));
        sbl.setMargins(0, 0, Ui.dp(this, 4), Ui.dp(this, 4));
        sendCol.addView(sendBtn, sbl);
        inRow.addView(sendCol, new LinearLayout.LayoutParams(-2, -2));
        pill.addView(inRow, new LinearLayout.LayoutParams(-1, -2));
        composer.addView(pill, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(composer, new LinearLayout.LayoutParams(-1, -2));
        input.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b2, int c) {}
            public void onTextChanged(CharSequence s, int a, int b2, int c) {}
            public void afterTextChanged(Editable e) { updateComposer(); }
        });

        // ---- selection bar
        selectBar = new LinearLayout(this);
        selectBar.setGravity(Gravity.CENTER_VERTICAL);
        selectBar.setBackgroundColor(Ui.bar(this));
        selectBar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 12), 0);
        TextView sDel = Ui.link(this, getString(R.string.delete));
        sDel.setTextColor(Ui.red(this));
        sDel.setOnClickListener(v -> deleteSelected());
        selectBar.addView(sDel);
        selectCount = Ui.text(this, 15, Ui.secondary(this), false);
        selectCount.setGravity(Gravity.CENTER);
        selectBar.addView(selectCount, new LinearLayout.LayoutParams(0, -2, 1));
        TextView sFwd = Ui.link(this, getString(R.string.forward));
        sFwd.setOnClickListener(v -> forwardSelected());
        selectBar.addView(sFwd);
        selectBar.setVisibility(View.GONE);
        root.addView(selectBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 50)));

        updateComposer();
        return root;
    }

    static void roundClip(View v, final int radius) {
        v.setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline o) { o.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius); }
        });
        v.setClipToOutline(true);
    }

    private boolean isGroup() { return recipients.size() > 1; }

    private void refreshHeader() {
        toRow.setVisibility(newMode ? View.VISIBLE : View.GONE);
        headRight.setVisibility(newMode || selecting ? View.VISIBLE : View.GONE);
        if (newMode) {
            headAvatar.setVisibility(View.GONE);
            headName.setText(R.string.new_message);
            headName.setTextSize(17);
            headName.setTypeface(Typeface.DEFAULT_BOLD);
            headSub.setVisibility(View.GONE);
            toField.requestFocus();
            return;
        }
        headAvatar.setVisibility(View.VISIBLE);
        headName.setTextSize(12);
        headName.setTypeface(Typeface.DEFAULT);
        String name = isGroup() ? Util.groupName(this, recipients) : (recipients.isEmpty() ? "" : Util.cachedName(recipients.get(0)));
        headName.setText(name + " \u203A");
        headName.setMaxWidth(getResources().getDisplayMetrics().widthPixels - Ui.dp(this, 140));
        headAvatar.bind(recipients, name);
        if (isGroup()) { headSub.setVisibility(View.VISIBLE); headSub.setText(getString(R.string.people_n, recipients.size())); }
        else headSub.setVisibility(View.GONE);
    }

    // ====================================================================== lifecycle

    @Override
    protected void onResume() {
        super.onResume();
        visibleThread = threadId;
        try {
            getContentResolver().registerContentObserver(Uri.parse("content://mms-sms/"), true, observer);
            getContentResolver().registerContentObserver(Telephony.Sms.CONTENT_URI, true, observer);
            getContentResolver().registerContentObserver(Telephony.Mms.CONTENT_URI, true, observer);
        } catch (Exception ignored) { }
        if (threadId >= 0) { Notifier.cancel(this, threadId); if (!firstLoad) load(false); }
        subjectField.setVisibility(Util.prefs(this).getBoolean("show_subject", false) ? View.VISIBLE : View.GONE);
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (visibleThread == threadId) visibleThread = -1;
        try { getContentResolver().unregisterContentObserver(observer); } catch (Exception ignored) { }
        if (!newMode && threadId >= 0) {
            final String d = input.getText().toString();
            final long tid = threadId;
            final Context app = getApplicationContext();
            Util.IO.execute(() -> AppDb.get(app).setDraft(tid, d));
        }
    }

    @Override
    public void onBackPressed() {
        if (selecting) { setSelecting(false); return; }
        super.onBackPressed();
    }

    // ====================================================================== loading

    private void load(final boolean scrollToEnd) {
        if (threadId < 0 || !Util.has(this, Manifest.permission.READ_SMS)) return;
        final long tid = threadId;
        final int gen = ++loadGen;
        final int limit = Math.min(3000, Math.max(200, raw.size()));
        final long fd = firstLoad ? focusDate : 0;
        final boolean group = isGroup();
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            final Repo.Page p = Repo.loadMessages(app, tid, Long.MAX_VALUE, limit, fd > 0 ? fd - 1 : 0, group);
            final List<AppDb.Scheduled> sch = AppDb.get(app).scheduled(tid);
            boolean unread = false;
            for (Repo.Msg m : p.msgs) if (m.unread) { unread = true; break; }
            if (unread) Repo.markRead(app, tid);
            Util.MAIN.post(() -> {
                if (gen != loadGen || isFinishing()) return;
                boolean atBottom = list.getLastVisiblePosition() >= adapter.getCount() - 2;
                raw.clear();
                raw.addAll(p.msgs);
                hasMore = p.hasMore;
                Repo.applyReactions(raw);
                scheduled = sch;
                rebuildRows();
                adapter.notifyDataSetChanged();
                if (fd > 0) {
                    int idx = 0;
                    for (int i = 0; i < rows.size(); i++)
                        if (rows.get(i) instanceof Repo.Msg && ((Repo.Msg) rows.get(i)).date >= fd) { idx = i; flashKey = ((Repo.Msg) rows.get(i)).key; break; }
                    list.setSelectionFromTop(idx, list.getHeight() / 3);
                    Util.MAIN.postDelayed(() -> { flashKey = null; adapter.notifyDataSetChanged(); }, 1800);
                } else if (firstLoad || atBottom || scrollToEnd) {
                    list.setSelection(adapter.getCount() - 1);
                }
                firstLoad = false;
            });
        });
    }

    private void loadMore() {
        if (raw.isEmpty() || threadId < 0) return;
        loadingMore = true;
        final long before = raw.get(0).date;
        final long tid = threadId;
        final boolean group = isGroup();
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            final Repo.Page p = Repo.loadMessages(app, tid, before, 200, 0, group);
            Util.MAIN.post(() -> {
                loadingMore = false;
                if (isFinishing() || tid != threadId) return;
                Set<String> have = new HashSet<>();
                for (Repo.Msg m : raw) have.add(m.key);
                List<Repo.Msg> add = new ArrayList<>();
                for (Repo.Msg m : p.msgs) if (!have.contains(m.key)) add.add(m);
                hasMore = p.hasMore && !add.isEmpty();
                if (add.isEmpty()) return;
                int first = list.getFirstVisiblePosition();
                View v = list.getChildAt(0);
                int top = v == null ? 0 : v.getTop();
                int old = rows.size();
                raw.addAll(0, add);
                Repo.applyReactions(raw);
                rebuildRows();
                adapter.notifyDataSetChanged();
                list.setSelectionFromTop(first + (rows.size() - old), top);
            });
        });
    }

    private void rebuildRows() {
        rows.clear();
        lastOutKey = null;
        for (Repo.Msg m : raw) if (!m.hidden) { rows.add(m); if (m.out) lastOutKey = m.key; }
        rows.addAll(scheduled);
    }

    private void hideKeyboardIfScrollingUp() { /* keep keyboard like iOS (interactive dismiss not available) */ }

    // ====================================================================== composer

    private void updateComposer() {
        String s = input.getText().toString();
        boolean has = s.trim().length() > 0 || attachment != null;
        sendBtn.setAlpha(has ? 1f : 0.35f);
        sendBtn.setEnabled(has);
        if (Util.prefs(this).getBoolean("show_count", true) && s.length() > 0 && attachment == null) {
            int[] r = SmsMessage.calculateLength(s, false);
            if (r[0] > 1 || r[2] <= 20) { counter.setVisibility(View.VISIBLE); counter.setText(r[2] + "/" + r[0]); }
            else counter.setVisibility(View.GONE);
        } else counter.setVisibility(View.GONE);
    }

    private void showNotDefault() {
        new AlertDialog.Builder(this).setTitle(R.string.not_default_title).setMessage(R.string.not_default_msg)
                .setPositiveButton(R.string.set_default, (d, w) -> Util.requestDefault(this, REQ_DEFAULT))
                .setNegativeButton(R.string.cancel, null).show();
    }

    private void addChip(String address, String label) {
        if (address == null || address.trim().isEmpty()) return;
        for (String[] p : pending) if (Util.norm(p[0]).equals(Util.norm(address))) return;
        pending.add(new String[]{address.trim(), label == null || label.isEmpty() ? Util.pretty(address) : label});
        renderChips();
        setupSims();
    }

    private void commitTyped() {
        String s = toField.getText().toString().replaceAll("[,;\u060C]", " ").trim();
        if (!s.isEmpty()) addChip(s, null);
        toField.setText("");
    }

    private void renderChips() {
        chips.removeAllViews();
        for (final String[] p : pending) {
            TextView ch = Ui.text(this, 15, Ui.blue(this), false);
            ch.setText(p[1]);
            ch.setPadding(Ui.dp(this, 10), Ui.dp(this, 4), Ui.dp(this, 10), Ui.dp(this, 4));
            ch.setBackground(Ui.pressable(this, Ui.fill(this), Ui.dp(this, 14)));
            ch.setOnClickListener(v -> { pending.remove(p); renderChips(); });
            chips.addView(ch, new ViewGroup.MarginLayoutParams(-2, -2));
        }
        chips.addView(toField, new ViewGroup.MarginLayoutParams(-1, -2));
        toField.requestFocus();
    }

    private void doSend() {
        final String text = input.getText().toString().trim();
        final String subject = subjectField.getVisibility() == View.VISIBLE ? subjectField.getText().toString().trim() : null;
        if (text.isEmpty() && attachment == null) return;
        if (!Util.isDefault(this)) { showNotDefault(); return; }
        if (newMode) {
            commitTyped();
            if (pending.isEmpty()) { Toast.makeText(this, R.string.add_recipient, Toast.LENGTH_SHORT).show(); return; }
            recipients.clear();
            for (String[] p : pending) recipients.add(p[0]);
        }
        if (recipients.isEmpty()) return;
        final List<String> rc = new ArrayList<>(recipients);
        final File att = attachment;
        final Repo.Msg reply = replyTo;
        final int sub = subId;
        final boolean wasNew = newMode;
        final Context app = getApplicationContext();
        input.setText("");
        subjectField.setText("");
        setAttachment(null);
        setReply(null);
        Util.IO.execute(() -> {
            byte[] jpeg = att != null ? ImageUtil.readFile(att) : null;
            Uri u = SmsSender.sendToConversation(app, rc, text, subject, jpeg, sub);
            if (reply != null && u != null) {
                String k = SmsSender.keyOf(u);
                if (k != null) AppDb.get(app).putReply(k, quoteOf(reply));
            }
            boolean individually = rc.size() > 1 && jpeg == null && (subject == null || subject.isEmpty())
                    && !Util.prefs(app).getBoolean("group_mms", true);
            long tid = threadId;
            if (tid < 0 && !individually) {
                try { tid = Telephony.Threads.getOrCreateThreadId(app, new LinkedHashSet<>(rc)); } catch (Exception ignored) { }
            }
            if (tid >= 0) AppDb.get(app).setDraft(tid, null);
            final long ftid = tid;
            Util.MAIN.post(() -> {
                if (isFinishing()) return;
                if (individually && wasNew) { finish(); return; }
                if (wasNew) becomeThread(ftid);
                load(true);
            });
        });
    }

    private void becomeThread(long tid) {
        newMode = false;
        threadId = tid;
        visibleThread = tid;
        pending.clear();
        refreshHeader();
        setupSims();
        input.requestFocus();
    }

    private String quoteOf(Repo.Msg m) {
        if (m.body != null && !m.body.isEmpty()) return m.body;
        return "\uD83D\uDCF7 " + getString(R.string.photo);
    }

    private void setReply(Repo.Msg m) {
        replyTo = m;
        replyBar.setVisibility(m == null ? View.GONE : View.VISIBLE);
        if (m != null) {
            replyText.setText(quoteOf(m).replace('\n', ' '));
            input.requestFocus();
            InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (imm != null) imm.showSoftInput(input, 0);
        }
    }

    private void scheduleSend() {
        final String text = input.getText().toString().trim();
        if (text.isEmpty() && attachment == null) return;
        if (!Util.isDefault(this)) { showNotDefault(); return; }
        if (newMode) {
            commitTyped();
            if (pending.isEmpty()) { Toast.makeText(this, R.string.add_recipient, Toast.LENGTH_SHORT).show(); return; }
        }
        final Calendar cal = Calendar.getInstance();
        cal.add(Calendar.HOUR_OF_DAY, 1);
        new DatePickerDialog(this, (dp, y, mo, d) -> {
            cal.set(y, mo, d);
            new TimePickerDialog(this, (tp, h, mi) -> {
                cal.set(Calendar.HOUR_OF_DAY, h);
                cal.set(Calendar.MINUTE, mi);
                cal.set(Calendar.SECOND, 0);
                commitSchedule(text, cal.getTimeInMillis());
            }, cal.get(Calendar.HOUR_OF_DAY), cal.get(Calendar.MINUTE), android.text.format.DateFormat.is24HourFormat(this)).show();
        }, cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show();
    }

    private void commitSchedule(final String text, final long at) {
        if (newMode) { recipients.clear(); for (String[] p : pending) recipients.add(p[0]); }
        final List<String> rc = new ArrayList<>(recipients);
        final File att = attachment;
        final int sub = subId;
        final boolean wasNew = newMode;
        final Context app = getApplicationContext();
        input.setText("");
        setAttachment(null);
        Util.IO.execute(() -> {
            long tid = threadId;
            if (tid < 0) try { tid = Telephony.Threads.getOrCreateThreadId(app, new LinkedHashSet<>(rc)); } catch (Exception ignored) { }
            AppDb.Scheduled s = new AppDb.Scheduled();
            s.threadId = tid; s.recipients = Util.joinAddrs(rc); s.body = text; s.subId = sub; s.at = at;
            if (att != null) {
                File dir = new File(app.getFilesDir(), "scheduled");
                dir.mkdirs();
                File dst = new File(dir, att.getName());
                byte[] d = ImageUtil.readFile(att);
                if (d != null) try (FileOutputStream fo = new FileOutputStream(dst)) { fo.write(d); s.image = dst.getPath(); } catch (Exception ignored) { }
            }
            s.id = AppDb.get(app).addScheduled(s);
            ScheduledReceiver.schedule(app, s.id, at);
            final long ftid = tid;
            Util.MAIN.post(() -> {
                Toast.makeText(this, getString(R.string.scheduled_saved, Util.scheduleDate(this, at)), Toast.LENGTH_LONG).show();
                if (wasNew && ftid >= 0) becomeThread(ftid);
                load(true);
            });
        });
    }

    // ====================================================================== attachments

    private void pickAttachment() {
        String[] items = {getString(R.string.photo_library), getString(R.string.camera)};
        new AlertDialog.Builder(this).setItems(items, (d, w) -> {
            try {
                if (w == 0) {
                    Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                    i.setType("image/*");
                    i.addCategory(Intent.CATEGORY_OPENABLE);
                    startActivityForResult(Intent.createChooser(i, getString(R.string.photo_library)), REQ_PICK);
                } else {
                    cameraFile = new File(MmsFileProvider.dir(this, "share"), "cam_" + System.currentTimeMillis() + ".jpg");
                    Uri out = MmsFileProvider.uriFor(cameraFile);
                    Intent i = new Intent(MediaStore.ACTION_IMAGE_CAPTURE);
                    i.putExtra(MediaStore.EXTRA_OUTPUT, out);
                    i.setClipData(ClipData.newRawUri("", out));
                    i.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION | Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    startActivityForResult(i, REQ_CAMERA);
                }
            } catch (Exception e) {
                Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show();
            }
        }).show();
    }

    private void attachImage(final Uri u) {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            final File f = ImageUtil.compressToFile(app, u, new File(app.getCacheDir(), "outgoing"));
            final Bitmap thumb = f == null ? null : ImageUtil.decode(app, Uri.fromFile(f), 300);
            Util.MAIN.post(() -> {
                if (isFinishing()) return;
                if (f == null) { Toast.makeText(this, R.string.error_generic, Toast.LENGTH_SHORT).show(); return; }
                setAttachment(f);
                attachThumb.setImageBitmap(thumb);
            });
        });
    }

    private void setAttachment(File f) {
        attachment = f;
        attachBar.setVisibility(f == null ? View.GONE : View.VISIBLE);
        input.setHint(f == null ? R.string.text_message : R.string.mms_hint);
        updateComposer();
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_PICK && res == RESULT_OK && data != null && data.getData() != null) attachImage(data.getData());
        else if (req == REQ_CAMERA && res == RESULT_OK && cameraFile != null && cameraFile.length() > 0) attachImage(Uri.fromFile(cameraFile));
        else if (req == REQ_CONTACT && res == RESULT_OK && data != null && data.getData() != null) {
            try (Cursor c = getContentResolver().query(data.getData(), new String[]{
                    ContactsContract.CommonDataKinds.Phone.NUMBER, ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst()) addChip(c.getString(0), c.getString(1));
            } catch (Exception ignored) { }
        } else if (req == REQ_DETAILS && res == RESULT_OK && data != null && data.getBooleanExtra("deleted", false)) {
            finish();
        } else if (req == REQ_DEFAULT) {
            load(false);
        }
    }

    // ====================================================================== SIM

    private String simKey() { return recipients.size() == 1 ? Util.norm(recipients.get(0)) : "t" + threadId; }

    private void setupSims() {
        sims = Util.sims(this);
        if (sims.size() < 2) { simChip.setVisibility(View.GONE); subId = sims.size() == 1 ? sims.get(0).getSubscriptionId() : -1; return; }
        simChip.setVisibility(View.VISIBLE);
        int saved = Util.preferredSim(this, simKey());
        int def = Util.resolveSub(this, -1);
        subId = sims.get(0).getSubscriptionId();
        for (SubscriptionInfo s : sims) if (s.getSubscriptionId() == def) subId = def;
        for (SubscriptionInfo s : sims) if (s.getSubscriptionId() == saved) subId = saved;
        for (SubscriptionInfo s : sims) if (s.getSubscriptionId() == subId) simChip.setText(Util.simLabel(this, s) + "  \u25BE");
    }

    private void pickSim() {
        String[] labels = new String[sims.size()];
        for (int i = 0; i < sims.size(); i++) labels[i] = Util.simLabel(this, sims.get(i));
        new AlertDialog.Builder(this).setTitle(R.string.send_with).setItems(labels, (d, w) -> {
            subId = sims.get(w).getSubscriptionId();
            Util.prefs(this).edit().putInt("sim_last", subId).putInt("sim_" + simKey(), subId).apply();
            setupSims();
        }).show();
    }

    // ====================================================================== details / selection

    private void openDetails() {
        if (newMode || threadId < 0) return;
        Intent i = new Intent(this, DetailsActivity.class);
        i.putExtra("thread_id", threadId);
        i.putExtra("address", Util.joinAddrs(recipients));
        startActivityForResult(i, REQ_DETAILS);
    }

    private void setSelecting(boolean on) {
        selecting = on;
        if (!on) selectedKeys.clear();
        selectBar.setVisibility(on ? View.VISIBLE : View.GONE);
        composer.setVisibility(on ? View.GONE : View.VISIBLE);
        headRight.setVisibility(on || newMode ? View.VISIBLE : View.GONE);
        list.enabledReveal = !on;
        selectCount.setText(getString(R.string.selected_n, selectedKeys.size()));
        adapter.notifyDataSetChanged();
    }

    private void toggleSelect(Repo.Msg m) {
        if (!selectedKeys.remove(m.key)) selectedKeys.add(m.key);
        selectCount.setText(getString(R.string.selected_n, selectedKeys.size()));
        adapter.notifyDataSetChanged();
    }

    private List<Repo.Msg> selectedMsgs() {
        List<Repo.Msg> l = new ArrayList<>();
        for (Repo.Msg m : raw) if (selectedKeys.contains(m.key)) l.add(m);
        return l;
    }

    private void deleteSelected() {
        final List<Repo.Msg> l = selectedMsgs();
        if (l.isEmpty()) return;
        confirmDelete(l);
    }

    private void confirmDelete(final List<Repo.Msg> l) {
        if (!Util.isDefault(this)) { showNotDefault(); return; }
        new AlertDialog.Builder(this).setMessage(getString(R.string.delete_msgs_q, l.size()))
                .setPositiveButton(R.string.delete, (d, w) -> {
                    final List<String> rec = new ArrayList<>(recipients);
                    final Context app = getApplicationContext();
                    Set<String> keys = new HashSet<>();
                    for (Repo.Msg m : l) keys.add(m.key);
                    // also delete tapbacks attached to these messages? keep them (harmless, hidden)
                    for (int i = raw.size() - 1; i >= 0; i--) if (keys.contains(raw.get(i).key)) raw.remove(i);
                    rebuildRows();
                    adapter.notifyDataSetChanged();
                    if (selecting) setSelecting(false);
                    Util.IO.execute(() -> { Repo.softDelete(app, l, rec); Util.MAIN.post(() -> load(false)); });
                }).setNegativeButton(R.string.cancel, null).show();
    }

    private void forwardSelected() {
        List<Repo.Msg> l = selectedMsgs();
        if (l.isEmpty()) return;
        StringBuilder b = new StringBuilder();
        for (Repo.Msg m : l) if (!m.body.isEmpty()) { if (b.length() > 0) b.append("\n"); b.append(m.body); }
        Repo.Msg withImage = null;
        for (Repo.Msg m : l) if (!m.images.isEmpty()) { withImage = m; break; }
        setSelecting(false);
        forward(b.toString(), withImage);
    }

    private void forward(final String text, final Repo.Msg imageMsg) {
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            String path = null;
            if (imageMsg != null && !imageMsg.images.isEmpty()) {
                byte[] d = ImageUtil.readUri(app, Uri.parse("content://mms/part/" + imageMsg.images.get(0)));
                if (d != null) {
                    File f = new File(MmsFileProvider.dir(app, "share"), "fwd_" + System.currentTimeMillis() + ".jpg");
                    try (FileOutputStream fo = new FileOutputStream(f)) { fo.write(d); path = f.getPath(); } catch (Exception ignored) { }
                }
            }
            final String fp = path;
            Util.MAIN.post(() -> {
                Intent i = new Intent(this, ChatActivity.class);
                i.putExtra("forward_text", text);
                if (fp != null) i.putExtra("forward_image", fp);
                startActivity(i);
            });
        });
    }

    // ====================================================================== message actions

    private void copyText(String s) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("message", s));
        if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
    }

    private void copyCode(final Repo.Msg m) {
        ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("code", m.code));
        final boolean del = Util.prefs(this).getBoolean("delete_codes", false) && Util.isDefault(this);
        Toast.makeText(this, del ? R.string.code_copied_deleted : R.string.code_copied, Toast.LENGTH_SHORT).show();
        if (del) {
            final List<String> rec = new ArrayList<>(recipients);
            final Context app = getApplicationContext();
            final List<Repo.Msg> l = new ArrayList<>();
            l.add(m);
            Util.MAIN.postDelayed(() -> Util.IO.execute(() -> { Repo.softDelete(app, l, rec); Util.MAIN.post(() -> load(false)); }), 1500);
        }
    }

    private void sendTapback(Repo.Msg m, String emoji) {
        if (!Util.isDefault(this)) { showNotDefault(); return; }
        boolean removal = false;
        for (Repo.Reaction r : m.reactions) if (r.mine && r.emoji.equals(emoji)) removal = true;
        boolean image = m.body.isEmpty() && !m.images.isEmpty();
        final String text = Tapback.format(emoji, m.body, image, removal);
        final List<String> rc = new ArrayList<>(recipients);
        final int sub = subId;
        final Context app = getApplicationContext();
        Util.IO.execute(() -> { SmsSender.sendToConversation(app, rc, text, null, null, sub); Util.MAIN.post(() -> load(true)); });
    }

    private void retry(final Repo.Msg m) {
        new AlertDialog.Builder(this).setTitle(R.string.not_delivered)
                .setItems(new String[]{getString(R.string.try_again), getString(R.string.delete)}, (d, w) -> {
                    if (w == 0) {
                        if (!Util.isDefault(this)) { showNotDefault(); return; }
                        final Context app = getApplicationContext();
                        final String addr = m.sender != null ? m.sender : (recipients.isEmpty() ? null : recipients.get(0));
                        final int sub = subId;
                        Util.IO.execute(() -> {
                            if (m.mms) SmsSender.retryMms(app, m.uri(), sub);
                            else if (addr != null) SmsSender.retrySms(app, m.uri(), addr, m.body, sub);
                            Util.MAIN.post(() -> load(true));
                        });
                    } else {
                        List<Repo.Msg> l = new ArrayList<>();
                        l.add(m);
                        confirmDelete(l);
                    }
                }).show();
    }

    private void showMessageMenu(final Repo.Msg m) {
        final Dialog d = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        FrameLayout dim = new FrameLayout(this);
        dim.setBackgroundColor(Ui.dark(this) ? 0xB3000000 : 0x66000000);
        dim.setOnClickListener(v -> d.dismiss());
        ScrollView sv = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(m.out ? Gravity.END : Gravity.START);
        int pad = Ui.dp(this, 16);
        col.setPadding(pad, pad, pad, pad);

        // tapback row
        LinearLayout taps = new LinearLayout(this);
        taps.setGravity(Gravity.CENTER_VERTICAL);
        taps.setPadding(Ui.dp(this, 6), Ui.dp(this, 4), Ui.dp(this, 6), Ui.dp(this, 4));
        taps.setBackground(Ui.round(Ui.cell(this), Ui.dp(this, 26)));
        taps.setElevation(Ui.dp(this, 6));
        for (final String e : Tapback.EMOJIS) {
            TextView t = new TextView(this);
            t.setText(e);
            t.setTextSize(24);
            t.setGravity(Gravity.CENTER);
            boolean mine = false;
            for (Repo.Reaction r : m.reactions) if (r.mine && r.emoji.equals(e)) mine = true;
            t.setBackground(mine ? Ui.circle(Ui.blue(this)) : Ui.pressable(this, Color.TRANSPARENT, Ui.dp(this, 22)));
            t.setOnClickListener(v -> { d.dismiss(); sendTapback(m, e); });
            taps.addView(t, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 44)));
        }
        col.addView(taps, new LinearLayout.LayoutParams(-2, -2));

        // preview
        if (!m.body.isEmpty()) {
            TextView pv = Ui.text(this, 16, m.out ? Color.WHITE : Ui.label(this), false);
            pv.setText(m.body);
            pv.setMaxLines(8);
            pv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            pv.setMaxWidth(bubbleMax);
            int tw = BubbleDrawable.tailWidth(this);
            boolean tailRight = m.out != Ui.rtl(this);
            pv.setPadding(Ui.dp(this, 12) + (tailRight ? 0 : tw), Ui.dp(this, 7), Ui.dp(this, 12) + (tailRight ? tw : 0), Ui.dp(this, 7));
            pv.setBackground(new BubbleDrawable(this, 0).set(m.out ? Ui.accent(this) : Ui.incoming(this), tailRight, true, false));
            LinearLayout.LayoutParams pl = new LinearLayout.LayoutParams(-2, -2);
            pl.topMargin = Ui.dp(this, 10);
            col.addView(pv, pl);
        }

        // menu
        LinearLayout menu = new LinearLayout(this);
        menu.setOrientation(LinearLayout.VERTICAL);
        menu.setBackground(Ui.round(Ui.cell(this), Ui.dp(this, 14)));
        menu.setElevation(Ui.dp(this, 6));
        addMenuItem(menu, getString(R.string.reply), Icon.BUBBLE, Ui.label(this), () -> { d.dismiss(); setReply(m); });
        if (!m.body.isEmpty()) addMenuItem(menu, getString(R.string.copy), Icon.DOTS, Ui.label(this), () -> { d.dismiss(); copyText(m.body); });
        if (m.code != null) addMenuItem(menu, getString(R.string.copy_code, m.code), Icon.CHECK, Ui.label(this), () -> { d.dismiss(); copyCode(m); });
        addMenuItem(menu, getString(R.string.forward), Icon.SHARE, Ui.label(this), () -> { d.dismiss(); forward(m.body, m); });
        if (m.status == Repo.ST_FAILED || m.status == Repo.ST_DELIVERY_FAILED)
            addMenuItem(menu, getString(R.string.try_again), Icon.CLOCK, Ui.label(this), () -> { d.dismiss(); retry(m); });
        addMenuItem(menu, getString(R.string.delete), Icon.TRASH, Ui.red(this), () -> {
            d.dismiss();
            List<Repo.Msg> l = new ArrayList<>();
            l.add(m);
            confirmDelete(l);
        });
        addMenuItem(menu, getString(R.string.more), Icon.DOTS, Ui.label(this), () -> {
            d.dismiss();
            selectedKeys.clear();
            selectedKeys.add(m.key);
            setSelecting(true);
        });
        LinearLayout.LayoutParams ml = new LinearLayout.LayoutParams(Ui.dp(this, 250), -2);
        ml.topMargin = Ui.dp(this, 10);
        col.addView(menu, ml);

        sv.addView(col);
        dim.addView(sv, new FrameLayout.LayoutParams(-1, -2, Gravity.CENTER_VERTICAL));
        d.setContentView(dim);
        Window w = d.getWindow();
        if (w != null) w.setLayout(-1, -1);
        d.show();
    }

    private void addMenuItem(LinearLayout menu, String label, int icon, int color, Runnable r) {
        if (menu.getChildCount() > 0) {
            View sep = new View(this);
            sep.setBackgroundColor(Ui.separator(this));
            menu.addView(sep, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(this, 0.5f))));
        }
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 14), 0);
        row.setBackground(Ui.pressable(this, Color.TRANSPARENT, Ui.dp(this, 14)));
        TextView t = Ui.text(this, 16, color, false);
        t.setText(label);
        row.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        ImageView iv = new ImageView(this);
        iv.setImageDrawable(new Icon(this, icon, color, 18));
        row.addView(iv, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));
        row.setOnClickListener(v -> r.run());
        menu.addView(row, new LinearLayout.LayoutParams(-1, Ui.dp(this, 46)));
    }

    /** Downloads an MMS that another app left as a notification (m_type 130) and replaces the placeholder. */
    private void downloadPlaceholder(final Repo.Msg m) {
        if (!Util.isDefault(this)) { showNotDefault(); return; }
        Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show();
        final Context app = getApplicationContext();
        Util.IO.execute(() -> {
            try (Cursor c = app.getContentResolver().query(m.uri(), new String[]{"ct_l", "tr_id", "sub_id"}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) {
                    String from = m.sender != null ? m.sender : (recipients.isEmpty() ? null : recipients.get(0));
                    SmsSender.downloadMms(app, c.getString(0), c.getString(1), c.isNull(2) ? -1 : c.getInt(2), from, m.id);
                }
            } catch (Exception ignored) { }
        });
    }

    private void scheduledMenu(final AppDb.Scheduled s) {
        new AlertDialog.Builder(this).setTitle(getString(R.string.send_later_at, Util.scheduleDate(this, s.at)))
                .setItems(new String[]{getString(R.string.send_now), getString(R.string.delete)}, (d, w) -> {
                    final Context app = getApplicationContext();
                    Util.IO.execute(() -> {
                        if (w == 0) ScheduledReceiver.sendNow(app, s);
                        else {
                            ScheduledReceiver.cancel(app, s.id);
                            AppDb.get(app).removeScheduled(s.id);
                            if (s.image != null) new File(s.image).delete();
                        }
                        Util.MAIN.post(() -> load(true));
                    });
                }).setNegativeButton(R.string.cancel, null).show();
    }

    // ====================================================================== adapter

    private static boolean emojiOnly(String s) {
        if (s == null) return false;
        String t = s.trim();
        if (t.isEmpty() || t.length() > 12) return false;
        int count = 0;
        for (int i = 0; i < t.length(); ) {
            int cp = t.codePointAt(i);
            i += Character.charCount(cp);
            if (cp == 0x200D || cp == 0xFE0F || (cp >= 0x1F3FB && cp <= 0x1F3FF)) continue;
            if (Character.isLetterOrDigit(cp) || Character.isWhitespace(cp) || cp < 0x2100) return false;
            count++;
        }
        return count > 0 && count <= 3;
    }

    private boolean sameSender(Repo.Msg a, Repo.Msg b) {
        if (a.out != b.out) return false;
        if (a.out || !isGroup()) return true;
        return Util.norm(a.sender).equals(Util.norm(b.sender));
    }

    class MsgAdapter extends BaseAdapter {
        public int getCount() { return rows.size(); }
        public Object getItem(int i) { return rows.get(i); }
        public long getItemId(int i) { return i; }
        public int getViewTypeCount() { return 2; }
        public int getItemViewType(int i) { return rows.get(i) instanceof Repo.Msg ? 0 : 1; }
        public boolean areAllItemsEnabled() { return false; }
        public boolean isEnabled(int i) { return false; }

        public View getView(int pos, View convert, ViewGroup parent) {
            Object o = rows.get(pos);
            if (o instanceof AppDb.Scheduled) {
                SchedRow r = convert instanceof SchedRow ? (SchedRow) convert : new SchedRow();
                r.bind((AppDb.Scheduled) o);
                return r;
            }
            Repo.Msg m = (Repo.Msg) o;
            Repo.Msg prev = null, next = null;
            if (pos > 0 && rows.get(pos - 1) instanceof Repo.Msg) prev = (Repo.Msg) rows.get(pos - 1);
            if (pos + 1 < rows.size() && rows.get(pos + 1) instanceof Repo.Msg) next = (Repo.Msg) rows.get(pos + 1);
            MsgRow r = convert instanceof MsgRow ? (MsgRow) convert : new MsgRow();
            r.bind(m, prev, next);
            r.applyReveal(list.getRevealOffset());
            return r;
        }
    }

    class MsgRow extends FrameLayout {
        final LinearLayout content, col, bubbleLine;
        final TextView timeHeader, senderName, quote, bubble, badge, chip, status, revealTime, errorIcon;
        final FrameLayout area, bubbleWrap;
        final ImageView check;
        final LinearLayout images;
        final BubbleDrawable bd;
        Repo.Msg msg;

        MsgRow() {
            super(ChatActivity.this);
            Context c = getContext();
            content = new LinearLayout(c);
            content.setOrientation(LinearLayout.VERTICAL);
            addView(content, new LayoutParams(-1, -2));
            revealTime = Ui.text(c, 11, Ui.secondary(c), false);
            revealTime.setGravity(Gravity.CENTER);
            addView(revealTime, new LayoutParams(Ui.dp(c, 56), -2, Gravity.END | Gravity.CENTER_VERTICAL));

            timeHeader = Ui.text(c, 11, Ui.secondary(c), false);
            timeHeader.setGravity(Gravity.CENTER);
            timeHeader.setPadding(0, Ui.dp(c, 14), 0, Ui.dp(c, 6));
            content.addView(timeHeader, new LinearLayout.LayoutParams(-1, -2));
            senderName = Ui.text(c, 11, Ui.secondary(c), false);
            senderName.setPadding(Ui.dp(c, 30), Ui.dp(c, 4), Ui.dp(c, 30), Ui.dp(c, 1));
            senderName.setTextAlignment(TEXT_ALIGNMENT_VIEW_START);
            content.addView(senderName, new LinearLayout.LayoutParams(-1, -2));

            LinearLayout line = new LinearLayout(c);
            line.setGravity(Gravity.CENTER_VERTICAL);
            check = new ImageView(c);
            check.setScaleType(ImageView.ScaleType.CENTER);
            LinearLayout.LayoutParams ckl = new LinearLayout.LayoutParams(Ui.dp(c, 24), Ui.dp(c, 24));
            ckl.setMarginStart(Ui.dp(c, 12));
            line.addView(check, ckl);
            area = new FrameLayout(c);
            line.addView(area, new LinearLayout.LayoutParams(0, -2, 1));
            content.addView(line, new LinearLayout.LayoutParams(-1, -2));

            col = new LinearLayout(c);
            col.setOrientation(LinearLayout.VERTICAL);
            area.addView(col, new LayoutParams(-2, -2));

            quote = Ui.text(c, 13, Ui.secondary(c), false);
            Ui.ellipsize(quote, 2);
            quote.setMaxWidth(bubbleMax);
            quote.setPadding(Ui.dp(c, 12), Ui.dp(c, 6), Ui.dp(c, 12), Ui.dp(c, 6));
            GradientDrawable qg = Ui.round(Color.TRANSPARENT, Ui.dp(c, 14));
            qg.setStroke(Math.max(1, Ui.dp(c, 1)), Ui.tertiary(c));
            quote.setBackground(qg);
            LinearLayout.LayoutParams ql = new LinearLayout.LayoutParams(-2, -2);
            ql.setMargins(Ui.dp(c, 8), Ui.dp(c, 2), Ui.dp(c, 8), Ui.dp(c, 2));
            col.addView(quote, ql);

            images = new LinearLayout(c);
            images.setOrientation(LinearLayout.VERTICAL);
            col.addView(images, new LinearLayout.LayoutParams(-2, -2));

            bubbleLine = new LinearLayout(c);
            bubbleLine.setGravity(Gravity.CENTER_VERTICAL);
            bubbleWrap = new FrameLayout(c);
            bubble = new TextView(c);
            bubble.setTextSize(16.5f);
            bubble.setMaxWidth(bubbleMax);
            bubble.setLineSpacing(0, 1.05f);
            bubble.setMovementMethod(LinkMovementMethod.getInstance());
            bd = new BubbleDrawable(c, 0);
            bubble.setBackground(bd);
            bubbleWrap.addView(bubble, new LayoutParams(-2, -2));
            badge = new TextView(c);
            badge.setTextSize(13);
            badge.setGravity(Gravity.CENTER);
            badge.setPadding(Ui.dp(c, 7), Ui.dp(c, 2), Ui.dp(c, 7), Ui.dp(c, 3));
            bubbleWrap.addView(badge, new LayoutParams(-2, -2));
            errorIcon = Ui.text(c, 14, Color.WHITE, true);
            errorIcon.setText("!");
            errorIcon.setGravity(Gravity.CENTER);
            errorIcon.setBackground(Ui.circle(Ui.red(c)));
            bubbleLine.addView(bubbleWrap, new LinearLayout.LayoutParams(-2, -2));
            LinearLayout.LayoutParams el = new LinearLayout.LayoutParams(Ui.dp(c, 22), Ui.dp(c, 22));
            el.setMarginStart(Ui.dp(c, 6));
            bubbleLine.addView(errorIcon, el);
            col.addView(bubbleLine, new LinearLayout.LayoutParams(-2, -2));

            chip = Ui.text(c, 14, Ui.blue(c), true);
            chip.setPadding(Ui.dp(c, 12), Ui.dp(c, 5), Ui.dp(c, 12), Ui.dp(c, 5));
            chip.setBackground(Ui.pressable(c, Ui.fill(c), Ui.dp(c, 14)));
            LinearLayout.LayoutParams chl = new LinearLayout.LayoutParams(-2, -2);
            chl.setMargins(Ui.dp(c, 10), Ui.dp(c, 4), Ui.dp(c, 10), 0);
            col.addView(chip, chl);

            status = Ui.text(c, 11, Ui.secondary(c), false);
            status.setPadding(Ui.dp(c, 10), Ui.dp(c, 2), Ui.dp(c, 10), 0);
            col.addView(status, new LinearLayout.LayoutParams(-2, -2));

            OnClickListener toggle = v -> { if (selecting && msg != null) toggleSelect(msg); };
            setOnClickListener(toggle);
            bubble.setOnClickListener(v -> {
                if (msg == null) return;
                if (selecting) toggleSelect(msg);
                else if (msg.notDownloaded) downloadPlaceholder(msg);
            });
            bubble.setOnLongClickListener(v -> { if (msg != null && !selecting) showMessageMenu(msg); return true; });
            errorIcon.setOnClickListener(v -> { if (msg != null) retry(msg); });
            chip.setOnClickListener(v -> { if (msg != null && msg.code != null) copyCode(msg); });
        }

        void applyReveal(float off) {
            content.setTranslationX(msg != null && msg.out ? off : 0);
            float labelW = Ui.dp(getContext(), 56);
            revealTime.setTranslationX((Ui.rtl(getContext()) ? -labelW : labelW) + off);
        }

        void bind(Repo.Msg m, Repo.Msg prev, Repo.Msg next) {
            msg = m;
            Context c = getContext();
            boolean rtl = Ui.rtl(c);
            boolean showTime = prev == null || m.date - prev.date > 60 * 60 * 1000;
            boolean nextHasHeader = next != null && next.date - m.date > 60 * 60 * 1000;
            boolean contPrev = !showTime && prev != null && sameSender(prev, m) && m.date - prev.date < 3 * 60 * 1000;
            boolean contNext = next != null && !nextHasHeader && sameSender(m, next) && next.date - m.date < 3 * 60 * 1000;

            timeHeader.setVisibility(showTime ? VISIBLE : GONE);
            if (showTime) timeHeader.setText(Util.headerDate(c, m.date));
            revealTime.setText(Util.time(m.date));

            boolean showName = isGroup() && !m.out && !contPrev && m.sender != null;
            senderName.setVisibility(showName ? VISIBLE : GONE);
            if (showName) senderName.setText(Util.cachedName(m.sender));

            check.setVisibility(selecting ? VISIBLE : GONE);
            if (selecting) {
                boolean sel = selectedKeys.contains(m.key);
                GradientDrawable g = Ui.circle(sel ? Ui.blue(c) : Color.TRANSPARENT);
                if (!sel) g.setStroke(Ui.dp(c, 1.5f), Ui.tertiary(c));
                check.setBackground(g);
                check.setImageDrawable(sel ? new Icon(c, Icon.CHECK, Color.WHITE, 14) : null);
            }

            int side = Ui.dp(c, 8);
            LayoutParams colLp = (LayoutParams) col.getLayoutParams();
            colLp.gravity = (m.out ? Gravity.END : Gravity.START) | Gravity.TOP;
            colLp.setMarginStart(side);
            colLp.setMarginEnd(side);
            colLp.bottomMargin = contNext ? Ui.dp(c, 2) : Ui.dp(c, 8);
            col.setLayoutParams(colLp);
            col.setGravity(m.out ? Gravity.END : Gravity.START);

            // reply quote (local)
            quote.setVisibility(m.quote != null ? VISIBLE : GONE);
            if (m.quote != null) quote.setText(m.quote);

            // images
            images.removeAllViews();
            for (final Long pid : m.images) images.addView(imageView(pid, m));

            // text bubble
            boolean hasText = !m.body.isEmpty() || m.subject != null || m.notDownloaded;
            bubbleWrap.setVisibility(hasText ? VISIBLE : GONE);
            boolean tailRight = m.out != rtl;
            int tw = BubbleDrawable.tailWidth(c);
            if (hasText) {
                boolean big = m.subject == null && emojiOnly(m.body) && m.quote == null;
                CharSequence txt;
                if (m.notDownloaded) txt = getString(R.string.mms_not_downloaded);
                else if (m.subject != null) {
                    SpannableStringBuilder sb = new SpannableStringBuilder(m.subject);
                    sb.setSpan(new StyleSpan(Typeface.BOLD), 0, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    if (!m.body.isEmpty()) sb.append("\n").append(m.body);
                    txt = sb;
                } else txt = m.body;
                bubble.setText(txt);
                if (!big && !m.notDownloaded) {
                    try { Linkify.addLinks(bubble, Linkify.WEB_URLS | Linkify.EMAIL_ADDRESSES | Linkify.PHONE_NUMBERS); } catch (Exception ignored) { }
                }
                bubble.setTextColor(m.out ? Color.WHITE : Ui.label(c));
                bubble.setLinkTextColor(m.out ? Color.WHITE : Ui.blue(c));
                if (big) {
                    bubble.setTextSize(44);
                    bubble.setBackground(null);
                    bubble.setPadding(Ui.dp(c, 4), 0, Ui.dp(c, 4), 0);
                } else {
                    bubble.setTextSize(16.5f);
                    bubble.setBackground(bd);
                    int col0 = m.out ? Ui.accent(c) : Ui.incoming(c);
                    if (flashKey != null && flashKey.equals(m.key)) col0 = Ui.orange(c);
                    bd.set(col0, tailRight, !contNext, false);
                    bubble.setPadding(Ui.dp(c, 12) + (tailRight ? 0 : tw), Ui.dp(c, 7), Ui.dp(c, 12) + (tailRight ? tw : 0), Ui.dp(c, 8));
                }
            }

            // reactions badge
            LayoutParams bl = (LayoutParams) bubble.getLayoutParams();
            LayoutParams gl = (LayoutParams) badge.getLayoutParams();
            if (!m.reactions.isEmpty() && hasText) {
                StringBuilder sb = new StringBuilder();
                boolean anyMine = false;
                for (Repo.Reaction r : m.reactions) { if (sb.length() < 12) sb.append(r.emoji); anyMine |= r.mine; }
                badge.setText(sb.toString());
                GradientDrawable g = Ui.round(anyMine ? Ui.blue(c) : Ui.incoming(c), Ui.dp(c, 14));
                g.setStroke(Ui.dp(c, 2), Ui.bg(c));
                badge.setBackground(g);
                badge.setVisibility(VISIBLE);
                bl.topMargin = Ui.dp(c, 18);
                if (m.out) { bl.setMarginStart(Ui.dp(c, 12)); bl.setMarginEnd(0); gl.gravity = Gravity.TOP | Gravity.START; }
                else { bl.setMarginEnd(Ui.dp(c, 12)); bl.setMarginStart(0); gl.gravity = Gravity.TOP | Gravity.END; }
            } else {
                badge.setVisibility(GONE);
                bl.topMargin = 0;
                bl.setMarginStart(0);
                bl.setMarginEnd(0);
            }
            bubble.setLayoutParams(bl);
            badge.setLayoutParams(gl);

            // error icon (outgoing failures)
            boolean failed = m.status == Repo.ST_FAILED || m.status == Repo.ST_DELIVERY_FAILED;
            errorIcon.setVisibility(failed ? VISIBLE : GONE);
            bubbleLine.removeView(errorIcon);
            bubbleLine.addView(errorIcon);

            // one-time code chip
            chip.setVisibility(m.code != null && !m.out ? VISIBLE : GONE);
            if (m.code != null) chip.setText(getString(R.string.copy_code, m.code));

            // status line
            String st = null;
            int stColor = Ui.secondary(c);
            if (m.out) {
                if (failed) { st = getString(R.string.not_delivered); stColor = Ui.red(c); }
                else if (m.key.equals(lastOutKey)) {
                    if (m.status == Repo.ST_SENDING) st = getString(R.string.sending);
                    else if (m.status == Repo.ST_DELIVERED) st = getString(R.string.delivered);
                    else if (m.status == Repo.ST_SENT) st = getString(R.string.sent);
                } else if (m.status == Repo.ST_SENDING) st = getString(R.string.sending);
            }
            if (sims.size() >= 2 && !contNext && m.subId >= 0) {
                int slot = Util.simSlot(sims, m.subId);
                if (slot > 0) st = (st == null ? "" : st + " \u00B7 ") + getString(R.string.sim_n, slot);
            }
            if (!m.reactions.isEmpty() && !hasText) {
                StringBuilder sb = new StringBuilder();
                for (Repo.Reaction r : m.reactions) sb.append(r.emoji);
                st = sb + (st == null ? "" : "  " + st);
            }
            status.setVisibility(st != null ? VISIBLE : GONE);
            if (st != null) { status.setText(st); status.setTextColor(stColor); }
        }

        private View imageView(final long pid, final Repo.Msg m) {
            final ImageView iv = new ImageView(getContext());
            iv.setAdjustViewBounds(true);
            iv.setMaxWidth(Ui.dp(getContext(), 240));
            iv.setMaxHeight(Ui.dp(getContext(), 320));
            iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
            roundClip(iv, Ui.dp(getContext(), 16));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.setMargins(Ui.dp(getContext(), 6), Ui.dp(getContext(), 2), Ui.dp(getContext(), 6), Ui.dp(getContext(), 2));
            iv.setLayoutParams(lp);
            final String key = "part:" + pid;
            Bitmap b = Util.BITMAPS.get(key);
            if (b != null) iv.setImageBitmap(b);
            else {
                iv.setImageDrawable(new ColorDrawable(Ui.incoming(getContext())));
                iv.setMinimumWidth(Ui.dp(getContext(), 200));
                iv.setMinimumHeight(Ui.dp(getContext(), 150));
                final Context app = getApplicationContext();
                Util.IMG.execute(() -> {
                    final Bitmap bmp = ImageUtil.decode(app, Uri.parse("content://mms/part/" + pid), 900);
                    if (bmp == null) return;
                    Util.BITMAPS.put(key, bmp);
                    Util.MAIN.post(() -> {
                        if (iv.getParent() != null && msg == m) {
                            iv.setMinimumWidth(0);
                            iv.setMinimumHeight(0);
                            iv.setImageBitmap(bmp);
                        }
                    });
                });
            }
            iv.setOnClickListener(v -> {
                if (selecting) { toggleSelect(m); return; }
                startActivity(new Intent(ChatActivity.this, ImageViewerActivity.class).putExtra("uri", "content://mms/part/" + pid));
            });
            iv.setOnLongClickListener(v -> { if (!selecting) showMessageMenu(m); return true; });
            return iv;
        }
    }

    class SchedRow extends LinearLayout {
        final TextView body, label;
        AppDb.Scheduled s;

        SchedRow() {
            super(ChatActivity.this);
            Context c = getContext();
            setOrientation(VERTICAL);
            setGravity(Gravity.END);
            setPadding(Ui.dp(c, 8), Ui.dp(c, 6), Ui.dp(c, 8), Ui.dp(c, 6));
            label = Ui.text(c, 11, Ui.secondary(c), false);
            label.setCompoundDrawablesRelativeWithIntrinsicBounds(new Icon(c, Icon.CLOCK, Ui.secondary(c), 12), null, null, null);
            label.setCompoundDrawablePadding(Ui.dp(c, 4));
            label.setPadding(Ui.dp(c, 10), 0, Ui.dp(c, 10), Ui.dp(c, 2));
            addView(label);
            body = Ui.text(c, 16.5f, Ui.label(c), false);
            body.setMaxWidth(bubbleMax);
            int tw = BubbleDrawable.tailWidth(c);
            boolean tailRight = !Ui.rtl(c);
            body.setPadding(Ui.dp(c, 12) + (tailRight ? 0 : tw), Ui.dp(c, 7), Ui.dp(c, 12) + (tailRight ? tw : 0), Ui.dp(c, 8));
            body.setBackground(new BubbleDrawable(c, 0).set(Ui.accent(c), tailRight, false, true));
            addView(body);
            setOnClickListener(v -> { if (s != null) scheduledMenu(s); });
            body.setOnClickListener(v -> { if (s != null) scheduledMenu(s); });
        }

        void bind(AppDb.Scheduled x) {
            s = x;
            label.setText(getString(R.string.send_later_at, Util.scheduleDate(getContext(), x.at)));
            String t = x.body == null ? "" : x.body;
            if (x.image != null) t = "\uD83D\uDCF7 " + getString(R.string.photo) + (t.isEmpty() ? "" : "\n" + t);
            body.setText(t);
        }
    }

    // ====================================================================== contacts autocomplete

    class ContactAdapter extends BaseAdapter implements Filterable {
        private List<String[]> data = new ArrayList<>(); // {name, number}

        public int getCount() { return data.size(); }
        public String[] getItem(int i) { return data.get(i); }
        public long getItemId(int i) { return i; }

        public View getView(int pos, View convert, ViewGroup parent) {
            LinearLayout l;
            if (convert instanceof LinearLayout) l = (LinearLayout) convert;
            else {
                l = new LinearLayout(ChatActivity.this);
                l.setOrientation(LinearLayout.VERTICAL);
                l.setPadding(Ui.dp(ChatActivity.this, 16), Ui.dp(ChatActivity.this, 8), Ui.dp(ChatActivity.this, 16), Ui.dp(ChatActivity.this, 8));
                l.addView(Ui.text(ChatActivity.this, 16, Ui.label(ChatActivity.this), true));
                l.addView(Ui.text(ChatActivity.this, 14, Ui.secondary(ChatActivity.this), false));
            }
            String[] e = data.get(pos);
            ((TextView) l.getChildAt(0)).setText(e[0]);
            ((TextView) l.getChildAt(1)).setText(Util.pretty(e[1]));
            return l;
        }

        public Filter getFilter() {
            return new Filter() {
                @Override protected FilterResults performFiltering(CharSequence q) {
                    FilterResults r = new FilterResults();
                    List<String[]> out = new ArrayList<>();
                    if (q != null && q.length() > 0 && Util.has(ChatActivity.this, Manifest.permission.READ_CONTACTS)) {
                        Uri u = Uri.withAppendedPath(ContactsContract.CommonDataKinds.Phone.CONTENT_FILTER_URI, Uri.encode(q.toString()));
                        try (Cursor c = getContentResolver().query(u, new String[]{
                                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER},
                                null, null, null)) {
                            Set<String> seen = new HashSet<>();
                            if (c != null) while (c.moveToNext() && out.size() < 25) {
                                String num = c.getString(1);
                                if (num == null || !seen.add(Util.norm(num))) continue;
                                out.add(new String[]{c.getString(0) == null ? num : c.getString(0), num});
                            }
                        } catch (Exception ignored) { }
                    }
                    r.values = out;
                    r.count = out.size();
                    return r;
                }

                @SuppressWarnings("unchecked")
                @Override protected void publishResults(CharSequence q, FilterResults r) {
                    data = r.values == null ? new ArrayList<>() : (List<String[]>) r.values;
                    notifyDataSetChanged();
                }

                @Override public CharSequence convertResultToString(Object o) { return ((String[]) o)[1]; }
            };
        }
    }
}
