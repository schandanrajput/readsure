package com.readsure.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readsure.extract.ExtractionService;
import com.readsure.model.AuditEvent;
import com.readsure.model.DocStatus;
import com.readsure.model.DocumentEntity;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.rag.Facts;
import com.readsure.rag.Models.DocText;
import com.readsure.rag.QuickAnswers;
import com.readsure.repo.AuditRepository;
import com.readsure.repo.DocumentRepository;
import com.readsure.validate.ConfidenceScorer;
import com.readsure.validate.InvoiceValidator;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** The pipeline: read, validate, score, then either accept or queue for a person. Every step is audited. */
@Service
public class DocumentService {

    private final DocumentRepository docs;
    private final AuditRepository audit;
    private final ExtractionService extraction;
    private final InvoiceValidator validator;
    private final ConfidenceScorer scorer;
    private final ObjectMapper mapper;

    public DocumentService(DocumentRepository docs, AuditRepository audit, ExtractionService extraction,
                           InvoiceValidator validator, ConfidenceScorer scorer, ObjectMapper mapper) {
        this.docs = docs;
        this.audit = audit;
        this.extraction = extraction;
        this.validator = validator;
        this.scorer = scorer;
        this.mapper = mapper;
    }

    @Transactional
    public DocumentEntity ingest(String filename, String contentType, byte[] bytes, String user) {
        return process(extraction.extract(filename, contentType, bytes), filename, contentType, user);
    }

    @Transactional
    public DocumentEntity ingestText(String filename, String text, String user) {
        return process(extraction.extractText(text), filename, "text/plain", user);
    }

    private DocumentEntity process(ExtractionService.Result r, String filename, String contentType, String user) {
        List<Issue> issues = validator.validate(r.invoice());
        double confidence = scorer.score(r.invoice(), issues);
        DocStatus status = scorer.decide(confidence, issues);

        DocumentEntity d = new DocumentEntity();
        d.filename = filename;
        d.contentType = contentType;
        d.rawText = r.rawText() == null ? "" : r.rawText();
        d.extractor = r.extractor();
        d.fieldsJson = write(r.invoice());
        d.issuesJson = write(issues);
        d.confidence = confidence;
        d.status = status;
        d.uploadedBy = user;
        d.createdAt = Instant.now();
        d = docs.save(d);

        audit.save(new AuditEvent(d.id, user, "UPLOADED", filename));
        audit.save(new AuditEvent(d.id, "system", status == DocStatus.AUTO_ACCEPTED ? "AUTO_ACCEPTED" : "SENT_TO_REVIEW",
                "extractor=" + r.extractor() + ", confidence=" + String.format("%.2f", confidence) + ", issues=" + issues.size()));
        return d;
    }

    @Transactional
    public DocumentEntity approve(Long id, Map<String, String> form, String reviewer) {
        DocumentEntity d = docs.findById(id).orElseThrow(() -> new IllegalArgumentException("Document not found"));
        ExtractedInvoice before = fields(d);

        String vendor = clean(form.get("vendor"));
        String number = clean(form.get("invoiceNumber"));
        String date = clean(form.get("invoiceDate"));
        String currency = clean(form.get("currency"));
        BigDecimal subtotal = decimal(form.get("subtotal"), "subtotal");
        BigDecimal tax = decimal(form.get("tax"), "tax");
        BigDecimal total = decimal(form.get("total"), "total");

        Map<String, Double> confirmed = new LinkedHashMap<>();
        for (String f : List.of("vendor", "invoiceNumber", "invoiceDate", "currency", "subtotal", "tax", "total", "items")) {
            confirmed.put(f, 1.0);
        }
        ExtractedInvoice after = new ExtractedInvoice(vendor, number, date, currency, subtotal, tax, total, before.itemsOrEmpty(), confirmed);

        List<String> changes = new ArrayList<>();
        diff(changes, "vendor", before.vendor(), after.vendor());
        diff(changes, "invoiceNumber", before.invoiceNumber(), after.invoiceNumber());
        diff(changes, "invoiceDate", before.invoiceDate(), after.invoiceDate());
        diff(changes, "currency", before.currency(), after.currency());
        diff(changes, "subtotal", before.subtotal(), after.subtotal());
        diff(changes, "tax", before.tax(), after.tax());
        diff(changes, "total", before.total(), after.total());

        List<Issue> remaining = validator.validate(after);
        d.fieldsJson = write(after);
        d.issuesJson = write(remaining);
        d.confidence = 1.0;
        d.status = DocStatus.APPROVED;
        d.reviewedBy = reviewer;
        d.reviewedAt = Instant.now();
        docs.save(d);

        String detail = (changes.isEmpty() ? "no changes" : "changed " + String.join("; ", changes))
                + (remaining.isEmpty() ? "" : " | approved with " + remaining.size() + " open rule issue(s)");
        audit.save(new AuditEvent(d.id, reviewer, "APPROVED", detail));
        return d;
    }

