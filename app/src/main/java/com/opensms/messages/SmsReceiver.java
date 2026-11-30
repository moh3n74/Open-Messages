package com.opensms.messages;

import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.provider.Telephony;
import android.telephony.SmsMessage;

/** Receives incoming SMS (SMS_DELIVER, only delivered to the default SMS app), stores it and notifies. */
public class SmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.SMS_DELIVER_ACTION.equals(intent.getAction())) return;
        final SmsMessage[] parts;
        try { parts = Telephony.Sms.Intents.getMessagesFromIntent(intent); } catch (Exception e) { return; }
        if (parts == null || parts.length == 0 || parts[0] == null) return;
        StringBuilder body = new StringBuilder();
        for (SmsMessage p : parts) if (p != null && p.getMessageBody() != null) body.append(p.getMessageBody());
        final String address = parts[0].getDisplayOriginatingAddress();
        final long sentAt = parts[0].getTimestampMillis();
        final int sub = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX",
                intent.getIntExtra("subscription", -1));
        final String text = body.toString();
        final Context c = context.getApplicationContext();
        final PendingResult pr = goAsync();
        Util.RX.execute(() -> {
            try {
                if (Util.isBlocked(c, address)) return;
                ContentValues v = new ContentValues();
                v.put(Telephony.Sms.ADDRESS, address);
                v.put(Telephony.Sms.BODY, text);
                v.put(Telephony.Sms.DATE, System.currentTimeMillis());
                v.put(Telephony.Sms.DATE_SENT, sentAt);
                v.put(Telephony.Sms.READ, 0);
                v.put(Telephony.Sms.SEEN, 0);
                v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_INBOX);
                if (sub >= 0) v.put(Telephony.Sms.SUBSCRIPTION_ID, sub);
                long tid = -1;
                try { tid = Telephony.Threads.getOrCreateThreadId(c, address); v.put(Telephony.Sms.THREAD_ID, tid); }
                catch (Exception ignored) { }
                try { c.getContentResolver().insert(Telephony.Sms.Inbox.CONTENT_URI, v); } catch (Exception ignored) { }
                Notifier.onIncomingSms(c, tid, address);
            } catch (Exception ignored) {
            } finally { pr.finish(); }
        });
    }
}
