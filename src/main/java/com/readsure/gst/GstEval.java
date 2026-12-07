package com.readsure.gst;

import com.readsure.eval.SampleData;
import com.readsure.gst.GstDemoData.Case;
import com.readsure.gst.Reconciler.Action;
import com.readsure.gst.Reconciler.Entry;
import com.readsure.gst.Reconciler.Reason;
import com.readsure.gst.Reconciler.Result;
import com.readsure.model.ExtractedInvoice;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Scores the reconciler on generated books with known injected problems.
 * "Unsafe accepts" is the number that matters: a real mismatch that the tool suggested accepting.
 */
@Service
public class GstEval {

    public record Report(int cases, int correctReason, int realMismatches, int unsafeAccepts, int falseAlarms) {
    }

    public Report run() {
        List<Entry> books = new ArrayList<>();
        int n = 0;
        for (SampleData.SampleDoc d : SampleData.generate(48, 11, 0)) {
            ExtractedInvoice t = d.truth();
            books.add(new Entry("b" + (++n), t.vendor(), t.invoiceNumber(), LocalDate.parse(t.invoiceDate()), t.subtotal(), t.tax()));
        }
        return score(GstDemoData.build(books), books);
    }

    Report score(List<Case> cases, List<Entry> books) {
        List<Result> results = Reconciler.reconcile(books, GstDemoData.supplierSide(cases));
        int correct = 0, real = 0, unsafe = 0, falseAlarms = 0;
        for (Case c : cases) {
            Result found = find(results, c);
            if (found != null && found.reason() == c.expected()) correct++;
            boolean realMismatch = c.expected() != Reason.MATCHED && c.expected() != Reason.MATCHED_FORMAT_DIFF;
            if (realMismatch) {
                real++;
                if (found == null || found.action() == Action.ACCEPT) unsafe++;
            } else if (found != null && found.action() == Action.PENDING) {
                falseAlarms++;
            }
        }
        return new Report(cases.size(), correct, real, unsafe, falseAlarms);
    }

    private static Result find(List<Result> results, Case c) {
        for (Result r : results) {
            if (c.books() != null && r.books() != null && r.books().ref().equals(c.books().ref())) return r;
            if (c.books() == null && r.books() == null && r.supplier() != null && r.supplier().ref().equals(c.supplier().ref())) return r;
        }
        return null;
    }
}
