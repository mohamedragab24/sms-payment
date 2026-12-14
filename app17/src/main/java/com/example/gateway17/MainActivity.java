package com.example.gateway17;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.TextView;
import android.widget.Toast;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * شاشة واحدة: السر، فلتر المرسل، اسم المزود، طريقة الدفع، مفتاح التشغيل،
 * واختبار إرسال يثبت أن الاتصال بالسيرفر شغال على الجهاز، وسجل آخر النتائج.
 */
public class MainActivity extends Activity {

    private EditText secret;
    private EditText sender;
    private EditText provider;
    private EditText method;
    private CheckBox enabled;
    private TextView status;
    private TextView logView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        secret = (EditText) findViewById(R.id.secret);
        sender = (EditText) findViewById(R.id.sender);
        provider = (EditText) findViewById(R.id.provider);
        method = (EditText) findViewById(R.id.method);
        enabled = (CheckBox) findViewById(R.id.enabled);
        status = (TextView) findViewById(R.id.status);
        logView = (TextView) findViewById(R.id.log);

        Button save = (Button) findViewById(R.id.save);
        Button test = (Button) findViewById(R.id.test);

        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
                Toast.makeText(MainActivity.this, "تم الحفظ", Toast.LENGTH_SHORT).show();
                refresh();
            }
        });

        test.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSettings();
                sendTest();
            }
        });

        loadSettings();
        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
    }

    private void loadSettings() {
        secret.setText(Prefs.secret(this));
        sender.setText(Prefs.sender(this));
        provider.setText(Prefs.provider(this));
        method.setText(Prefs.method(this));
        enabled.setChecked(Prefs.enabled(this));
    }

    private void saveSettings() {
        Prefs.setSecret(this, secret.getText().toString());
        Prefs.setSender(this, sender.getText().toString());
        Prefs.setProvider(this, provider.getText().toString());
        Prefs.setMethod(this, method.getText().toString());
        Prefs.setEnabled(this, enabled.isChecked());
        if (enabled.isChecked() && Db.get(this).pendingCount() > 0) Queue.schedule(this, 0);
    }

    /** إرسال نص تجريبي بنفس الشكل اللي بيتحلل على السيرفر. */
    private void sendTest() {
        final String secretValue = Prefs.secret(this);
        if (secretValue.isEmpty()) {
            status.setText("اكتب كلمة السر الأول");
            return;
        }
        final String providerName = Prefs.provider(this).isEmpty() ? "فودافون كاش" : Prefs.provider(this);
        final String date = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date());
        final String text = SmsParser.buildText("TEST-" + System.currentTimeMillis(), 1.0, date,
                "01000000000", providerName, Prefs.method(this));
        status.setText("بنجرب الاتصال بالسيرفر…");
        final Db db = Db.get(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                final Ingest.Result r = Ingest.post(MainActivity.this, secretValue, text);
                db.log(r.ok ? "اختبار" : "اختبار فاشل", "طلب تجريبي", r.summary());
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        status.setText(r.ok ? "الاتصال شغال ✅ — " + r.summary() : "فشل الاتصال ❌ — " + r.summary());
                        refresh();
                    }
                });
            }
        }).start();
    }

    private void refresh() {
        int pending = Db.get(this).pendingCount();
        StringBuilder sb = new StringBuilder();
        sb.append("في الطابور: ").append(pending);
        sb.append("  |  الحالة: ").append(Prefs.enabled(this) ? "مفعّل" : "موقوف");
        if (!Tls.lastError.isEmpty()) sb.append("\nTLS: ").append(Tls.lastError);
        status.setText(sb.toString());

        List<String> lines = Db.get(this).recentLog(15);
        if (lines.isEmpty()) {
            logView.setText("لا يوجد سجل بعد. اضغط «اختبار الإرسال» أو استقبل رسالة تحويل.");
        } else {
            StringBuilder out = new StringBuilder();
            for (String line : lines) out.append(line).append('\n');
            logView.setText(out.toString());
        }
    }
}
