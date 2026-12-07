package com.readsure.extract;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readsure.model.ExtractedInvoice;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

/** Reads an invoice with Gemini: text, PDF or image in, schema-shaped JSON out. */
@Component
public class GeminiExtractor {

    private static final String PROMPT = """
            You are a precise invoice reader. Read the invoice and return ONLY JSON with this shape:
            {"vendor": string, "invoiceNumber": string, "invoiceDate": "YYYY-MM-DD", "currency": "ISO code",
             "subtotal": number, "tax": number, "total": number,
             "items": [{"description": string, "quantity": number, "unitPrice": number, "amount": number}],
             "confidence": {"vendor": 0..1, "invoiceNumber": 0..1, "invoiceDate": 0..1, "currency": 0..1,
                            "subtotal": 0..1, "tax": 0..1, "total": 0..1, "items": 0..1}}
            Copy numbers exactly as printed; never correct or recompute them. Use null for anything that is not
            on the document and give it confidence 0. Be honest in "confidence": lower it when text is blurry or ambiguous.
            """;

    private final GeminiClient client;
    private final ObjectMapper mapper;

    public GeminiExtractor(GeminiClient client, ObjectMapper mapper) {
        this.client = client;
        this.mapper = mapper;
    }

    public ExtractedInvoice extract(String text, byte[] media, String mimeType) throws Exception {
        String prompt = PROMPT + (text == null || text.isBlank() ? "" : "\nINVOICE TEXT:\n" + text);
        String json = client.generate(prompt, text == null || text.isBlank() ? media : null, mimeType, true);
        ExtractedInvoice parsed = mapper.readValue(stripFence(json), ExtractedInvoice.class);
        Map<String, Double> conf = new LinkedHashMap<>();
        if (parsed.confidence() != null) {
            parsed.confidence().forEach((k, v) -> conf.put(k, v == null ? 0.0 : Math.max(0.0, Math.min(1.0, v))));
        }
        return new ExtractedInvoice(parsed.vendor(), parsed.invoiceNumber(), parsed.invoiceDate(), parsed.currency(),
                parsed.subtotal(), parsed.tax(), parsed.total(), parsed.itemsOrEmpty(), conf);
    }

    private static String stripFence(String s) {
        String t = s == null ? "" : s.trim();
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```(?:json)?", "").replaceFirst("```$", "").trim();
        }
        return t;
    }
}
