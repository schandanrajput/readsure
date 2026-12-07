package com.readsure.gst;

import com.readsure.service.RateLimiter;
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
import java.util.LinkedHashMap;

@Controller
public class GstController {

    private static final long HOUR = 3_600_000L;
    private static final int RUNS_PER_HOUR = 20;

    private final GstService gst;
    private static final int INVESTIGATIONS_PER_HOUR = 15;

    private final RateLimiter limiter;
    private final InvestigationService agent;
    private final com.readsure.service.DocumentService documents;

    public GstController(GstService gst, RateLimiter limiter, InvestigationService agent,
                         com.readsure.service.DocumentService documents) {
        this.documents = documents;
        this.gst = gst;
        this.agent = agent;
        this.limiter = limiter;
    }

    @GetMapping("/gst")
    public String home(Model model) {
        model.addAttribute("runs", gst.runs());
        model.addAttribute("booksCount", gst.books().size());
        return "gst";
    }

    @PostMapping("/gst/upload")
    public String upload(@RequestParam("statement") MultipartFile file, Authentication auth, RedirectAttributes flash) throws Exception {
        if (file.isEmpty()) {
            flash.addFlashAttribute("error", "Please choose a CSV file.");
            return "redirect:/gst";
        }
        return runAndRedirect(file.getOriginalFilename(), new String(file.getBytes(), StandardCharsets.UTF_8), auth, flash);
    }

    @PostMapping("/gst/demo")
    public String demo(Authentication auth, RedirectAttributes flash) {
        try {
            return runAndRedirect("demo-statement.csv", gst.demoStatementCsv(), auth, flash);
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/gst";
        }
    }

    private String runAndRedirect(String name, String csv, Authentication auth, RedirectAttributes flash) {
        if (!limiter.allow("gst:" + auth.getName(), RUNS_PER_HOUR, HOUR)) {
            flash.addFlashAttribute("error", "Too many reconciliations this hour. Please try again later.");
            return "redirect:/gst";
        }
        try {
            GstRun run = gst.reconcile(name == null ? "statement.csv" : name, csv, auth.getName());
            return "redirect:/gst/runs/" + run.id;
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
            return "redirect:/gst";
        }
    }

    @GetMapping(value = "/gst/sample.csv", produces = "text/csv")
    public ResponseEntity<byte[]> sample() {
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=sample-statement.csv")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(gst.demoStatementCsv().getBytes(StandardCharsets.UTF_8));
    }

    @GetMapping("/gst/runs/{id}")
    public String run(@PathVariable Long id, @RequestParam(required = false) String show, Model model) {
        GstRun run = gst.run(id);
        List<GstFinding> all = gst.findings(id);
        List<Map<String, Object>> rows = new ArrayList<>();
        for (GstFinding f : all) {
            boolean ok = "ACCEPT".equals(f.suggestedAction);
            if ("attention".equals(show) && ok) continue;
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("f", f);
            m.put("label", GstRules.label(Reconciler.Reason.valueOf(f.reason)));
            m.put("ok", ok);
            rows.add(m);
        }
        model.addAttribute("run", run);
        model.addAttribute("rows", rows);
        model.addAttribute("show", show);
        return "gst-run";
    }

    @GetMapping("/gst/findings/{id}")
    public String finding(@PathVariable Long id, Model model) {
        GstFinding f = gst.finding(id);
        Reconciler.Reason reason = Reconciler.Reason.valueOf(f.reason);
        model.addAttribute("f", f);
        model.addAttribute("label", GstRules.label(reason));
        model.addAttribute("rules", GstRules.rulesFor(reason));
        model.addAttribute("aiAvailable", agent.aiAvailable());
        model.addAttribute("hasInvoice", documents.exists(f.documentId));
        agent.latest(id).ifPresent(i -> {
            model.addAttribute("inv", i);
            model.addAttribute("steps", agent.steps(i));
            model.addAttribute("warnings", agent.warnings(i));
        });
        return "gst-finding";
    }

    @PostMapping("/gst/findings/{id}/investigate")
    public String investigate(@PathVariable Long id, Authentication auth, RedirectAttributes flash) {
        if (!limiter.allow("agent:" + auth.getName(), INVESTIGATIONS_PER_HOUR, HOUR)) {
            flash.addFlashAttribute("error", "Too many investigations this hour. Please try again later.");
        } else {
            try {
                agent.investigate(id, auth.getName());
            } catch (IllegalArgumentException e) {
                flash.addFlashAttribute("error", e.getMessage());
            }
        }
        return "redirect:/gst/findings/" + id;
    }

    @PostMapping("/gst/findings/{id}/decide")
    public String decide(@PathVariable Long id, @RequestParam String decision, Authentication auth, RedirectAttributes flash) {
        try {
            GstFinding f = gst.decide(id, decision, auth.getName());
            flash.addFlashAttribute("message", "Marked " + f.decision.toLowerCase() + ".");
        } catch (IllegalArgumentException e) {
            flash.addFlashAttribute("error", e.getMessage());
        }
        return "redirect:/gst/findings/" + id;
    }
}
