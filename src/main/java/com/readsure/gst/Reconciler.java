package com.readsure.gst;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Compares "our books" with "what the supplier reported" and says, for every invoice, why they differ.
 * Pure logic with no database or model calls, so every rule can be unit-tested.
 */
public final class Reconciler {

    private Reconciler() {
    }

    /** Differences up to this amount are treated as rounding. */
    public static final BigDecimal TOLERANCE = new BigDecimal("1.00");

    public enum Reason {
        MATCHED,
        MATCHED_FORMAT_DIFF,
        TAX_AMOUNT_DIFF,
        TAXABLE_VALUE_DIFF,
        DATE_PERIOD_DIFF,
        POSSIBLE_INVOICE_NO_TYPO,
        NOT_IN_SUPPLIER_STATEMENT,
        NOT_IN_BOOKS
    }

    /** The only two outcomes the tool will suggest on its own. Anything doubtful waits for a person. */
    public enum Action {ACCEPT, PENDING}

    public record Entry(String ref, String party, String invoiceNo, LocalDate date, BigDecimal taxable, BigDecimal tax) {
    }

    public record Result(Reason reason, Entry books, Entry supplier) {
        public Action action() {
            return reason == Reason.MATCHED || reason == Reason.MATCHED_FORMAT_DIFF ? Action.ACCEPT : Action.PENDING;
        }
    }

    public static List<Result> reconcile(List<Entry> books, List<Entry> supplier) {
        List<Result> out = new ArrayList<>();
        boolean[] usedSupplier = new boolean[supplier.size()];
        boolean[] usedBooks = new boolean[books.size()];

        // Pass 1: same supplier and the same invoice number once punctuation and zeros are ignored.
        for (int b = 0; b < books.size(); b++) {
            Entry book = books.get(b);
            int best = -1;
            for (int s = 0; s < supplier.size(); s++) {
                if (usedSupplier[s]) continue;
                Entry sup = supplier.get(s);
                if (similarParty(book.party(), sup.party()) && normInvoice(book.invoiceNo()).equals(normInvoice(sup.invoiceNo()))) {
                    best = s;
                    break;
                }
            }
            if (best >= 0) {
                usedBooks[b] = true;
                usedSupplier[best] = true;
                out.add(new Result(classifyPair(book, supplier.get(best)), book, supplier.get(best)));
            }
        }

        // Pass 2: same supplier, identical amounts, invoice number a couple of characters apart (likely a typing slip).
        for (int b = 0; b < books.size(); b++) {
            if (usedBooks[b]) continue;
            Entry book = books.get(b);
            for (int s = 0; s < supplier.size(); s++) {
                if (usedSupplier[s]) continue;
                Entry sup = supplier.get(s);
                if (similarParty(book.party(), sup.party())
                        && close(book.tax(), sup.tax()) && close(book.taxable(), sup.taxable())
                        && levenshtein(normInvoice(book.invoiceNo()), normInvoice(sup.invoiceNo())) <= 2) {
                    usedBooks[b] = true;
                    usedSupplier[s] = true;
                    out.add(new Result(Reason.POSSIBLE_INVOICE_NO_TYPO, book, sup));
                    break;
                }
            }
        }

        for (int b = 0; b < books.size(); b++) {
            if (!usedBooks[b]) out.add(new Result(Reason.NOT_IN_SUPPLIER_STATEMENT, books.get(b), null));
        }
        for (int s = 0; s < supplier.size(); s++) {
            if (!usedSupplier[s]) out.add(new Result(Reason.NOT_IN_BOOKS, null, supplier.get(s)));
        }
        return out;
    }

    static Reason classifyPair(Entry book, Entry sup) {
        if (!close(book.tax(), sup.tax())) return Reason.TAX_AMOUNT_DIFF;
        if (!close(book.taxable(), sup.taxable())) return Reason.TAXABLE_VALUE_DIFF;
        if (book.date() != null && sup.date() != null
                && (book.date().getYear() != sup.date().getYear() || book.date().getMonth() != sup.date().getMonth())) {
            return Reason.DATE_PERIOD_DIFF;
        }
        if (book.invoiceNo() != null && sup.invoiceNo() != null && !book.invoiceNo().trim().equalsIgnoreCase(sup.invoiceNo().trim())) {
            return Reason.MATCHED_FORMAT_DIFF;
        }
        return Reason.MATCHED;
    }

    /** Amounts that are missing on either side count as equal: nothing to compare. */
    private static boolean close(BigDecimal a, BigDecimal b) {
        if (a == null || b == null) return true;
        return a.subtract(b).abs().compareTo(TOLERANCE) <= 0;
    }

    /** "INV/2026/0156", "inv-2026-156" and "INV 2026 156" all become INV2026156. */
    static String normInvoice(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder();
        for (String part : s.toUpperCase(Locale.ROOT).split("[^A-Z0-9]+")) {
            if (part.isEmpty()) continue;
            // Zeros are dropped per piece, so "0156" and "156" agree but "2026" stays "2026".
            sb.append(part.matches("[0-9]+") ? part.replaceFirst("^0+(?=[0-9])", "") : part);
        }
        return sb.toString();
    }

    private static final Set<String> NOISE = Set.of("pvt", "private", "ltd", "limited", "llp", "llc", "inc", "co", "company", "and", "the");

    static Set<String> partyTokens(String name) {
        Set<String> t = new HashSet<>();
        if (name == null) return t;
        for (String w : name.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (!w.isEmpty() && !NOISE.contains(w)) t.add(w);
        }
        return t;
    }

    static boolean similarParty(String a, String b) {
        Set<String> x = partyTokens(a), y = partyTokens(b);
        if (x.isEmpty() || y.isEmpty()) return false;
        Set<String> inter = new HashSet<>(x);
        inter.retainAll(y);
        if (inter.size() == Math.min(x.size(), y.size())) return true;   // one name contains the other
        Set<String> union = new HashSet<>(x);
        union.addAll(y);
        return (double) inter.size() / union.size() >= 0.5;
    }

    static int levenshtein(String a, String b) {
        int[] prev = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            int[] cur = new int[b.length() + 1];
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            prev = cur;
        }
        return prev[b.length()];
    }
}
