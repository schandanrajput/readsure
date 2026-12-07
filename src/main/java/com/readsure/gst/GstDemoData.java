package com.readsure.gst;

import com.readsure.gst.Reconciler.Entry;
import com.readsure.gst.Reconciler.Reason;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Builds a fake supplier statement from our books by deliberately injecting known problems.
 * Because we know what we broke, the evaluation can check that the reconciler finds each one.
 */
public final class GstDemoData {

    private GstDemoData() {
    }

    public record Case(Entry books, Entry supplier, Reason expected) {
    }

    /** Six rotating situations, plus two invoices the supplier reports that we never booked. */
    public static List<Case> build(List<Entry> books) {
        List<Case> cases = new ArrayList<>();
        for (int i = 0; i < books.size(); i++) {
            Entry b = books.get(i);
            String ref = "s" + (i + 1);
            switch (i % 6) {
                case 0 -> cases.add(new Case(b, copy(b, ref, b.invoiceNo(), b.date() == null ? null : b.date(), b.tax()), Reason.MATCHED));
                case 1 -> cases.add(new Case(b, copy(b, ref, slash(b.invoiceNo()), b.date(), b.tax()), Reason.MATCHED_FORMAT_DIFF));
                case 2 -> cases.add(new Case(b, copy(b, ref, b.invoiceNo(), b.date(), b.tax() == null ? null : b.tax().subtract(new BigDecimal("125.50"))), Reason.TAX_AMOUNT_DIFF));
                case 3 -> cases.add(new Case(b, null, Reason.NOT_IN_SUPPLIER_STATEMENT));
                case 4 -> cases.add(new Case(b, copy(b, ref, bumpLastDigit(b.invoiceNo()), b.date(), b.tax()), Reason.POSSIBLE_INVOICE_NO_TYPO));
                default -> cases.add(new Case(b, copy(b, ref, b.invoiceNo(), b.date() == null ? null : b.date().plusDays(45), b.tax()), Reason.DATE_PERIOD_DIFF));
            }
        }
        cases.add(new Case(null, new Entry("x1", "Zenith Trading Co", "ZT-7781", java.time.LocalDate.of(2026, 5, 11),
                new BigDecimal("40000.00"), new BigDecimal("7200.00")), Reason.NOT_IN_BOOKS));
        cases.add(new Case(null, new Entry("x2", "Kaveri Stationers", "KS/0042", java.time.LocalDate.of(2026, 6, 3),
                new BigDecimal("12500.00"), new BigDecimal("1500.00")), Reason.NOT_IN_BOOKS));
        return cases;
    }

    public static List<Entry> supplierSide(List<Case> cases) {
        List<Entry> out = new ArrayList<>();
        for (Case c : cases) if (c.supplier() != null) out.add(c.supplier());
        return out;
    }

    private static Entry copy(Entry b, String ref, String invoiceNo, java.time.LocalDate date, BigDecimal tax) {
        return new Entry(ref, b.party(), invoiceNo, date, b.taxable(), tax);
    }

    private static String slash(String no) {
        if (no == null) return null;
        return no.contains("-") ? no.replace('-', '/') : no + "/";
    }

    private static String bumpLastDigit(String no) {
        if (no == null || no.isEmpty()) return no;
        char last = no.charAt(no.length() - 1);
        char next = Character.isDigit(last) ? (char) ('0' + ((last - '0' + 3) % 10)) : 'X';
        return no.substring(0, no.length() - 1) + next;
    }
}
