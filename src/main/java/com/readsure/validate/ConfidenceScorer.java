package com.readsure.validate;

import com.readsure.model.DocStatus;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Overall confidence = the weakest required field, cut by 30% for every failed rule.
 * One weak field is enough to send a document to a person, the same way one weak digit
 * lowers a whole meter reading.
 */
@Component
public class ConfidenceScorer {

    private static final List<String> REQUIRED = List.of("vendor", "invoiceNumber", "invoiceDate", "total");

    private final double threshold;

    public ConfidenceScorer(@Value("${readsure.review-threshold}") double threshold) {
        this.threshold = threshold;
    }

    public double score(ExtractedInvoice inv, List<Issue> issues) {
        double weakest = 1.0;
        for (String f : REQUIRED) {
            weakest = Math.min(weakest, inv.confidenceOf(f));
        }
        return weakest * Math.pow(0.7, issues.size());
    }

    public DocStatus decide(double confidence, List<Issue> issues) {
        return issues.isEmpty() && confidence >= threshold ? DocStatus.AUTO_ACCEPTED : DocStatus.NEEDS_REVIEW;
    }
}
