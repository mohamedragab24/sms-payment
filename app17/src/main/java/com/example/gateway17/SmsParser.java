package com.example.gateway17;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * تحليل نص رسالة التحويل: المبلغ، رقم العملية، رقم المحوِّل.
 * نفس قواعد التطبيق القديم (SmsParser.kt) حتى يفضل نفس النص المنسَّق المرسل للسيرفر.
 */
public final class SmsParser {

    private SmsParser() {
    }

    /** تحويل الأرقام العربية/الفارسية إلى لاتينية وتوحيد الفاصلة العشرية. */
    public static String normalizeDigits(String s) {
        if (s == null) return "";
        StringBuilder b = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '٠' && c <= '٩') {
                b.append((char) ('0' + (c - '٠')));
            } else if (c >= '۰' && c <= '۹') {
                b.append((char) ('0' + (c - '۰')));
            } else if (c == '٫') {
                b.append('.');
            } else {
                b.append(c);
            }
        }
        return b.toString();
    }

    /** مفتاح مقارنة: أرقام لاتينية، حروف صغيرة، بدون مسافات وعلامات. */
    static String key(String s) {
        String n = normalizeDigits(s).toLowerCase().trim();
        StringBuilder b = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.isLetterOrDigit(c)) b.append(c);
        }
        return b.toString();
    }

    private static final Pattern[] NOISE = new Pattern[]{
            Pattern.compile("(?i)https?://\\S+"),
            Pattern.compile("(?i)(?:رصيد|balance)[^0-9]{0,40}[0-9][0-9,]*(?:\\.[0-9]+)?\\s*(?:EGP|جنيه|جنية|ج)?"),
            Pattern.compile("(?i)(?:وزود فرصك|وكمان هيجيلك|كاش ?باك|cashback).*")
    };

    private static final Pattern[] AMOUNT = new Pattern[]{
            Pattern.compile("(?i)(?:تم استلام|استلمت|استلام|received|deposit|credited|ايداع|إيداع|تحويل مبلغ|مبلغ|amount|amt)[^0-9]{0,40}([0-9][0-9]*(?:\\.[0-9]{1,2})?)"),
            Pattern.compile("(?i)([0-9][0-9]*(?:\\.[0-9]{1,2})?)\\s*(?:EGP|جنيه|جنية|ج\\b)"),
            Pattern.compile("(?i)(?:EGP|جنيه|جنية)\\s*([0-9][0-9]*(?:\\.[0-9]{1,2})?)")
    };

    /** المبلغ المستلم (مع تجاهل الرصيد والعروض). */
    public static Double findAmount(String body) {
        if (body == null) return null;
        String text = normalizeDigits(body).replace(",", "");
        for (Pattern p : NOISE) text = p.matcher(text).replaceAll(" ");
        for (Pattern p : AMOUNT) {
            Matcher m = p.matcher(text);
            if (!m.find()) continue;
            try {
                return Double.valueOf(m.group(1));
            } catch (Exception ignored) {
            }
        }
        return null;
    }

    private static final Pattern[] TXID = new Pattern[]{
            Pattern.compile("(?i)(?:رقم\\s*العملية|رقم\\s*العمليه|transaction\\s*(?:id|no|number)|txn\\s*(?:id|no))\\s*[:#-]?\\s*([A-Za-z0-9_-]+)"),
            Pattern.compile("(?i)(?:عملية|عمليه)\\s*(?:رقم|#)\\s*[:#-]?\\s*([A-Za-z0-9_-]+)")
    };

    public static String findTransactionId(String body) {
        if (body == null) return null;
        String text = normalizeDigits(body);
        for (Pattern p : TXID) {
            Matcher m = p.matcher(text);
            if (m.find()) return m.group(1);
        }
        return null;
    }

    private static final Pattern[] FROM = new Pattern[]{
            Pattern.compile("(?i)(?:من\\s*(?:رقم|الرقم)|from\\s*(?:number|no|phone))\\s*[:#-]?\\s*(\\+?[0-9][0-9 -]{6,})"),
            Pattern.compile("(?i)(?:sender|المرسل)\\s*[:#-]?\\s*(\\+?[0-9][0-9 -]{6,})")
    };

    public static String findFromNumber(String body) {
        if (body == null) return null;
        String text = normalizeDigits(body);
        for (Pattern p : FROM) {
            Matcher m = p.matcher(text);
            if (m.find()) return m.group(1).trim().replace(" ", "");
        }
        return null;
    }

    /**
     * هل الرسالة جاية من المرسل المضبوط؟ المطابقة على اسم المرسل كما يظهر في الرسالة
     * (مثال VF-Cash) أو على اسم المزود لو المرسل فاضي. مش بنعتمد على رقم الحساب
     * الموجود جوه نص الرسالة لأن أي رسالة عادية ممكن تحتويه.
     */
    public static boolean senderMatches(String sender, String configuredSender, String providerName) {
        String s = key(sender);
        if (s.isEmpty()) return false;
        String cs = key(configuredSender);
        String pn = key(providerName);
        return (!cs.isEmpty() && s.equals(cs)) || (!pn.isEmpty() && s.equals(pn));
    }

    /** نفس تنسيق النص اللي التطبيق القديم كان بيبعته للسيرفر. */
    public static String buildText(String txId, Double amount, String operationDate,
                                   String fromNumber, String providerName, String method) {
        StringBuilder b = new StringBuilder();
        b.append("رقم العملية: ").append(txId == null || txId.isEmpty() ? "غير متوفر" : txId).append('\n');
        b.append("المبلغ: ").append(amount == null ? "غير معروف" : formatAmount(amount)).append('\n');
        b.append("تاريخ العملية: ").append(operationDate).append('\n');
        b.append("من رقم: ").append(fromNumber == null || fromNumber.isEmpty() ? "غير معروف" : fromNumber).append('\n');
        b.append("مزود الخدمة: ").append(providerName);
        if (method != null && !method.trim().isEmpty()) b.append('\n').append("طريقة الدفع: ").append(method.trim());
        return b.toString();
    }

    static String formatAmount(double v) {
        if (v == Math.rint(v)) return String.valueOf((long) v);
        return String.format(java.util.Locale.US, "%.2f", v);
    }
}
