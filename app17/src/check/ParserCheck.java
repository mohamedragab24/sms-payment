import com.example.gateway17.SmsParser;

public class ParserCheck {
    static int fails = 0;

    static void eq(String label, Object got, Object want) {
        boolean ok = (got == null ? want == null : got.equals(want));
        if (!ok) fails++;
        System.out.println((ok ? "OK   " : "FAIL ") + label + " -> " + got + (ok ? "" : "  (want " + want + ")"));
    }

    public static void main(String[] args) {
        String vf = "تم استلام 500.00 جنيه من 01012345678.\nرقم العملية 123456789\nرصيدك الحالي 120.50 جنيه";
        eq("amount vf", SmsParser.findAmount(vf), Double.valueOf(500.0));
        eq("txid vf", SmsParser.findTransactionId(vf), "123456789");
        eq("from vf", SmsParser.findFromNumber(vf), null);

        String ar = "تم استلام مبلغ ٢٥٠ جنيه من رقم ٠١٠٩٨٧٦٥٤٣٢ رقم العملية: 987654321";
        eq("amount arabic-indic", SmsParser.findAmount(ar), Double.valueOf(250.0));
        eq("txid ar", SmsParser.findTransactionId(ar), "987654321");
        eq("from ar", SmsParser.findFromNumber(ar), "01098765432");

        String cashback = "تم استلام 100 جنيه. وكمان هيجيلك لحد 100ج كاش باك";
        eq("amount ignores cashback", SmsParser.findAmount(cashback), Double.valueOf(100.0));

        String en = "You received EGP 75.5 from 01011112222. Transaction ID TXN99881. Balance 3.00 EGP";
        eq("amount en", SmsParser.findAmount(en), Double.valueOf(75.5));
        eq("txid en", SmsParser.findTransactionId(en), "TXN99881");

        eq("sender match exact", SmsParser.senderMatches("VF-Cash", "VF-Cash", "فودافون كاش"), Boolean.TRUE);
        eq("sender match normalized", SmsParser.senderMatches("VF-Cash ", "vf cash", "فودافون كاش"), Boolean.TRUE);
        eq("sender match by provider name", SmsParser.senderMatches("فودافون كاش", "", "فودافون كاش"), Boolean.TRUE);
        eq("sender mismatch", SmsParser.senderMatches("ET-Cash", "VF-Cash", "فودافون كاش"), Boolean.FALSE);

        String text = SmsParser.buildText("123", 500.0, "2026-12-14 15:00:00", "01012345678", "فودافون كاش", "محفظة إلكترونية");
        System.out.println("--- formatted text ---\n" + text + "\n----------------------");

        System.out.println(fails == 0 ? "ALL PASS" : ("FAILURES: " + fails));
        if (fails > 0) System.exit(1);
    }
}
