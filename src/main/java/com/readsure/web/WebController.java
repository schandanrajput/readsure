package com.readsure.web;

import com.readsure.eval.EvalService;
import com.readsure.eval.SampleData;
import com.readsure.extract.ExtractionService;
import com.readsure.gst.GstEval;
import com.readsure.model.DocStatus;
import com.readsure.model.DocumentEntity;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.service.DocumentService;
import com.readsure.service.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;

@Controller
public class WebController {

    private static final long HOUR = 3_600_000L;

    private final DocumentService documents;
    private final ExtractionService extraction;
    private final EvalService eval;
    private final GstEval gstEval;
    private final RateLimiter limiter;
    private final int uploadsPerHour;

    public WebController(DocumentService documents, ExtractionService extraction, EvalService eval, GstEval gstEval, RateLimiter limiter,
                         @Value("${readsure.limits.upload-per-hour}") int uploadsPerHour) {
        this.documents = documents;
        this.extraction = extraction;
        this.eval = eval;
        this.gstEval = gstEval;
        this.limiter = limiter;
        this.uploadsPerHour = uploadsPerHour;
    }

    @GetMapping("/login")
    public String login() {
        return "login";
    }

    @GetMapping("/")
    public String dashboard(Model model) {
        model.addAttribute("counts", documents.counts());
        model.addAttribute("queue", rows(documents.queue()));
        model.addAttribute("aiMode", extraction.aiAvailable() ? "Gemini" : "Offline (rules + keyword search)");
        return "dashboard";
    }

    @GetMapping("/documents")
    public String list(@RequestParam(required = false) String status, Model model) {
        List<DocumentEntity> all = documents.all();
        if (status != null && !status.isBlank()) {
            all = all.stream().filter(d -> d.status.name().equals(status)).toList();
        }
        model.addAttribute("docs", rows(all));
        model.addAttribute("status", status);
        return "documents";
    }

    @GetMapping("/documents/{id}")
    public String detail(@PathVariable Long id, Model model) {
        DocumentEntity d = documents.get(id);
        ExtractedInvoice inv = documents.fields(d);
        List<Issue> issues = documents.issues(d);
        model.addAttribute("doc", ViewModels.row(d, inv));
        model.addAttribute("fields", ViewModels.fieldRows(inv, issues));
        model.addAttribute("items", ViewModels.itemRows(inv));
        model.addAttribute("issues", issues);
        model.addAttribute("trail", documents.trail(id));
        model.addAttribute("rawText", d.rawText);
        model.addAttribute("canDecide", d.status == DocStatus.NEEDS_REVIEW || d.status == DocStatus.AUTO_ACCEPTED);
        return "document";
    }

    @PostMapping("/upload")
    public String upload(@RequestParam("files") MultipartFile[] files, Authentication auth,
                         HttpServletRequest request, RedirectAttributes flash) throws Exception {
        String user = auth.getName();
        int done = 0;
        for (MultipartFile f : files) {
            if (f.isEmpty()) continue;
            if (!limiter.allow("upload:" + user + ":" + request.getRemoteAddr(), uploadsPerHour, HOUR)) {
                flash.addFlashAttribute("error", "Upload limit reached for this hour. Please try again later.");
                return "redirect:/";
            }
            documents.ingest(f.getOriginalFilename(), f.getContentType(), f.getBytes(), user);
            done++;
        }
        flash.addFlashAttribute("message", done + " document(s) processed.");
        return "redirect:/documents";
    }

    @PostMapping("/samples/load")
    public String loadSamples(Authentication auth, RedirectAttributes flash) {
        List<SampleData.SampleDoc> samples = SampleData.generate(4, new Random().nextLong(), 3);
        for (SampleData.SampleDoc s : samples) {
            documents.ingestText(s.filename(), s.text(), auth.getName());
        }
        flash.addFlashAttribute("message", "Loaded 4 fake sample invoices (one has a wrong total on purpose).");
        return "redirect:/documents";
    }

    @PostMapping("/documents/{id}/delete")
    public String delete(@PathVariable Long id, Authentication auth, RedirectAttributes flash) {
        try {
            documents.delete(id, auth.getName());
            flash.addFlashAttribute("message", "Document " + id + " deleted.");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/documents";
    }

    @PostMapping("/documents/{id}/approve")
    public String approve(@PathVariable Long id, @RequestParam Map<String, String> form, Authentication auth, RedirectAttributes flash) {
        try {
            documents.approve(id, form, auth.getName());
            flash.addFlashAttribute("message", "Document " + id + " approved.");
            return "redirect:/documents";
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/documents/" + id;
        }
    }

    @PostMapping("/documents/{id}/reject")
    public String reject(@PathVariable Long id, Authentication auth, RedirectAttributes flash) {
        documents.reject(id, auth.getName());
        flash.addFlashAttribute("message", "Document " + id + " rejected.");
        return "redirect:/documents";
    }

    @GetMapping("/ask")
    public String ask() {
        return "ask";
    }

    @GetMapping("/eval")
    public String evaluation(Model model) {
        model.addAttribute("report", eval.run());
        model.addAttribute("gst", gstEval.run());
        return "eval";
    }

    @GetMapping(value = "/export.csv", produces = "text/csv")
    public ResponseEntity<byte[]> export() {
        StringBuilder sb = new StringBuilder("id,filename,status,vendor,invoice_number,invoice_date,currency,subtotal,tax,total\n");
        for (DocumentEntity d : documents.all()) {
            if (d.status != DocStatus.APPROVED && d.status != DocStatus.AUTO_ACCEPTED) continue;
            ExtractedInvoice i = documents.fields(d);
            sb.append(d.id).append(',').append(csv(d.filename)).append(',').append(d.status).append(',')
                    .append(csv(i.vendor())).append(',').append(csv(i.invoiceNumber())).append(',').append(csv(i.invoiceDate())).append(',')
                    .append(csv(i.currency())).append(',').append(csv(i.subtotal())).append(',').append(csv(i.tax())).append(',')
                    .append(csv(i.total())).append('\n');
        }
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=readsure-export.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(sb.toString().getBytes(StandardCharsets.UTF_8));
    }

    private List<Map<String, Object>> rows(List<DocumentEntity> docs) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (DocumentEntity d : docs) {
            out.add(ViewModels.row(d, documents.fields(d)));
        }
        return out;
    }

    /** Quotes a CSV cell and neutralises spreadsheet formulas (a leading = + - @ would otherwise be executed). */
    static String csv(Object value) {
        if (value == null) return "";
        String s = value.toString();
        if (!s.isEmpty() && "=+-@".indexOf(s.charAt(0)) >= 0 && !s.matches("-?\\d+(\\.\\d+)?")) {
            s = "'" + s;
        }
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
