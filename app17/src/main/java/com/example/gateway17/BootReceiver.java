package com.example.gateway17;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** بعد إعادة تشغيل الجهاز: يرجّع تسليح الطابور لو فيه عمليات لسه ما اتبعتتش. */
public class BootReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        if (intent == null || !Intent.ACTION_BOOT_COMPLETED.equals(intent.getAction())) return;
        Context app = context.getApplicationContext();
        if (!Prefs.enabled(app)) return;
        if (Db.get(app).pendingCount() > 0) {
            Queue.schedule(app, 15000L);
            Db.get(app).log("إعادة تشغيل", "", "تم تسليح الطابور");
        }
    }
}
