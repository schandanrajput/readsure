package com.readsure.extract;

import com.readsure.model.ExtractedInvoice;
import com.readsure.model.LineItem;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline extractor: reads invoice text with regular expressions. It is what runs when no
 * Gemini key is configured, and it is the fallback when a Gemini call fails.
 * Confidence is 0.95 when a strong pattern matched, 0.70 when the value was guessed, 0 when missing.
 */
@Component
public class RuleBasedExtractor {

    static final double STRONG = 0.95;
    static final double GUESS = 0.70;

    private static final Pattern LINE_ITEM = Pattern.compile(
            "^\\s*(.+?)\\s{2,}(\\d+(?:\\.\\d+)?)\\s+([\\d,]+\\.\\d{2})\\s+([\\d,]+\\.\\d{2})\\s*$");
    private static final Pattern INVOICE_NO = Pattern.compile(
            "(?i)(?:invoice\\s*(?:no\\.?|number|#)|inv\\s*(?:no\\.?|#))\\s*[:#]?\\s*([A-Za-z0-9][A-Za-z0-9\\-/]*)");
    private static final Pattern DATE_LINE = Pattern.compile("(?im)^\\s*(?:invoice\\s+)?date\\s*[:\\-]?\\s*(.+?)\\s*$");
    private static final Pattern CURRENCY_LINE = Pattern.compile("(?i)currency\\s*[:\\-]?\\s*([A-Z]{3})");
    private static final Pattern SUBTOTAL = Pattern.compile("(?im)^\\s*sub\\s*-?\\s*total\\b[^\\n]*?([\\d,]+\\.\\d{2})\\s*$");
    private static final Pattern TAX = Pattern.compile("(?im)^\\s*(?:tax|gst|vat)\\b[^\\n]*?([\\d,]+\\.\\d{2})\\s*$");
    private static final Pattern TOTAL = Pattern.compile(
            "(?im)^\\s*(?:grand\\s+)?total(?:\\s+(?:due|amount|payable))?\\b[^\\n]*?([\\d,]+\\.\\d{2})\\s*$");

    private static final List<DateTimeFormatter> DATE_FORMATS = List.of(
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd/MM/yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd-MM-yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("d MMM yyyy", Locale.ENGLISH),
            DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH));

    public ExtractedInvoice extract(String text) {
        if (text == null || text.isBlank()) {
            return ExtractedInvoice.empty();
        }
        Map<String, Double> conf = new LinkedHashMap<>();

        String vendor = null;
        for (String line : text.split("\\R")) {
            String t = line.trim();
            if (!t.isEmpty() && !t.toLowerCase(Locale.ROOT).contains("invoice")) {
                vendor = t;
                break;
            }
        }
        conf.put("vendor", vendor == null ? 0.0 : STRONG);

        String number = firstGroup(INVOICE_NO, text);
        conf.put("invoiceNumber", number == null ? 0.0 : STRONG);

        String date = null;
        Matcher dm = DATE_LINE.matcher(text);
        if (dm.find()) {
            date = normalizeDate(dm.group(1));
        }
        conf.put("invoiceDate", date == null ? 0.0 : STRONG);

        String currency = firstGroup(CURRENCY_LINE, text);
        double currencyConf = STRONG;
        if (currency == null) {
            currencyConf = GUESS;
            if (text.contains("₹")) currency = "INR";
            else if (text.contains("$")) currency = "USD";
            else if (text.contains("€")) currency = "EUR";
        }
        conf.put("currency", currency == null ? 0.0 : currencyConf);

        BigDecimal subtotal = money(firstGroup(SUBTOTAL, text));
        BigDecimal tax = money(firstGroup(TAX, text));
        BigDecimal total = money(firstGroup(TOTAL, text));
        conf.put("subtotal", subtotal == null ? 0.0 : STRONG);
        conf.put("tax", tax == null ? 0.0 : STRONG);
        conf.put("total", total == null ? 0.0 : STRONG);

        List<LineItem> items = new ArrayList<>();
        for (String line : text.split("\\R")) {
            Matcher m = LINE_ITEM.matcher(line);
            if (m.matches()) {
                items.add(new LineItem(m.group(1).trim(), new BigDecimal(m.group(2)), money(m.group(3)), money(m.group(4))));
            }
        }
        conf.put("items", items.isEmpty() ? 0.0 : STRONG);

        return new ExtractedInvoice(vendor, number, date, currency, subtotal, tax, total, items, conf);
    }

    static String normalizeDate(String raw) {
        if (raw == null) return null;
        String s = raw.trim();
        for (DateTimeFormatter f : DATE_FORMATS) {
            try {
                return LocalDate.parse(s, f).toString();
            } catch (DateTimeParseException ignored) {
                // try the next format
            }
        }
        return null;
    }

    private static String firstGroup(Pattern p, String text) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(1).trim() : null;
    }

    private static BigDecimal money(String s) {
        if (s == null) return null;
        return new BigDecimal(s.replace(",", ""));
    }
}
