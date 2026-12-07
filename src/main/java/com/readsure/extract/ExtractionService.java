package com.readsure.extract;

import com.readsure.model.ExtractedInvoice;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/** Chooses the extractor: Gemini when a key exists, rules otherwise (and as a fallback on any failure). */
@Service
public class ExtractionService {

    private static final Logger log = LoggerFactory.getLogger(ExtractionService.class);

    public record Result(ExtractedInvoice invoice, String extractor, String rawText) {
    }

    private final TextReader textReader;
    private final RuleBasedExtractor rules;
    private final GeminiExtractor gemini;
    private final GeminiClient client;

    public ExtractionService(TextReader textReader, RuleBasedExtractor rules, GeminiExtractor gemini, GeminiClient client) {
        this.textReader = textReader;
        this.rules = rules;
        this.gemini = gemini;
        this.client = client;
    }

    public Result extract(String filename, String contentType, byte[] bytes) {
        String text = textReader.read(filename, contentType, bytes);
        boolean needsVision = text == null || text.isBlank();

        if (client.available()) {
            try {
                String mime = contentType != null && !contentType.isBlank() ? contentType : "application/pdf";
                ExtractedInvoice inv = gemini.extract(text, needsVision ? bytes : null, mime);
                return new Result(inv, "gemini", text);
            } catch (Exception e) {
                log.warn("Gemini extraction failed, using rules: {}", e.toString());
            }
        }
        // Offline path. An image cannot be read without a model, so it comes back empty and goes to review.
        return new Result(rules.extract(text), "rules", text);
    }

    public Result extractText(String text) {
        return new Result(rules.extract(text), "rules", text);
    }

    public boolean aiAvailable() {
        return client.available();
    }
}
