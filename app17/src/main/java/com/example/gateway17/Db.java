package com.example.gateway17;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import java.util.ArrayList;
import java.util.List;

/** تخزين محلي صغير: طابور الإرسال + سجل آخر النتائج (بدون أي مكتبة قاعدة بيانات). */
public final class Db extends SQLiteOpenHelper {

    private static final String NAME = "gateway17.db";
    private static final int VERSION = 1;
    private static Db instance;

    public static final class Row {
        public long id;
        public String body;
        public int attempts;
    }

    private Db(Context c) {
        super(c.getApplicationContext(), NAME, null, VERSION);
    }

    public static synchronized Db get(Context c) {
        if (instance == null) instance = new Db(c);
        return instance;
    }

    @Override
    public void onCreate(SQLiteDatabase db) {
        db.execSQL("CREATE TABLE outbox ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "body TEXT NOT NULL,"
                + "created_at INTEGER NOT NULL,"
                + "attempts INTEGER NOT NULL DEFAULT 0,"
                + "next_at INTEGER NOT NULL,"
                + "last_error TEXT)");
        db.execSQL("CREATE TABLE log ("
                + "id INTEGER PRIMARY KEY AUTOINCREMENT,"
                + "ts INTEGER NOT NULL,"
                + "kind TEXT,"
                + "text TEXT,"
                + "result TEXT)");
    }

    @Override
    public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
        // لا ترحيل في الإصدار الأول
    }

    public long enqueue(String body) {
        ContentValues v = new ContentValues();
        long now = System.currentTimeMillis();
        v.put("body", body);
        v.put("created_at", now);
        v.put("attempts", 0);
        v.put("next_at", now);
        return getWritableDatabase().insert("outbox", null, v);
    }

    public List<Row> due(long now, int limit) {
        List<Row> out = new ArrayList<Row>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT id, body, attempts FROM outbox WHERE next_at <= ? ORDER BY next_at ASC LIMIT " + limit,
                new String[]{String.valueOf(now)});
        try {
            while (c.moveToNext()) {
                Row r = new Row();
                r.id = c.getLong(0);
                r.body = c.getString(1);
                r.attempts = c.getInt(2);
                out.add(r);
            }
        } finally {
            c.close();
        }
        return out;
    }

    public long nextDueAt() {
        Cursor c = getReadableDatabase().rawQuery("SELECT MIN(next_at) FROM outbox", null);
        try {
            if (c.moveToNext() && !c.isNull(0)) return c.getLong(0);
        } finally {
            c.close();
        }
        return 0L;
    }

    public int pendingCount() {
        Cursor c = getReadableDatabase().rawQuery("SELECT COUNT(*) FROM outbox", null);
        try {
            if (c.moveToNext()) return c.getInt(0);
        } finally {
            c.close();
        }
        return 0;
    }

    public void markSent(long id) {
        getWritableDatabase().delete("outbox", "id = ?", new String[]{String.valueOf(id)});
    }

    public void markFailed(long id, int attempts, long nextAt, String error) {
        ContentValues v = new ContentValues();
        v.put("attempts", attempts);
        v.put("next_at", nextAt);
        v.put("last_error", error == null ? "" : error);
        getWritableDatabase().update("outbox", v, "id = ?", new String[]{String.valueOf(id)});
    }

    public void log(String kind, String text, String result) {
        ContentValues v = new ContentValues();
        v.put("ts", System.currentTimeMillis());
        v.put("kind", kind == null ? "" : kind);
        v.put("text", text == null ? "" : text);
        v.put("result", result == null ? "" : result);
        getWritableDatabase().insert("log", null, v);
        // نحتفظ بآخر 200 سطر فقط
        getWritableDatabase().execSQL("DELETE FROM log WHERE id NOT IN (SELECT id FROM log ORDER BY id DESC LIMIT 200)");
    }

    public List<String> recentLog(int limit) {
        List<String> out = new ArrayList<String>();
        Cursor c = getReadableDatabase().rawQuery(
                "SELECT ts, kind, text, result FROM log ORDER BY id DESC LIMIT " + limit, null);
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("MM-dd HH:mm:ss", java.util.Locale.US);
        try {
            while (c.moveToNext()) {
                String line = f.format(new java.util.Date(c.getLong(0)))
                        + "  " + c.getString(1)
                        + (c.getString(2) == null || c.getString(2).isEmpty() ? "" : "  | " + c.getString(2).replace("\n", " / "))
                        + "  →  " + (c.getString(3) == null ? "" : c.getString(3).replace("\n", " / "));
                out.add(line);
            }
        } finally {
            c.close();
        }
        return out;
    }
}
