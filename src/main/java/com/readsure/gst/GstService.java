package com.readsure.gst;

import com.readsure.gst.Reconciler.Action;
import com.readsure.gst.Reconciler.Entry;
import com.readsure.gst.Reconciler.Reason;
import com.readsure.gst.Reconciler.Result;
import com.readsure.model.AuditEvent;
import com.readsure.model.DocStatus;
import com.readsure.model.DocumentEntity;
import com.readsure.model.ExtractedInvoice;
import com.readsure.repo.AuditRepository;
import com.readsure.service.DocumentService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Runs a reconciliation and records what people decide. Our books are the invoices ReadSure has already read and accepted. */
@Service
public class GstService {

    private static final Set<String> DECISIONS = Set.of("ACCEPTED", "PENDING", "REJECTED");

    private final DocumentService documents;
    private final GstRunRepository runs;
    private final GstFindingRepository findings;
    private final AuditRepository audit;

    public GstService(DocumentService documents, GstRunRepository runs, GstFindingRepository findings, AuditRepository audit) {
        this.documents = documents;
        this.runs = runs;
        this.findings = findings;
        this.audit = audit;
    }

    /** Only invoices that passed checking (auto-accepted or approved by a person) count as "our books". */
    @Transactional(readOnly = true)
    public List<Entry> books() {
        List<Entry> out = new ArrayList<>();
        for (DocumentEntity d : documents.all()) {
            if (d.status != DocStatus.AUTO_ACCEPTED && d.status != DocStatus.APPROVED) continue;
            ExtractedInvoice i = documents.fields(d);
            out.add(new Entry("d" + d.id, i.vendor(), i.invoiceNumber(), parseDate(i.invoiceDate()), i.subtotal(), i.tax()));
        }
        return out;
    }

    /** The demo statement: our own books with known problems injected, plus two unknown invoices. */
    @Transactional(readOnly = true)
    public String demoStatementCsv() {
        List<Entry> books = books();
        return StatementCsv.write(GstDemoData.supplierSide(GstDemoData.build(books)));
    }

    @Transactional
    public GstRun reconcile(String sourceName, String statementCsv, String user) {
        List<Entry> books = books();
        if (books.isEmpty()) {
            throw new IllegalArgumentException("There are no accepted invoices yet. Upload or load invoices first.");
        }
        List<Entry> supplier = StatementCsv.parse(statementCsv);
        List<Result> results = Reconciler.reconcile(books, supplier);

        GstRun run = new GstRun();
        run.sourceName = sourceName;
        run.createdBy = user;
        run.createdAt = Instant.now();
        run.booksCount = books.size();
        run.statementCount = supplier.size();
        run = runs.save(run);

        int matched = 0;
        BigDecimal risk = BigDecimal.ZERO;
        for (Result r : results) {
            GstFinding f = new GstFinding();
            f.runId = run.id;
            f.reason = r.reason().name();
            f.party = r.books() != null ? r.books().party() : r.supplier().party();
            f.invoiceNo = r.books() != null ? r.books().invoiceNo() : r.supplier().invoiceNo();
            f.booksTax = r.books() == null ? null : r.books().tax();
            f.supplierTax = r.supplier() == null ? null : r.supplier().tax();
            f.atRisk = atRisk(r);
            f.documentId = r.books() == null ? null : docId(r.books().ref());
            f.suggestedAction = r.action() == Action.ACCEPT ? "ACCEPT" : "PENDING";
            f.explanation = GstRules.explain(r);
            f.draft = GstRules.draftReply(r);
            f.decision = "OPEN";
            findings.save(f);
            if (r.action() == Action.ACCEPT) matched++;
            risk = risk.add(f.atRisk);
        }
        run.matched = matched;
        run.needsAttention = results.size() - matched;
        run.creditAtRisk = risk;
        runs.save(run);
        audit.save(new AuditEvent(null, user, "GST_RUN", "run=" + run.id + ", source=" + sourceName + ", books=" + books.size()
                + ", statement=" + supplier.size() + ", needs attention=" + run.needsAttention));
        return run;
    }

    @Transactional
    public GstFinding decide(Long id, String decision, String user) {
        if (!DECISIONS.contains(decision)) throw new IllegalArgumentException("Unknown decision");
        GstFinding f = findings.findById(id).orElseThrow(() -> new IllegalArgumentException("Finding not found"));
        String before = f.decision;
        f.decision = decision;
        f.decidedBy = user;
        f.decidedAt = Instant.now();
        findings.save(f);
        audit.save(new AuditEvent(f.documentId, user, "GST_" + decision,
                "finding=" + f.id + ", " + f.reason + ", invoice=" + f.invoiceNo + ", was " + before));
        return f;
    }

    @Transactional(readOnly = true)
    public List<GstRun> runs() {
        return runs.findAllByOrderByIdDesc();
    }

    @Transactional(readOnly = true)
    public GstRun run(Long id) {
        return runs.findById(id).orElseThrow(() -> new IllegalArgumentException("Run not found"));
    }

    @Transactional(readOnly = true)
    public List<GstFinding> findings(Long runId) {
        return findings.findByRunIdOrderByIdAsc(runId);
    }

    @Transactional(readOnly = true)
    public GstFinding finding(Long id) {
        return findings.findById(id).orElseThrow(() -> new IllegalArgumentException("Finding not found"));
    }

    /** What we must not claim yet: for a mismatch, the part of our GST the supplier side does not back. */
    static BigDecimal atRisk(Result r) {
        if (r.books() == null || r.books().tax() == null) return BigDecimal.ZERO;
        return switch (r.reason()) {
            case MATCHED, MATCHED_FORMAT_DIFF, NOT_IN_BOOKS -> BigDecimal.ZERO;
            case TAX_AMOUNT_DIFF -> r.books().tax().subtract(r.supplier().tax()).max(BigDecimal.ZERO);
            default -> r.books().tax();
        };
    }

    private static Long docId(String ref) {
        try {
            return Long.valueOf(ref.substring(1));
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDate.parse(s.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
