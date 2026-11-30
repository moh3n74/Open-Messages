package com.opensms.messages;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.provider.Telephony;

/**
 * WAP push (MMS notification). Parses the m-notification-ind and asks the system MMS service to
 * download the message; {@link SentReceiver} stores and notifies when the download completes.
 */
public class MmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        if (!Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION.equals(intent.getAction())) return;
        byte[] data = intent.getByteArrayExtra("data");
        final Pdu.Message m = Pdu.parse(data);
        if (m == null || m.type != Pdu.T_NOTIFICATION_IND || m.contentLocation == null) return;
        final int sub = intent.getIntExtra("android.telephony.extra.SUBSCRIPTION_INDEX", intent.getIntExtra("subscription", -1));
        final Context c = context.getApplicationContext();
        // De-duplicate repeated pushes for the same message
        SharedPreferences sp = Util.prefs(c);
        String recent = sp.getString("mms_recent", "");
        if (recent.contains("|" + m.contentLocation + "|")) return;
        String upd = "|" + m.contentLocation + "|" + recent;
        if (upd.length() > 4000) upd = upd.substring(0, 4000);
        sp.edit().putString("mms_recent", upd).apply();
        final PendingResult pr = goAsync();
        Util.RX.execute(() -> {
            try {
                if (m.from != null && Util.isBlocked(c, m.from)) return;
                SmsSender.downloadMms(c, m.contentLocation, m.txId, sub, m.from);
            } catch (Exception ignored) {
            } finally { pr.finish(); }
        });
    }
}
