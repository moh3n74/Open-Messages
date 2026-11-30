package com.opensms.messages;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.provider.Telephony;
import android.telephony.SmsMessage;

import java.io.File;

/** Results of SMS sent/delivered, MMS sent and MMS downloaded (explicit PendingIntents from SmsSender). */
public class SentReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        final String action = intent.getAction();
        if (action == null) return;
        final int rc = getResultCode();
        final Context c = context.getApplicationContext();
        final PendingResult pr = goAsync();
        Util.RX.execute(() -> {
            try { handle(c, action, intent, rc); }
            catch (Exception ignored) { }
            finally { pr.finish(); }
        });
    }

    private static boolean isContent(Uri u) { return u != null && "content".equals(u.getScheme()); }

    private void handle(Context c, String action, Intent intent, int rc) {
        Uri uri = intent.getData();
        switch (action) {
            case SmsSender.ACTION_SMS_SENT: {
                if (!isContent(uri)) return;
                int part = intent.getIntExtra("part", 0), parts = intent.getIntExtra("parts", 1);
                if (rc == Activity.RESULT_OK) {
                    if (part >= parts - 1 && currentType(c, uri) != Telephony.Sms.MESSAGE_TYPE_FAILED) {
                        ContentValues v = new ContentValues();
                        v.put(Telephony.Sms.TYPE, Telephony.Sms.MESSAGE_TYPE_SENT);
                        boolean dr = Util.prefs(c).getBoolean("delivery_reports", true);
                        v.put(Telephony.Sms.STATUS, dr ? Telephony.Sms.STATUS_PENDING : Telephony.Sms.STATUS_NONE);
                        c.getContentResolver().update(uri, v, null, null);
                    }
                } else {
                    SmsSender.markSmsFailed(c, uri, intent.getIntExtra("errorCode", rc));
                    Notifier.sendFailed(c, intent.getStringExtra("address"));
                }
                break;
            }
            case SmsSender.ACTION_SMS_DELIVERED: {
                if (!isContent(uri)) return;
                int status = Telephony.Sms.STATUS_COMPLETE;
                byte[] pdu = intent.getByteArrayExtra("pdu");
                String format = intent.getStringExtra("format");
                if (pdu != null) {
                    try {
                        SmsMessage m = SmsMessage.createFromPdu(pdu, format != null ? format : "3gpp");
                        if (m != null) {
                            int s = m.getStatus();
                            if ("3gpp2".equals(format)) {
                                int cls = (s >> 24) & 0x03;
                                status = cls == 0 ? Telephony.Sms.STATUS_COMPLETE : cls == 2 ? Telephony.Sms.STATUS_PENDING : Telephony.Sms.STATUS_FAILED;
                            } else if (s == 0) status = Telephony.Sms.STATUS_COMPLETE;
                            else if (s >= 0x40) status = Telephony.Sms.STATUS_FAILED;
                            else if (s >= 0x20) status = Telephony.Sms.STATUS_PENDING;
                            else status = Telephony.Sms.STATUS_COMPLETE;
                        }
                    } catch (Exception ignored) { }
                } else if (rc != Activity.RESULT_OK) {
                    status = Telephony.Sms.STATUS_FAILED;
                }
                ContentValues v = new ContentValues();
                v.put(Telephony.Sms.STATUS, status);
                v.put(Telephony.Sms.DATE_SENT, System.currentTimeMillis());
                c.getContentResolver().update(uri, v, null, null);
                break;
            }
            case SmsSender.ACTION_MMS_SENT: {
                deleteFile(intent);
                if (!isContent(uri)) return;
                if (rc == Activity.RESULT_OK) MmsStore.setBox(c, uri, Telephony.Mms.MESSAGE_BOX_SENT);
                else {
                    MmsStore.setBox(c, uri, Telephony.Mms.MESSAGE_BOX_FAILED);
                    Notifier.sendFailed(c, intent.getStringExtra("address"));
                }
                break;
            }
            case SmsSender.ACTION_MMS_DOWNLOADED: {
                String path = intent.getStringExtra("file");
                int sub = intent.getIntExtra("sub", -1);
                String loc = intent.getStringExtra("loc"), tx = intent.getStringExtra("txid"), from = intent.getStringExtra("from");
                File f = path == null ? null : new File(path);
                byte[] data = f != null && f.exists() && f.length() > 0 ? ImageUtil.readFile(f) : null;
                if (f != null) f.delete();
                Pdu.Message m = rc == Activity.RESULT_OK ? Pdu.parse(data) : null;
                if (m == null || m.type != Pdu.T_RETRIEVE_CONF) {
                    Notifier.mmsDownloadFailed(c, loc, tx, sub, from);
                    return;
                }
                Uri u = MmsStore.insertIncoming(c, m, sub, from);
                long ph = intent.getLongExtra("placeholder", -1);
                if (u != null && ph >= 0) {
                    try { c.getContentResolver().delete(Uri.parse("content://mms/" + ph), null, null); } catch (Exception ignored) { }
                }
                SmsSender.acknowledge(c, tx, sub);
                if (u != null) Notifier.onIncomingMms(c, u, m, from);
                break;
            }
            case SmsSender.ACTION_IGNORE:
                deleteFile(intent);
                break;
        }
    }

    private static void deleteFile(Intent i) {
        String p = i.getStringExtra("file");
        if (p != null) new File(p).delete();
    }

    private static int currentType(Context c, Uri uri) {
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{Telephony.Sms.TYPE}, null, null, null)) {
            if (cur != null && cur.moveToFirst()) return cur.getInt(0);
        } catch (Exception ignored) { }
        return -1;
    }
}
