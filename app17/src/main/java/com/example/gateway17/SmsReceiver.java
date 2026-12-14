package com.example.gateway17;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;
import android.telephony.SmsMessage;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * يستقبل رسائل SMS الواردة، يفلترها على المرسل المضبوط، ويحطها في الطابور.
 *
 * ملاحظة API 17: بنستخدم اسم الأكشن النصي وSmsMessage.createFromPdu لأن
 * android.provider.Telephony.Sms.Intents اتعمل في API 19 ومش موجود على 4.2.
 */
public class SmsReceiver extends BroadcastReceiver {

    public static final String SMS_RECEIVED = "android.provider.Telephony.SMS_RECEIVED";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !SMS_RECEIVED.equals(intent.getAction())) return;
        final Context app = context.getApplicationContext();
        if (!Prefs.enabled(app)) return;

        final PendingResult pending = goAsync();
        final Intent payload = intent;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    handle(app, payload);
                } catch (Throwable t) {
                    Db.get(app).log("خطأ", "", String.valueOf(t));
                } finally {
                    try {
                        pending.finish();
                    } catch (Exception ignored) {
                    }
                }
            }
        }).start();
    }

    private void handle(Context app, Intent intent) {
        Db db = Db.get(app);
        Bundle extras = intent.getExtras();
        if (extras == null) return;
        Object[] pdus = (Object[]) extras.get("pdus");
        if (pdus == null || pdus.length == 0) return;

        SmsMessage[] parts = new SmsMessage[pdus.length];
        StringBuilder bodyBuf = new StringBuilder();
        for (int i = 0; i < pdus.length; i++) {
            try {
                parts[i] = SmsMessage.createFromPdu((byte[]) pdus[i]);
            } catch (Exception e) {
                parts[i] = null;
            }
            if (parts[i] != null && parts[i].getMessageBody() != null) {
                bodyBuf.append(parts[i].getMessageBody());
            }
        }
        SmsMessage first = parts[0];
        if (first == null) return;

        String sender = first.getOriginatingAddress();
        String body = bodyBuf.toString();
        long timestamp = first.getTimestampMillis();

        String configuredSender = Prefs.sender(app);
        String provider = Prefs.provider(app);
        if (!SmsParser.senderMatches(sender, configuredSender, provider)) {
            return; // رسالة من مرسل تاني — مش بنسجلها عشان السجل يفضل نظيف
        }

        Double amount = SmsParser.findAmount(body);
        String txId = SmsParser.findTransactionId(body);
        String fromNumber = SmsParser.findFromNumber(body);
        String date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date(timestamp));
        String text = SmsParser.buildText(txId, amount, date, fromNumber, provider, Prefs.method(app));

        db.enqueue(text);
        db.log("رسالة جديدة", txId == null ? "بدون رقم عملية" : txId, "دخلت الطابور");
        Queue.schedule(app, 0);
    }
}
