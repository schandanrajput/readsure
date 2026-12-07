package com.readsure.gst;

import com.readsure.gst.Reconciler.Reason;
import com.readsure.gst.Reconciler.Result;

import java.math.BigDecimal;
import java.util.List;

/**
 * Plain-language explanations, the rules they rest on, and a draft message to the supplier.
 * The rule summaries are short paraphrases for orientation. They are NOT legal or tax advice:
 * a chartered accountant must confirm them before anyone acts on them.
 */
public final class GstRules {

    private GstRules() {
    }

    public record Rule(String id, String title, String summary, String source) {
    }

    static final Rule ITC_IN_2B = new Rule("R1", "Credit only for what the supplier reported",
            "Input tax credit is allowed only if the invoice details were furnished by the supplier and are reflected in the recipient's GSTR-2B.",
            "CGST Act 2017, section 16(2)(aa)");
    static final Rule CAP_2B = new Rule("R2", "Claim no more than GSTR-2B shows",
            "The credit availed in GSTR-3B should not exceed the credit available in GSTR-2B.",
            "CGST Rules 2017, rule 36(4)");
    static final Rule TIME_LIMIT = new Rule("R3", "Time limit to claim",
            "Credit for an invoice can be claimed only up to a cut-off date after the end of the financial year (30 November following the year, or the annual return date if earlier).",
            "CGST Act 2017, section 16(4)");
    static final Rule SUPPLIER_AMENDS = new Rule("R4", "Supplier corrects its own return",
            "Wrong details in a supplier's outward return are corrected by the supplier through amendments in later returns. The buyer cannot edit the supplier's figures.",
            "CGST Act 2017, section 37(3)");
    static final Rule IMS = new Rule("R5", "Invoice Management System (IMS)",
            "On the GST portal the recipient can mark each supplier invoice Accept, Reject or Pending before filing the return. Pending invoices can be revisited in a later period.",
            "GSTN advisory on IMS (2024)");

    public static List<Rule> rulesFor(Reason reason) {
        return switch (reason) {
            case MATCHED, MATCHED_FORMAT_DIFF -> List.of(ITC_IN_2B);
            case TAX_AMOUNT_DIFF, TAXABLE_VALUE_DIFF -> List.of(ITC_IN_2B, CAP_2B, SUPPLIER_AMENDS);
            case DATE_PERIOD_DIFF -> List.of(ITC_IN_2B, TIME_LIMIT);
            case POSSIBLE_INVOICE_NO_TYPO -> List.of(ITC_IN_2B, SUPPLIER_AMENDS, IMS);
            case NOT_IN_SUPPLIER_STATEMENT -> List.of(ITC_IN_2B, CAP_2B, TIME_LIMIT);
            case NOT_IN_BOOKS -> List.of(IMS, ITC_IN_2B);
        };
    }

    public static String label(Reason r) {
        return switch (r) {
            case MATCHED -> "Matched";
            case MATCHED_FORMAT_DIFF -> "Matched (number written differently)";
            case TAX_AMOUNT_DIFF -> "GST amount differs";
            case TAXABLE_VALUE_DIFF -> "Taxable value differs";
            case DATE_PERIOD_DIFF -> "Different month";
            case POSSIBLE_INVOICE_NO_TYPO -> "Invoice number looks mistyped";
            case NOT_IN_SUPPLIER_STATEMENT -> "Supplier has not reported it";
            case NOT_IN_BOOKS -> "Reported by supplier, not in our books";
        };
    }

    public static String explain(Result r) {
        var b = r.books();
        var s = r.supplier();
        return switch (r.reason()) {
            case MATCHED -> "Our books and the supplier's statement agree on the invoice number, amounts and month.";
            case MATCHED_FORMAT_DIFF -> "Same invoice, but the number is written differently (" + b.invoiceNo() + " in our books, "
                    + s.invoiceNo() + " in the statement). Amounts agree, so credit can be taken.";
            case TAX_AMOUNT_DIFF -> "The supplier reported GST of " + money(s.tax()) + " but our books show " + money(b.tax())
                    + " (difference " + money(b.tax().subtract(s.tax()).abs()) + "). Only the supplier-reported amount is safe to claim until the supplier corrects it.";
            case TAXABLE_VALUE_DIFF -> "GST agrees but the taxable value differs: " + money(b.taxable()) + " in our books, "
                    + money(s.taxable()) + " in the statement. Check which one is right.";
            case DATE_PERIOD_DIFF -> "Amounts agree, but the invoice is dated " + b.date() + " in our books and " + s.date()
                    + " in the statement, which falls in a different month. Credit belongs to the period where it appears.";
            case POSSIBLE_INVOICE_NO_TYPO -> "No invoice matches by number, but the supplier reported an invoice with identical amounts and a very similar number ("
                    + s.invoiceNo() + " versus " + b.invoiceNo() + "). Likely a typing slip on one side.";
            case NOT_IN_SUPPLIER_STATEMENT -> "Our books have this invoice but the supplier has not reported it. Credit of " + money(b.tax())
                    + " should not be claimed until it appears in the statement.";
            case NOT_IN_BOOKS -> "The supplier reported an invoice (" + s.invoiceNo() + ", GST " + money(s.tax())
                    + ") that we have no record of. Check whether it is really our purchase: accept if yes, reject if not.";
        };
    }

    public static String suggestion(Result r) {
        return switch (r.reason()) {
            case MATCHED, MATCHED_FORMAT_DIFF -> "Accept";
            case NOT_IN_BOOKS -> "Keep pending, then accept or reject after checking";
            default -> "Keep pending until the difference is resolved";
        };
    }

    /** A short message a person can edit and send. Never sent automatically. */
    public static String draftReply(Result r) {
        var b = r.books();
        var s = r.supplier();
        String party = b != null ? b.party() : s.party();
        String head = "Dear " + party + ",\n\n";
        String tail = "\n\nPlease confirm and, if needed, correct this in your return so that it reflects in our GSTR-2B.\n\nRegards";
        return switch (r.reason()) {
            case MATCHED, MATCHED_FORMAT_DIFF -> "No message needed.";
            case TAX_AMOUNT_DIFF -> head + "For invoice " + b.invoiceNo() + " dated " + b.date() + ", your return shows GST of " + money(s.tax())
                    + " while the invoice we hold shows " + money(b.tax()) + "." + tail;
            case TAXABLE_VALUE_DIFF -> head + "For invoice " + b.invoiceNo() + ", your return shows a taxable value of " + money(s.taxable())
                    + " while our copy shows " + money(b.taxable()) + "." + tail;
            case DATE_PERIOD_DIFF -> head + "Invoice " + b.invoiceNo() + " is dated " + b.date() + " on our copy but " + s.date()
                    + " in your return. Please confirm the correct date." + tail;
            case POSSIBLE_INVOICE_NO_TYPO -> head + "Our invoice " + b.invoiceNo() + " appears in your return as " + s.invoiceNo()
                    + ". Please confirm which number is correct." + tail;
            case NOT_IN_SUPPLIER_STATEMENT -> head + "We hold invoice " + b.invoiceNo() + " dated " + b.date() + " for GST of " + money(b.tax())
                    + ", but it does not appear in the details reported against our GSTIN. Please check and report it." + tail;
            case NOT_IN_BOOKS -> "Internal note: invoice " + s.invoiceNo() + " from " + party + " (GST " + money(s.tax())
                    + ") appears in the statement but not in our books. Verify the purchase before accepting.";
        };
    }

    private static String money(BigDecimal v) {
        return v == null ? "n/a" : "Rs " + v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }
}
