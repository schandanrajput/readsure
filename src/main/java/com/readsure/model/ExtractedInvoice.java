package com.readsure.model;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Structured result of reading one invoice. {@code confidence} holds a 0..1 score per field name.
 */
@JsonIgnoreProperties(ignoreUnknown = true)
public record ExtractedInvoice(String vendor,
                               String invoiceNumber,
                               String invoiceDate,
                               String currency,
                               BigDecimal subtotal,
                               BigDecimal tax,
                               BigDecimal total,
                               List<LineItem> items,
                               Map<String, Double> confidence) {

    public static ExtractedInvoice empty() {
        return new ExtractedInvoice(null, null, null, null, null, null, null, List.of(), Map.of());
    }

    public List<LineItem> itemsOrEmpty() {
        return items == null ? List.of() : items;
    }

    public double confidenceOf(String field) {
        if (confidence == null) return 0.0;
        Double v = confidence.get(field);
        return v == null ? 0.0 : v;
    }
}
