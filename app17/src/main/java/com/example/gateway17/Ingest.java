package com.example.gateway17;

import android.content.Context;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;

/** إرسال نص العملية إلى /api/payments/ingest بنفس الهيدر ونفس JSON. */
public final class Ingest {

    public static final String ENDPOINT = "https://" + Tls.HOST + "/api/payments/ingest";

    public static final class Result {
        public final boolean ok;
        public final int code;
        public final String body;
        public final String error;

        Result(boolean ok, int code, String body, String error) {
            this.ok = ok;
            this.code = code;
            this.body = body == null ? "" : body;
            this.error = error == null ? "" : error;
        }

        /** نص مختصر يظهر في السجل والشاشة. */
        public String summary() {
            if (!ok && !error.isEmpty()) return "فشل: " + error;
            String trimmed = body.trim();
            if (trimmed.length() > 400) trimmed = trimmed.substring(0, 400) + "…";
            return (ok ? "نجح" : "رفض") + " (" + code + ") " + trimmed;
        }
    }

    private Ingest() {
    }

    public static Result post(Context ctx, String secret, String text) {
        HttpsURLConnection conn = null;
        try {
            URL url = new URL(ENDPOINT);
            conn = (HttpsURLConnection) url.openConnection();
            conn.setSSLSocketFactory(Tls.socketFactory(ctx));
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(30000);
            conn.setRequestMethod("POST");
            conn.setDoOutput(true);
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
            conn.setRequestProperty("Accept", "application/json");
            conn.setRequestProperty("x-ingest-secret", secret);
            // أي تحويل = فشل: الطلب فيه السر، وممنوع يتبعت لهوست تاني (نفس حماية التطبيق القديم)
            conn.setInstanceFollowRedirects(false);

            String payload = "{\"text\":" + quote(text) + "}";
            byte[] bytes = payload.getBytes("UTF-8");
            conn.setFixedLengthStreamingMode(bytes.length);
            OutputStream out = conn.getOutputStream();
            try {
                out.write(bytes);
                out.flush();
            } finally {
                out.close();
            }

            int code = conn.getResponseCode();
            if (code >= 300 && code < 400) {
                String location = conn.getHeaderField("Location");
                return new Result(false, code, "", "الموقع رد بتحويل (" + code + ") — الطلب ما اتبعتش للوجهة"
                        + (location == null || location.isEmpty() ? "" : ": " + location));
            }
            InputStream in = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
            String body = in == null ? "" : read(in);
            boolean ok = code >= 200 && code < 300;
            return new Result(ok, code, body, ok ? "" : ("HTTP " + code));
        } catch (Exception e) {
            String detail = e.getClass().getSimpleName() + ": " + e.getMessage();
            if (!Tls.lastError.isEmpty()) detail = detail + " / " + Tls.lastError;
            return new Result(false, 0, "", detail);
        } finally {
            if (conn != null) {
                try {
                    conn.disconnect();
                } catch (Exception ignored) {
                }
            }
        }
    }

    /** JSON string escape بدون أي مكتبة (بدل org.json). */
    static String quote(String s) {
        StringBuilder b = new StringBuilder(s.length() + 16);
        b.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"':
                    b.append("\\\"");
                    break;
                case '\\':
                    b.append("\\\\");
                    break;
                case '\n':
                    b.append("\\n");
                    break;
                case '\r':
                    b.append("\\r");
                    break;
                case '\t':
                    b.append("\\t");
                    break;
                case '\b':
                    b.append("\\b");
                    break;
                case '\f':
                    b.append("\\f");
                    break;
                default:
                    if (c < 0x20) {
                        b.append(String.format("\\u%04x", (int) c));
                    } else {
                        b.append(c);
                    }
            }
        }
        b.append('"');
        return b.toString();
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        byte[] chunk = new byte[4096];
        int n;
        while ((n = in.read(chunk)) > 0) {
            buf.write(chunk, 0, n);
            if (buf.size() > 8192) break;
        }
        in.close();
        return new String(buf.toByteArray(), "UTF-8");
    }
}
