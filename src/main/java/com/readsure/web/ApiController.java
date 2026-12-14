package com.readsure.web;

import com.readsure.eval.EvalService;
import com.readsure.model.DocumentEntity;
import com.readsure.model.ExtractedInvoice;
import com.readsure.rag.Models.Answer;
import com.readsure.rag.QuickAnswers;
import com.readsure.rag.RagService;
import com.readsure.service.DocumentService;
import com.readsure.service.RateLimiter;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JSON API. Authenticate with HTTP Basic or the browser session. */
@RestController
@RequestMapping("/api")
public class ApiController {

    private static final int MAX_QUESTION = 400;

    private final DocumentService documents;
    private final RagService rag;
    private final QuickAnswers quick;
    private final EvalService eval;
    private final RateLimiter limiter;
    private final int asksPer10Min;
    private final int uploadsPerHour;

    public ApiController(DocumentService documents, RagService rag, QuickAnswers quick, EvalService eval, RateLimiter limiter,
                         @Value("${readsure.limits.ask-per-10-min}") int asksPer10Min,
                         @Value("${readsure.limits.upload-per-hour}") int uploadsPerHour) {
        this.documents = documents;
        this.rag = rag;
        this.quick = quick;
        this.eval = eval;
        this.limiter = limiter;
        this.asksPer10Min = asksPer10Min;
        this.uploadsPerHour = uploadsPerHour;
    }

    public record AskRequest(String question) {
    }

    @GetMapping("/documents")
    public List<Map<String, Object>> list() {
        List<Map<String, Object>> out = new ArrayList<>();
        for (DocumentEntity d : documents.all()) {
            out.add(summary(d));
        }
        return out;
    }

    @GetMapping("/documents/{id}")
    public ResponseEntity<Map<String, Object>> one(@PathVariable Long id) {
        try {
            DocumentEntity d = documents.get(id);
            Map<String, Object> m = summary(d);
            m.put("fields", documents.fields(d));
            m.put("issues", documents.issues(d));
            m.put("audit", documents.trail(id));
            return ResponseEntity.ok(m);
        } catch (IllegalArgumentException e) {
            return ResponseEntity.notFound().build();
        }
    }

    @PostMapping("/documents")
    public ResponseEntity<?> upload(@RequestParam("file") MultipartFile file, Authentication auth, HttpServletRequest request) throws Exception {
        if (file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("error", "file is empty"));
        }
        if (!limiter.allow("upload:" + auth.getName() + ":" + request.getRemoteAddr(), uploadsPerHour, 3_600_000L)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "upload limit reached, try later"));
        }
        DocumentEntity d = documents.ingest(file.getOriginalFilename(), file.getContentType(), file.getBytes(), auth.getName());
        return ResponseEntity.status(HttpStatus.CREATED).body(summary(d));
    }

    @PostMapping("/ask")
    public ResponseEntity<?> ask(@RequestBody AskRequest req, Authentication auth, HttpServletRequest request) {
        String q = req.question() == null ? "" : req.question().trim();
        if (q.isEmpty() || q.length() > MAX_QUESTION) {
            return ResponseEntity.badRequest().body(Map.of("error", "question must be 1-" + MAX_QUESTION + " characters"));
        }
        // Small talk, counts and simple lookups are answered here: no model call, so no rate limit needed.
        var local = quick.answer(q, documents::snapshot);
        if (local.isPresent()) {
            return ResponseEntity.ok(local.get());
        }
        if (!limiter.allow("ask:" + auth.getName() + ":" + request.getRemoteAddr(), asksPer10Min, 600_000L)) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS).body(Map.of("error", "too many questions, please wait a few minutes"));
        }
        Answer a = rag.ask(q, documents.docTexts());
        return ResponseEntity.ok(a);
    }

    @GetMapping("/eval")
    public EvalService.EvalReport evaluate() {
        return eval.run();
    }

    private Map<String, Object> summary(DocumentEntity d) {
        ExtractedInvoice inv = documents.fields(d);
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.id);
        m.put("filename", d.filename);
        m.put("status", d.status);
        m.put("confidence", Math.round(d.confidence * 100) / 100.0);
        m.put("extractor", d.extractor);
        m.put("vendor", inv.vendor());
        m.put("invoiceNumber", inv.invoiceNumber());
        m.put("total", inv.total());
        m.put("currency", inv.currency());
        return m;
    }
}
