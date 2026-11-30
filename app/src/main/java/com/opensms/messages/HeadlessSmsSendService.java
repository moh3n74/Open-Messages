package com.opensms.messages;

import android.app.IntentService;
import android.content.Intent;
import android.net.Uri;

/** Handles "respond via message" (quick reply to an incoming call). Required by the SMS role. */
@SuppressWarnings("deprecation")
public class HeadlessSmsSendService extends IntentService {
    public HeadlessSmsSendService() { super("HeadlessSmsSendService"); }

    @Override
    protected void onHandleIntent(Intent intent) {
        if (intent == null || !Util.isDefault(this)) return;
        Uri data = intent.getData();
        String text = intent.getStringExtra(Intent.EXTRA_TEXT);
        if (data == null || text == null || text.isEmpty()) return;
        String ssp = data.getSchemeSpecificPart();
        if (ssp == null) return;
        int q = ssp.indexOf('?');
        String address = (q >= 0 ? ssp.substring(0, q) : ssp).replace(" ", "");
        for (String a : address.split("[,;]")) if (!a.isEmpty()) SmsSender.sendSms(this, a, text, -1);
    }
}
