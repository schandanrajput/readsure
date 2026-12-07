package com.readsure.gst;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.readsure.extract.GeminiClient;
import com.readsure.gst.InvestigationAgent.Outcome;
import com.readsure.gst.InvestigationAgent.Step;
import com.readsure.gst.InvestigationAgent.Task;
import com.readsure.gst.InvestigationAgent.Tool;
import com.readsure.model.AuditEvent;
import com.readsure.model.DocumentEntity;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.repo.AuditRepository;
import com.readsure.service.DocumentService;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.UnaryOperator;

/**
 * Gives the agent its read-only tools and saves what it did.
 * Deliberately not transactional as a whole: a slow model call must not hold a database transaction open.
 */
@Service
public class InvestigationService {

    private final GstService gst;
    private final DocumentService documents;
    private final GstFindingRepository findings;
    private final GstInvestigationRepository investigations;
    private final AuditRepository audit;
    private final GeminiClient gemini;
    private final ObjectMapper mapper;

    public InvestigationService(GstService gst, DocumentService documents, GstFindingRepository findings,
                                GstInvestigationRepository investigations, AuditRepository audit,
                                GeminiClient gemini, ObjectMapper mapper) {
        this.gst = gst;
        this.documents = documents;
        this.findings = findings;
        this.investigations = investigations;
        this.audit = audit;
        this.gemini = gemini;
        this.mapper = mapper;
    }

    public boolean aiAvailable() {
        return gemini.available();
    }

    public GstInvestigation investigate(Long findingId, String user) {
        GstFinding f = gst.finding(findingId);
        if ("ACCEPT".equals(f.suggestedAction)) {
            throw new IllegalArgumentException("This invoice matched, so there is nothing to investigate.");
        }
        long start = System.currentTimeMillis();
        UnaryOperator<String> model = gemini.available() ? p -> gemini.generate(p, null, null, true) : null;
        Outcome o = new InvestigationAgent(mapper).investigate(task(f), model);

        GstInvestigation i = new GstInvestigation();
        i.findingId = f.id;
        i.createdBy = user;
        i.createdAt = Instant.now();
        i.mode = o.mode();
        i.stepsJson = write(o.steps());
        i.summary = o.summary();
        i.recommendation = o.recommendation();
        i.message = o.message();
        i.warningsJson = write(o.warnings());
        i.modelCalls = o.modelCalls();
        i.millis = System.currentTimeMillis() - start;
        i = investigations.save(i);
        audit.save(new AuditEvent(f.documentId, user, "GST_INVESTIGATED", "finding=" + f.id + ", mode=" + o.mode()
                + ", steps=" + o.steps().size() + ", recommends " + o.recommendation()));
        return i;
    }

    public Optional<GstInvestigation> latest(Long findingId) {
        return investigations.findFirstByFindingIdOrderByIdDesc(findingId);
    }

    public List<Step> steps(GstInvestigation i) {
        return read(i.stepsJson, new TypeReference<>() {
        });
    }

    public List<String> warnings(GstInvestigation i) {
        return read(i.warningsJson, new TypeReference<>() {
        });
    }

    private Task task(GstFinding f) {
        Reconciler.Reason reason = Reconciler.Reason.valueOf(f.reason);
        String facts = "Supplier: " + f.party + "\nInvoice number: " + f.invoiceNo + "\nFinding: " + GstRules.label(reason)
                + "\nGST in our books: " + money(f.booksTax) + "\nGST reported by supplier: " + money(f.supplierTax)
                + "\nGST not to claim yet: " + money(f.atRisk);

        Map<String, Tool> tools = new LinkedHashMap<>();
        tools.put("related_invoices", new Tool("other invoices from this supplier in the same match run", () -> related(f)));
        tools.put("supplier_history", new Tool("problems with this supplier in earlier match runs", () -> history(f)));
        tools.put("our_invoice", new Tool("our own copy of the invoice and the checks it passed or failed", () -> ourInvoice(f)));
        tools.put("claim_deadline", new Tool("the last date to claim credit for this invoice and days left", () -> deadline(f, LocalDate.now())));
        tools.put("rules", new Tool("the rule summaries that apply to this kind of finding", () -> rules(reason)));
        return new Task(facts, f.reason, f.suggestedAction, f.explanation, f.draft, tools);
    }

