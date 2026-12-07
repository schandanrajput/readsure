package com.readsure.eval;

import com.readsure.eval.SampleData.SampleDoc;
import com.readsure.extract.ExtractionService;
import com.readsure.model.DocStatus;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.model.LineItem;
import com.readsure.rag.Facts;
import com.readsure.rag.Models.Answer;
import com.readsure.rag.Models.DocText;
import com.readsure.rag.Models.Scored;
import com.readsure.rag.RagService;
import com.readsure.validate.ConfidenceScorer;
import com.readsure.validate.InvoiceValidator;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Measures the system instead of trusting it: extraction accuracy against known answers, how often wrong readings
 * slip through unflagged ("silent errors"), and whether retrieval and answers are right.
 * Runs on generated fake invoices, so the numbers are reproducible and contain no real data.
 */
@Service
public class EvalService {

    public record ExtractionReport(int documents, double fieldAccuracy, int fullyCorrectDocs, int sentToReview,
                                   int inconsistentDocs, int inconsistentFlagged, int silentErrors, String extractor) {
    }

    public record RagReport(int questions, double retrievalHitAt3, double answerCorrect, int unanswerable,
                            int correctlyRefused, String mode) {
    }

    public record EvalReport(ExtractionReport extraction, RagReport rag) {
    }

    private static final String[] UNANSWERABLE = {
            "What is the weather forecast for tomorrow?", "Who is the prime minister of Canada?",
            "Explain how photosynthesis works", "Recommend a good laptop for gaming"};

    private final ExtractionService extraction;
    private final InvoiceValidator validator;
    private final ConfidenceScorer scorer;
    private final RagService rag;

    public EvalService(ExtractionService extraction, InvoiceValidator validator, ConfidenceScorer scorer, RagService rag) {
        this.extraction = extraction;
        this.validator = validator;
        this.scorer = scorer;
        this.rag = rag;
    }

    public EvalReport run() {
        List<SampleDoc> samples = SampleData.generate(40, 7, 5);
        return new EvalReport(evalExtraction(samples), evalRag(samples));
    }

    ExtractionReport evalExtraction(List<SampleDoc> samples) {
        int fieldsTotal = 0, fieldsCorrect = 0, fullyCorrect = 0, review = 0, inconsistent = 0, inconsistentFlagged = 0, silent = 0;
        for (SampleDoc s : samples) {
            ExtractedInvoice got = extraction.extractText(s.text()).invoice();
            List<Issue> issues = validator.validate(got);
            DocStatus status = scorer.decide(scorer.score(got, issues), issues);
            int correct = countCorrect(got, s.truth());
            fieldsTotal += 8;
            fieldsCorrect += correct;
            boolean allCorrect = correct == 8;
            if (allCorrect) fullyCorrect++;
            if (status == DocStatus.NEEDS_REVIEW) review++;
            if (s.inconsistent()) {
                inconsistent++;
                if (status == DocStatus.NEEDS_REVIEW) inconsistentFlagged++;
            }
            if (!allCorrect && status == DocStatus.AUTO_ACCEPTED) silent++;
        }
        return new ExtractionReport(samples.size(), (double) fieldsCorrect / fieldsTotal, fullyCorrect, review,
                inconsistent, inconsistentFlagged, silent, extraction.aiAvailable() ? "gemini-or-rules" : "rules");
    }

    RagReport evalRag(List<SampleDoc> samples) {
        List<DocText> docs = new ArrayList<>();
        for (int i = 0; i < samples.size(); i++) {
            SampleDoc s = samples.get(i);
            docs.add(new DocText(i + 1, "Doc " + (i + 1) + " (" + s.filename() + ")", Facts.format(s.truth()), s.text()));
        }
        int questions = 0, hits = 0, correct = 0;
        int limit = Math.min(20, samples.size());
        for (int i = 0; i < limit; i++) {
            ExtractedInvoice t = samples.get(i).truth();
            String[][] qa = {
                    {"What is the total of invoice " + t.invoiceNumber() + "?", t.total().toPlainString()},
                    {"Who issued invoice " + t.invoiceNumber() + "?", t.vendor()}};
            for (String[] pair : qa) {
                questions++;
                List<Scored> top = rag.retrieveOffline(pair[0], docs);
                final long expectedId = i + 1;
                if (top.stream().limit(3).anyMatch(sc -> sc.chunk().docId() == expectedId)) hits++;
                Answer a = rag.askOffline(pair[0], docs);
                if (a.grounded() && a.answer().contains(pair[1])) correct++;
            }
        }
        int refused = 0;
        for (String q : UNANSWERABLE) {
            if (!rag.askOffline(q, docs).grounded()) refused++;
        }
        return new RagReport(questions, (double) hits / questions, (double) correct / questions, UNANSWERABLE.length, refused,
                "offline");
    }

    static int countCorrect(ExtractedInvoice got, ExtractedInvoice truth) {
        int c = 0;
        if (Objects.equals(got.vendor(), truth.vendor())) c++;
        if (Objects.equals(got.invoiceNumber(), truth.invoiceNumber())) c++;
        if (Objects.equals(got.invoiceDate(), truth.invoiceDate())) c++;
        if (Objects.equals(got.currency(), truth.currency())) c++;
        if (same(got.subtotal(), truth.subtotal())) c++;
        if (same(got.tax(), truth.tax())) c++;
        if (same(got.total(), truth.total())) c++;
        if (itemsMatch(got.itemsOrEmpty(), truth.itemsOrEmpty())) c++;
        return c;
    }

    private static boolean same(BigDecimal a, BigDecimal b) {
        return a != null && b != null && a.compareTo(b) == 0;
    }

    private static boolean itemsMatch(List<LineItem> a, List<LineItem> b) {
        if (a.size() != b.size()) return false;
        for (int i = 0; i < a.size(); i++) {
            LineItem x = a.get(i), y = b.get(i);
            if (!Objects.equals(x.description(), y.description()) || !same(x.quantity(), y.quantity())
                    || !same(x.unitPrice(), y.unitPrice()) || !same(x.amount(), y.amount())) {
                return false;
            }
        }
        return true;
    }
}
