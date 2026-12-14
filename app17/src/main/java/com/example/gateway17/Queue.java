package com.example.gateway17;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;

import java.util.List;

/**
 * طابور الإرسال: SQLite + AlarmManager (بدون WorkManager).
 * كل محاولة فاشلة بتأجل نفسها بفاصل متزايد، فالعمليات ما بتضيعش لو النت قطع أو الموقع وقع.
 */
public final class Queue {

    /** أقصى انتظار بين المحاولات: 30 دقيقة. */
    private static final long MAX_BACKOFF_MS = 30L * 60L * 1000L;
    private static final int BATCH = 20;

    private Queue() {
    }

    public static void schedule(Context c, long delayMs) {
        try {
            AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent intent = new Intent(c, RetryReceiver.class);
            PendingIntent pi = PendingIntent.getBroadcast(c, 0, intent, PendingIntent.FLAG_UPDATE_CURRENT);
            long at = System.currentTimeMillis() + Math.max(0L, delayMs);
            am.set(AlarmManager.RTC_WAKEUP, at, pi);
        } catch (Exception e) {
            Db.get(c).log("جدولة", "", "تعذر ضبط المنبه: " + e);
        }
    }

    public static long backoffMs(int attempts) {
        long base = 30L * 1000L;
        int shift = Math.min(Math.max(attempts, 0), 6);
        long value = base << shift;
        return Math.min(value, MAX_BACKOFF_MS);
    }

    /** يفرّغ الطابور مرة واحدة. بيتنادى من RetryReceiver على خيط خلفي. */
    public static void drain(Context c) {
        if (!Prefs.enabled(c)) return;
        Db db = Db.get(c);
        String secret = Prefs.secret(c);
        if (secret.isEmpty()) {
            db.log("طابور", "", "السر غير مضبوط — الإرسال موقوف");
            return;
        }
        List<Db.Row> due = db.due(System.currentTimeMillis(), BATCH);
        for (Db.Row row : due) {
            Ingest.Result r = Ingest.post(c, secret, row.body);
            if (r.ok) {
                db.markSent(row.id);
                db.log("أُرسلت", firstLine(row.body), r.summary());
            } else {
                int attempts = row.attempts + 1;
                long nextAt = System.currentTimeMillis() + backoffMs(attempts);
                db.markFailed(row.id, attempts, nextAt, r.summary());
                db.log("فشل إرسال (محاولة " + attempts + ")", firstLine(row.body), r.summary());
            }
        }
        long next = db.nextDueAt();
        if (next > 0) {
            schedule(c, Math.max(5000L, next - System.currentTimeMillis()));
        }
    }

    private static String firstLine(String text) {
        if (text == null) return "";
        int i = text.indexOf('\n');
        return i < 0 ? text : text.substring(0, i);
    }
}