    private String related(GstFinding f) {
        StringBuilder rows = new StringBuilder();
        boolean same = false;
        int n = 0;
        for (GstFinding o : gst.findings(f.runId)) {
            if (o.id.equals(f.id) || !Reconciler.similarParty(f.party, o.party)) continue;
            n++;
            boolean opposite = ("NOT_IN_SUPPLIER_STATEMENT".equals(f.reason) && "NOT_IN_BOOKS".equals(o.reason)
                    && near(f.booksTax, o.supplierTax))
                    || ("NOT_IN_BOOKS".equals(f.reason) && "NOT_IN_SUPPLIER_STATEMENT".equals(o.reason)
                    && near(f.supplierTax, o.booksTax));
            same |= opposite;
            rows.append('\n').append(opposite ? InvestigationAgent.RELATED_FLAG + ": " : "").append(o.invoiceNo).append(" - ")
                    .append(GstRules.label(Reconciler.Reason.valueOf(o.reason))).append(", our GST ").append(money(o.booksTax))
                    .append(", supplier GST ").append(money(o.supplierTax));
        }
        String head = same ? InvestigationAgent.RELATED_FLAG + " found under another number in this run."
                : n == 0 ? "No other invoices from this supplier in this run."
                : n + " other invoice(s) from this supplier in this run; none looks like this one.";
        return head + rows;
    }

    /** Counts distinct invoices, so running the same statement twice does not inflate the history. */
    private String history(GstFinding f) {
        Map<String, String> problems = new TreeMap<>();
        for (GstFinding o : findings.findAll()) {
            if (o.runId.equals(f.runId) || !Reconciler.similarParty(f.party, o.party)) continue;
            if ("ACCEPT".equals(o.suggestedAction) || o.invoiceNo == null || o.invoiceNo.equals(f.invoiceNo)) continue;
            problems.put(o.invoiceNo, GstRules.label(Reconciler.Reason.valueOf(o.reason)));
        }
        if (problems.isEmpty()) return "No problems with other invoices of this supplier in earlier runs.";
        StringBuilder sb = new StringBuilder(problems.size() + " other invoice(s) of this supplier had problems in earlier runs.");
        problems.forEach((no, label) -> sb.append('\n').append(no).append(" - ").append(label));
        return sb.toString();
    }

    private String ourInvoice(GstFinding f) {
        if (!documents.exists(f.documentId)) return "We have no copy of this invoice.";
        DocumentEntity d = documents.get(f.documentId);
        ExtractedInvoice i = documents.fields(d);
        List<Issue> issues = documents.issues(d);
        return (issues.isEmpty() ? "Our copy passes all arithmetic and date checks." : "Our copy has " + issues.size() + " failed check(s).")
                + "\nStatus " + d.status + ", read by " + d.extractor + ", dated " + i.invoiceDate()
                + ", subtotal " + money(i.subtotal()) + ", GST " + money(i.tax()) + ", total " + money(i.total())
                + issues.stream().map(x -> "\n" + x.message()).reduce("", String::concat);
    }

    /** Section 16(4): 30 November following the end of the financial year (April to March) of the invoice. */
    String deadline(GstFinding f, LocalDate today) {
        if (!documents.exists(f.documentId)) return "Claim deadline unknown: we have no copy of this invoice, so no confirmed date.";
        String raw = documents.fields(documents.get(f.documentId)).invoiceDate();
        try {
            LocalDate last = claimDeadline(LocalDate.parse(raw));
            long days = ChronoUnit.DAYS.between(today, last);
            return days < 0 ? "The usual claim deadline (" + last + ") has passed. Check with your accountant."
                    : days + " days left to claim: usual deadline " + last + " (earlier if the annual return is filed first).";
        } catch (RuntimeException e) {
            return "Claim deadline unknown: the invoice date could not be read.";
        }
    }

    static LocalDate claimDeadline(LocalDate invoiceDate) {
        int yearEnd = invoiceDate.getMonthValue() >= 4 ? invoiceDate.getYear() + 1 : invoiceDate.getYear();
        return LocalDate.of(yearEnd, 11, 30);
    }

    private static String rules(Reconciler.Reason reason) {
        StringBuilder sb = new StringBuilder("Rule summaries (orientation only):");
        GstRules.rulesFor(reason).forEach(r -> sb.append('\n').append(r.title()).append(" [").append(r.source()).append("]: ").append(r.summary()));
        return sb.toString();
    }

    private static boolean near(BigDecimal a, BigDecimal b) {
        return a != null && b != null && a.subtract(b).abs().compareTo(Reconciler.TOLERANCE) <= 0;
    }

    private static String money(BigDecimal v) {
        return v == null ? "n/a" : "Rs " + v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    private String write(Object o) {
        try {
            return mapper.writeValueAsString(o);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private <T> List<T> read(String json, TypeReference<List<T>> type) {
        try {
            return mapper.readValue(json, type);
        } catch (Exception e) {
            return List.of();
        }
    }
}
