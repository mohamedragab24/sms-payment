package com.example.gateway17;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** بيتنادى من AlarmManager: يفرّغ طابور الإرسال على خيط خلفي. */
public class RetryReceiver extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        final Context app = context.getApplicationContext();
        final PendingResult pending = goAsync();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Queue.drain(app);
                } catch (Throwable t) {
                    Db.get(app).log("طابور", "", "خطأ: " + t);
                } finally {
                    try {
                        pending.finish();
                    } catch (Exception ignored) {
                    }
                }
            }
        }).start();
    }
}