    @Transactional
    public DocumentEntity reject(Long id, String reviewer) {
        DocumentEntity d = docs.findById(id).orElseThrow(() -> new IllegalArgumentException("Document not found"));
        d.status = DocStatus.REJECTED;
        d.reviewedBy = reviewer;
        d.reviewedAt = Instant.now();
        docs.save(d);
        audit.save(new AuditEvent(d.id, reviewer, "REJECTED", ""));
        return d;
    }

    /** Removes the document and its text for good. One audit line stays, saying who did it. */
    @Transactional
    public void delete(Long id, String reviewer) {
        DocumentEntity d = docs.findById(id).orElseThrow(() -> new IllegalArgumentException("Document not found"));
        docs.delete(d);
        audit.save(new AuditEvent(id, reviewer, "DELETED", d.filename));
    }

    @Transactional(readOnly = true)
    public boolean exists(Long id) {
        return id != null && docs.existsById(id);
    }

    @Transactional(readOnly = true)
    public List<DocumentEntity> all() {
        return docs.findAllByOrderByIdDesc();
    }

    @Transactional(readOnly = true)
    public List<DocumentEntity> queue() {
        return docs.findByStatusOrderByIdDesc(DocStatus.NEEDS_REVIEW);
    }

    @Transactional(readOnly = true)
    public DocumentEntity get(Long id) {
        return docs.findById(id).orElseThrow(() -> new IllegalArgumentException("Document not found"));
    }

    @Transactional(readOnly = true)
    public List<AuditEvent> trail(Long id) {
        return audit.findByDocumentIdOrderByIdAsc(id);
    }

    @Transactional(readOnly = true)
    public Map<String, Long> counts() {
        Map<String, Long> m = new LinkedHashMap<>();
        m.put("total", docs.count());
        for (DocStatus s : DocStatus.values()) {
            m.put(s.name(), docs.countByStatus(s));
        }
        return m;
    }

    @Transactional(readOnly = true)
    public List<QuickAnswers.Item> snapshot() {
        return docs.findAllByOrderByIdDesc().stream()
                .map(d -> new QuickAnswers.Item(d.id, "Doc " + d.id + " (" + d.filename + ")", d.status, fields(d), issues(d)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<DocText> docTexts() {
        List<DocText> out = new ArrayList<>();
        for (DocumentEntity d : docs.findAllByOrderByIdDesc()) {
            if (d.status == DocStatus.REJECTED) continue;
            out.add(new DocText(d.id, "Doc " + d.id + " (" + d.filename + ")", Facts.format(fields(d)), d.rawText));
        }
        return out;
    }

    public ExtractedInvoice fields(DocumentEntity d) {
        try {
            return mapper.readValue(d.fieldsJson, ExtractedInvoice.class);
        } catch (Exception e) {
            return ExtractedInvoice.empty();
        }
    }

    public List<Issue> issues(DocumentEntity d) {
        try {
            return mapper.readValue(d.issuesJson, new TypeReference<List<Issue>>() {
            });
        } catch (Exception e) {
            return List.of();
        }
    }

    private String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String clean(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }

    private static BigDecimal decimal(String s, String field) {
        if (s == null || s.isBlank()) return null;
        try {
            return new BigDecimal(s.trim().replace(",", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field + " is not a valid number");
        }
    }

    private static void diff(List<String> changes, String field, Object before, Object after) {
        boolean same = before instanceof BigDecimal b && after instanceof BigDecimal a
                ? b.compareTo(a) == 0 : Objects.equals(before, after);
        if (!same) {
            changes.add(field + " " + before + " -> " + after);
        }
    }
}
