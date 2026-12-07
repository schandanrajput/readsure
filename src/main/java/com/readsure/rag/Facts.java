package com.readsure.rag;

import com.readsure.model.ExtractedInvoice;

/** One-line, human-readable summary of a document's fields. It is both the first retrieval chunk and the offline answer. */
public final class Facts {
    private Facts() {
    }

    public static String format(ExtractedInvoice inv) {
        StringBuilder sb = new StringBuilder();
        sb.append("Invoice ").append(nz(inv.invoiceNumber()));
        sb.append(" issued by ").append(nz(inv.vendor()));
        sb.append(" dated ").append(nz(inv.invoiceDate())).append(". ");
        sb.append("Subtotal ").append(nz(inv.subtotal())).append(", tax ").append(nz(inv.tax()));
        sb.append(", total ").append(nz(inv.total())).append(" ").append(inv.currency() == null ? "" : inv.currency()).append(". ");
        sb.append(inv.itemsOrEmpty().size()).append(" line items.");
        return sb.toString();
    }

    private static String nz(Object o) {
        return o == null ? "unknown" : o.toString();
    }
}
