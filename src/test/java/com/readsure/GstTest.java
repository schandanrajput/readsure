package com.readsure;

import com.readsure.gst.GstEval;
import com.readsure.gst.Reconciler;
import com.readsure.gst.Reconciler.Action;
import com.readsure.gst.Reconciler.Entry;
import com.readsure.gst.Reconciler.Reason;
import com.readsure.gst.Reconciler.Result;
import com.readsure.gst.StatementCsv;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GstTest {

    private static Entry e(String ref, String party, String no, String date, String taxable, String tax) {
        return new Entry(ref, party, no, LocalDate.parse(date), new BigDecimal(taxable), new BigDecimal(tax));
    }

    private static Reason only(List<Entry> books, List<Entry> sup) {
        List<Result> r = Reconciler.reconcile(books, sup);
        assertEquals(1, r.size(), r.toString());
        return r.get(0).reason();
    }

    @Test
    void identicalInvoiceMatches() {
        assertEquals(Reason.MATCHED, only(
                List.of(e("b1", "Acme Pvt Ltd", "INV-1", "2026-03-01", "1000", "180")),
                List.of(e("s1", "Acme Pvt Ltd", "INV-1", "2026-03-01", "1000", "180"))));
    }

    @Test
    void invoiceNumberWrittenDifferentlyStillMatches() {
        assertEquals(Reason.MATCHED_FORMAT_DIFF, only(
                List.of(e("b1", "Acme Pvt Ltd", "INV-2026-0156", "2026-03-01", "1000", "180")),
                List.of(e("s1", "ACME PRIVATE LIMITED", "inv/2026/156", "2026-03-01", "1000", "180"))));
    }

    @Test
    void differentGstAmountIsNeverAccepted() {
        List<Result> r = Reconciler.reconcile(
                List.of(e("b1", "Acme", "INV-1", "2026-03-01", "1000", "180")),
                List.of(e("s1", "Acme", "INV-1", "2026-03-01", "1000", "90")));
        assertEquals(Reason.TAX_AMOUNT_DIFF, r.get(0).reason());
        assertEquals(Action.PENDING, r.get(0).action());
    }

    @Test
    void roundingWithinOneRupeeIsTolerated() {
        assertEquals(Reason.MATCHED, only(
                List.of(e("b1", "Acme", "INV-1", "2026-03-01", "1000", "180.00")),
                List.of(e("s1", "Acme", "INV-1", "2026-03-01", "1000", "180.60"))));
    }

    @Test
    void missingAtSupplierAndMissingInBooks() {
        List<Result> r = Reconciler.reconcile(
                List.of(e("b1", "Acme", "INV-1", "2026-03-01", "1000", "180")),
                List.of(e("s1", "Other Traders", "X-9", "2026-03-02", "500", "90")));
        assertEquals(2, r.size());
        assertTrue(r.stream().anyMatch(x -> x.reason() == Reason.NOT_IN_SUPPLIER_STATEMENT));
        assertTrue(r.stream().anyMatch(x -> x.reason() == Reason.NOT_IN_BOOKS));
    }

    @Test
    void similarNumberWithSameAmountsIsFlaggedAsTypoNotAccepted() {
        List<Result> r = Reconciler.reconcile(
                List.of(e("b1", "Acme", "INV-2026-0156", "2026-03-01", "1000", "180")),
                List.of(e("s1", "Acme", "INV-2026-0159", "2026-03-01", "1000", "180")));
        assertEquals(Reason.POSSIBLE_INVOICE_NO_TYPO, r.get(0).reason());
        assertEquals(Action.PENDING, r.get(0).action());
    }

    @Test
    void sameNumberFromDifferentSuppliersIsNotMatched() {
        List<Result> r = Reconciler.reconcile(
                List.of(e("b1", "Acme Traders", "INV-1", "2026-03-01", "1000", "180")),
                List.of(e("s1", "Zenith Steel", "INV-1", "2026-03-01", "1000", "180")));
        assertTrue(r.stream().noneMatch(x -> x.action() == Action.ACCEPT), r.toString());
    }

    @Test
    void csvRoundTripAndBadInput() {
        List<Entry> in = List.of(e("s1", "Acme, Pvt \"Ltd\"", "INV-1", "2026-03-01", "1000.50", "180.09"));
        List<Entry> back = StatementCsv.parse(StatementCsv.write(in));
        assertEquals("Acme, Pvt \"Ltd\"", back.get(0).party());
        assertEquals(new BigDecimal("180.09"), back.get(0).tax());
        assertThrows(IllegalArgumentException.class, () -> StatementCsv.parse("a,b,c\n1,2,3"));
        assertThrows(IllegalArgumentException.class, () -> StatementCsv.parse(StatementCsv.HEADER + "\nAcme,INV-1,notadate,1,1"));
    }

    @Test
    void evaluationFindsEveryInjectedProblem() {
        GstEval.Report r = new GstEval().run();
        assertEquals(0, r.unsafeAccepts(), r.toString());
        assertEquals(0, r.falseAlarms(), r.toString());
        assertEquals(r.cases(), r.correctReason(), r.toString());
    }
}
