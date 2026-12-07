package com.readsure.gst;

import com.readsure.gst.Reconciler.Entry;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Reads and writes the supplier statement as CSV: supplier,invoice_no,invoice_date,taxable_value,gst_amount.
 * This is a simplified stand-in for the supplier-reported side of GSTR-2B, not the portal's own JSON/Excel format.
 */
public final class StatementCsv {

    private StatementCsv() {
    }

    public static final int MAX_ROWS = 2000;
    public static final String HEADER = "supplier,invoice_no,invoice_date,taxable_value,gst_amount";

    private static final DateTimeFormatter[] DATES = {
            DateTimeFormatter.ISO_LOCAL_DATE,
            DateTimeFormatter.ofPattern("dd/MM/yyyy"),
            DateTimeFormatter.ofPattern("dd-MM-yyyy"),
            DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH)};

    public static List<Entry> parse(String text) {
        List<Entry> out = new ArrayList<>();
        String[] lines = text.replace("\r", "").split("\n");
        int[] idx = null;
        for (int n = 0; n < lines.length; n++) {
            String line = lines[n];
            if (line.isBlank()) continue;
            List<String> cells = split(line);
            if (idx == null) {
                idx = header(cells);
                continue;
            }
            if (out.size() >= MAX_ROWS) throw new IllegalArgumentException("Too many rows (max " + MAX_ROWS + ").");
            try {
                out.add(new Entry("s" + (out.size() + 1), cell(cells, idx[0]), cell(cells, idx[1]), date(cell(cells, idx[2])),
                        amount(cell(cells, idx[3])), amount(cell(cells, idx[4]))));
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("Line " + (n + 1) + ": " + e.getMessage());
            }
        }
        if (idx == null) throw new IllegalArgumentException("The file is empty.");
        return out;
    }

    public static String write(List<Entry> entries) {
        StringBuilder sb = new StringBuilder(HEADER).append('\n');
        for (Entry e : entries) {
            sb.append(quote(e.party())).append(',').append(quote(e.invoiceNo())).append(',')
                    .append(e.date() == null ? "" : e.date()).append(',')
                    .append(e.taxable() == null ? "" : e.taxable().toPlainString()).append(',')
                    .append(e.tax() == null ? "" : e.tax().toPlainString()).append('\n');
        }
        return sb.toString();
    }

    private static int[] header(List<String> cells) {
        String[] want = {"supplier", "invoice_no", "invoice_date", "taxable_value", "gst_amount"};
        int[] idx = new int[want.length];
        for (int i = 0; i < want.length; i++) {
            idx[i] = -1;
            for (int c = 0; c < cells.size(); c++) {
                if (cells.get(c).trim().toLowerCase(Locale.ROOT).equals(want[i])) idx[i] = c;
            }
            if (idx[i] < 0) throw new IllegalArgumentException("Missing column '" + want[i] + "'. Expected header: " + HEADER);
        }
        return idx;
    }

    private static String cell(List<String> cells, int i) {
        return i < cells.size() ? cells.get(i).trim() : "";
    }

    private static LocalDate date(String s) {
        if (s.isEmpty()) return null;
        for (DateTimeFormatter f : DATES) {
            try {
                return LocalDate.parse(s, f);
            } catch (DateTimeParseException ignored) {
            }
        }
        throw new IllegalArgumentException("Unrecognised date '" + s + "'.");
    }

    private static BigDecimal amount(String s) {
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s.replace(",", "").replace("Rs", "").replace("₹", "").trim());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Bad amount '" + s + "'.");
        }
    }

    private static List<String> split(String line) {
        List<String> cells = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    cur.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                cells.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        cells.add(cur.toString());
        return cells;
    }

    private static String quote(String s) {
        if (s == null) return "";
        if (s.contains(",") || s.contains("\"")) return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }
}
