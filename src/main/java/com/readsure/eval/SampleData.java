package com.readsure.eval;

import com.readsure.model.ExtractedInvoice;
import com.readsure.model.LineItem;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

/**
 * Generates fake invoices with known answers. Used to seed the demo and to measure accuracy.
 * Everything is invented: no real company, person or document is involved.
 */
public final class SampleData {

    private SampleData() {
    }

    /** {@code truth} is what is PRINTED on the page. {@code inconsistent} means the printed total does not add up. */
    public record SampleDoc(String filename, String text, ExtractedInvoice truth, boolean inconsistent) {
    }

    private static final String[] VENDORS = {
            "Northwind Industrial Supplies Pvt Ltd", "Blue Harbor Logistics LLC", "Lakeside Office Mart",
            "Greenfield Packaging Co", "Summit Electricals Ltd", "Orbit Cloud Services Inc",
            "Maple Leaf Stationers", "Riverstone Hardware Traders"};
    private static final String[] ITEMS = {
            "Hydraulic hose", "Copper cable 10m", "A4 paper ream", "Safety gloves", "LED panel light",
            "Cable ties pack", "Packing tape roll", "Server rack rail", "Cloud storage plan", "Courier charge",
            "Steel bracket", "Label printer ribbon", "Toner cartridge", "Extension board"};
    private static final String[] CURRENCIES = {"INR", "USD", "EUR"};
    private static final int[] TAX_RATES = {5, 12, 18, 20};

    public static List<SampleDoc> generate(int count, long seed, int inconsistentEvery) {
        Random rnd = new Random(seed);
        List<SampleDoc> docs = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            String vendor = VENDORS[rnd.nextInt(VENDORS.length)];
            String currency = CURRENCIES[rnd.nextInt(CURRENCIES.length)];
            String number = String.format(Locale.ROOT, "INV-%d-%04d", 2026, 100 + i * 7 + rnd.nextInt(5));
            LocalDate date = LocalDate.of(2026, 1, 1).plusDays(rnd.nextInt(300));
            int rate = TAX_RATES[rnd.nextInt(TAX_RATES.length)];
            int layout = rnd.nextInt(3);

            List<LineItem> items = new ArrayList<>();
            BigDecimal subtotal = BigDecimal.ZERO;
            int lines = 2 + rnd.nextInt(4);
            for (int l = 0; l < lines; l++) {
                BigDecimal qty = BigDecimal.valueOf(1 + rnd.nextInt(20));
                BigDecimal unit = BigDecimal.valueOf(50 + rnd.nextInt(4950)).add(BigDecimal.valueOf(rnd.nextInt(100), 2));
                BigDecimal amount = qty.multiply(unit).setScale(2, RoundingMode.HALF_UP);
                items.add(new LineItem(ITEMS[rnd.nextInt(ITEMS.length)], qty, unit.setScale(2), amount));
                subtotal = subtotal.add(amount);
            }
            BigDecimal tax = subtotal.multiply(BigDecimal.valueOf(rate)).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            BigDecimal total = subtotal.add(tax);
            boolean inconsistent = inconsistentEvery > 0 && i % inconsistentEvery == 0;
            if (inconsistent) {
                total = total.add(BigDecimal.valueOf(50 + rnd.nextInt(450)));
            }

            String text = render(layout, vendor, number, date, currency, rate, items, subtotal, tax, total);
            ExtractedInvoice truth = new ExtractedInvoice(vendor, number, date.toString(), currency,
                    subtotal.setScale(2), tax.setScale(2), total.setScale(2), items, Map.of());
            docs.add(new SampleDoc("invoice-" + String.format("%03d", i) + ".txt", text, truth, inconsistent));
        }
        return docs;
    }

    private static String render(int layout, String vendor, String number, LocalDate date, String currency, int rate,
                                 List<LineItem> items, BigDecimal subtotal, BigDecimal tax, BigDecimal total) {
        StringBuilder sb = new StringBuilder();
        sb.append(vendor).append("\n");
        sb.append(layout == 1 ? "TAX INVOICE\n" : "INVOICE\n");
        switch (layout) {
            case 0 -> {
                sb.append("Invoice No: ").append(number).append("\n");
                sb.append("Date: ").append(date).append("\n");
                sb.append("Currency: ").append(currency).append("\n");
            }
            case 1 -> {
                sb.append("Inv No: ").append(number).append("\n");
                sb.append("Date: ").append(date.format(DateTimeFormatter.ofPattern("dd/MM/yyyy"))).append("\n");
                sb.append("Currency: ").append(currency).append("\n");
            }
            default -> {
                sb.append("Invoice Number: ").append(number).append("\n");
                sb.append("Invoice Date: ").append(date.format(DateTimeFormatter.ofPattern("dd-MMM-yyyy", Locale.ENGLISH))).append("\n");
                sb.append("Currency: ").append(currency).append("\n");
            }
        }
        sb.append("Payment terms: Net 30\n\n");
        sb.append(String.format(Locale.ROOT, "%-30s%-6s%-13s%s%n", "Description", "Qty", "Unit Price", "Amount"));
        for (LineItem it : items) {
            sb.append(String.format(Locale.ROOT, "%-30s%-6s%-13s%s%n", it.description(), it.quantity().toPlainString(),
                    it.unitPrice().toPlainString(), it.amount().toPlainString()));
        }
        sb.append("\n");
        sb.append("Subtotal: ").append(subtotal.setScale(2).toPlainString()).append("\n");
        if (layout == 1) {
            sb.append("GST @").append(rate).append("%   ").append(tax.setScale(2).toPlainString()).append("\n");
            sb.append("Total Due   ").append(total.setScale(2).toPlainString()).append("\n");
        } else if (layout == 2) {
            sb.append("VAT (").append(rate).append("%): ").append(tax.setScale(2).toPlainString()).append("\n");
            sb.append("Grand Total: ").append(total.setScale(2).toPlainString()).append("\n");
        } else {
            sb.append("Tax (").append(rate).append("%): ").append(tax.setScale(2).toPlainString()).append("\n");
            sb.append("Total: ").append(total.setScale(2).toPlainString()).append("\n");
        }
        sb.append("\nThank you for your business.\n");
        return sb.toString();
    }
}
