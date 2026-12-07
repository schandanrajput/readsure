package com.readsure;

import com.readsure.model.DocStatus;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.model.LineItem;
import com.readsure.validate.ConfidenceScorer;
import com.readsure.validate.InvoiceValidator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ValidationTest {

    private final InvoiceValidator validator = new InvoiceValidator();
    private final ConfidenceScorer scorer = new ConfidenceScorer(0.85);

    private ExtractedInvoice invoice(String total) {
        LineItem item = new LineItem("Widget", new BigDecimal("2"), new BigDecimal("50.00"), new BigDecimal("100.00"));
        Map<String, Double> conf = Map.of("vendor", 0.95, "invoiceNumber", 0.95, "invoiceDate", 0.95, "total", 0.95);
        return new ExtractedInvoice("Acme Ltd", "INV-1", "2026-03-01", "USD",
                new BigDecimal("100.00"), new BigDecimal("18.00"), new BigDecimal(total), List.of(item), conf);
    }

    @Test
    void consistentInvoiceHasNoIssuesAndIsAutoAccepted() {
        ExtractedInvoice inv = invoice("118.00");
        List<Issue> issues = validator.validate(inv);
        assertTrue(issues.isEmpty(), issues.toString());
        assertEquals(DocStatus.AUTO_ACCEPTED, scorer.decide(scorer.score(inv, issues), issues));
    }

    @Test
    void wrongPrintedTotalIsFlaggedForReview() {
        ExtractedInvoice inv = invoice("181.00");
        List<Issue> issues = validator.validate(inv);
        assertFalse(issues.isEmpty());
        assertEquals(DocStatus.NEEDS_REVIEW, scorer.decide(scorer.score(inv, issues), issues));
    }

    @Test
    void confidencePenalisesEachIssue() {
        ExtractedInvoice inv = invoice("118.00");
        double clean = scorer.score(inv, List.of());
        double withOne = scorer.score(inv, List.of(new Issue("total", "x", "y")));
        assertEquals(clean * 0.7, withOne, 1e-9);
    }
}
