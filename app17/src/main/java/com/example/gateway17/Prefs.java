package com.example.gateway17;

import android.content.Context;
import android.content.SharedPreferences;

/** إعدادات التطبيق: السر، فلتر المرسل، اسم المزود، طريقة الدفع، والتشغيل. */
public final class Prefs {

    private static final String FILE = "gateway17";
    private static final String K_SECRET = "secret";
    private static final String K_SENDER = "sender";
    private static final String K_PROVIDER = "provider";
    private static final String K_METHOD = "method";
    private static final String K_ENABLED = "enabled";

    public static final String DEFAULT_METHOD = "محفظة إلكترونية";

    private Prefs() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String secret(Context c) {
        String stored = sp(c).getString(K_SECRET, "").trim();
        if (!stored.isEmpty()) return stored;
        // لو المستخدم ما كتبش سر، نستخدم السر المدمج وقت البناء (لو موجود)
        return BuildConfig.INGEST_SECRET == null ? "" : BuildConfig.INGEST_SECRET.trim();
    }

    public static void setSecret(Context c, String v) {
        sp(c).edit().putString(K_SECRET, v == null ? "" : v.trim()).commit();
    }

    public static String sender(Context c) {
        return sp(c).getString(K_SENDER, "").trim();
    }

    public static void setSender(Context c, String v) {
        sp(c).edit().putString(K_SENDER, v == null ? "" : v.trim()).commit();
    }

    public static String provider(Context c) {
        return sp(c).getString(K_PROVIDER, "").trim();
    }

    public static void setProvider(Context c, String v) {
        sp(c).edit().putString(K_PROVIDER, v == null ? "" : v.trim()).commit();
    }

    public static String method(Context c) {
        String v = sp(c).getString(K_METHOD, "").trim();
        return v.isEmpty() ? DEFAULT_METHOD : v;
    }

    public static void setMethod(Context c, String v) {
        sp(c).edit().putString(K_METHOD, v == null ? "" : v.trim()).commit();
    }

    public static boolean enabled(Context c) {
        return sp(c).getBoolean(K_ENABLED, true);
    }

    public static void setEnabled(Context c, boolean v) {
        sp(c).edit().putBoolean(K_ENABLED, v).commit();
    }

    /** كل الإعدادات المطلوبة موجودة قبل أي إرسال؟ */
    public static boolean ready(Context c) {
        return enabled(c) && !secret(c).isEmpty() && !sender(c).isEmpty() && !provider(c).isEmpty();
    }
}
