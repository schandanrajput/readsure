package com.readsure.web;

import com.readsure.model.DocumentEntity;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.model.LineItem;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** Plain maps for the templates, so pages never depend on entity or record internals. */
final class ViewModels {
    private ViewModels() {
    }

    private static final String[][] FIELDS = {
            {"vendor", "Vendor"}, {"invoiceNumber", "Invoice number"}, {"invoiceDate", "Invoice date (YYYY-MM-DD)"},
            {"currency", "Currency"}, {"subtotal", "Subtotal"}, {"tax", "Tax"}, {"total", "Total"}};

    static Map<String, Object> row(DocumentEntity d, ExtractedInvoice inv) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", d.id);
        m.put("filename", d.filename);
        m.put("status", d.status.name());
        m.put("confidence", pct(d.confidence));
        m.put("vendor", inv.vendor());
        m.put("number", inv.invoiceNumber());
        m.put("total", inv.total() == null ? "" : money(inv.total()) + (inv.currency() == null ? "" : " " + inv.currency()));
        m.put("extractor", d.extractor);
        m.put("uploadedBy", d.uploadedBy);
        return m;
    }

    static List<Map<String, Object>> fieldRows(ExtractedInvoice inv, List<Issue> issues) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (String[] f : FIELDS) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("name", f[0]);
            m.put("label", f[1]);
            m.put("value", value(inv, f[0]));
            double c = inv.confidenceOf(f[0]);
            m.put("confidence", pct(c));
            m.put("level", c >= 0.85 ? "success" : c >= 0.5 ? "warning" : "danger");
            m.put("issue", issues.stream().filter(i -> i.field().equals(f[0])).map(Issue::message).collect(Collectors.joining("; ")));
            out.add(m);
        }
        return out;
    }

    static List<Map<String, Object>> itemRows(ExtractedInvoice inv) {
        List<Map<String, Object>> out = new ArrayList<>();
        for (LineItem it : inv.itemsOrEmpty()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("description", it.description());
            m.put("quantity", it.quantity());
            m.put("unitPrice", it.unitPrice());
            m.put("amount", it.amount());
            out.add(m);
        }
        return out;
    }

    /** At least two decimals for display; never rounds away extra precision. */
    static String money(java.math.BigDecimal b) {
        return (b.scale() < 2 ? b.setScale(2) : b).toPlainString();
    }

    static String pct(double v) {
        return Math.round(v * 100) + "%";
    }

    private static String value(ExtractedInvoice inv, String name) {
        Object v = switch (name) {
            case "vendor" -> inv.vendor();
            case "invoiceNumber" -> inv.invoiceNumber();
            case "invoiceDate" -> inv.invoiceDate();
            case "currency" -> inv.currency();
            case "subtotal" -> inv.subtotal();
            case "tax" -> inv.tax();
            case "total" -> inv.total();
            default -> null;
        };
        return v == null ? "" : v instanceof java.math.BigDecimal b ? money(b) : v.toString();
    }
}
