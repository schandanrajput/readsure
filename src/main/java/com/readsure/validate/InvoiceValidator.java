package com.readsure.validate;

import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.model.LineItem;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;

/**
 * Cross-field checks. A reading can be confident and still wrong, so the numbers must agree:
 * line amounts, subtotal, tax and total have to add up. This mirrors the physics checks
 * used in the meter-reading project.
 */
@Component
public class InvoiceValidator {

    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    public List<Issue> validate(ExtractedInvoice inv) {
        List<Issue> issues = new ArrayList<>();

        require(issues, "vendor", inv.vendor());
        require(issues, "invoiceNumber", inv.invoiceNumber());
        require(issues, "invoiceDate", inv.invoiceDate());
        if (inv.total() == null) {
            issues.add(new Issue("total", "MISSING_FIELD", "total is missing"));
        }

        if (inv.invoiceDate() != null) {
            try {
                if (LocalDate.parse(inv.invoiceDate()).isAfter(LocalDate.now().plusDays(1))) {
                    issues.add(new Issue("invoiceDate", "DATE_IN_FUTURE", "invoice date is in the future"));
                }
            } catch (DateTimeParseException e) {
                issues.add(new Issue("invoiceDate", "DATE_INVALID", "invoice date is not a valid date"));
            }
        }

        BigDecimal itemSum = BigDecimal.ZERO;
        int row = 0;
        for (LineItem item : inv.itemsOrEmpty()) {
            row++;
            if (item.quantity() != null && item.unitPrice() != null && item.amount() != null) {
                BigDecimal expected = item.quantity().multiply(item.unitPrice());
                if (differs(expected, item.amount())) {
                    issues.add(new Issue("items", "ITEM_MATH", "line " + row + ": quantity x unit price is " + expected.setScale(2, java.math.RoundingMode.HALF_UP) + " but amount is " + item.amount()));
                }
            }
            if (item.amount() != null) {
                itemSum = itemSum.add(item.amount());
            }
        }

        if (inv.subtotal() != null && !inv.itemsOrEmpty().isEmpty() && differs(itemSum, inv.subtotal())) {
            issues.add(new Issue("subtotal", "SUBTOTAL_SUM", "line amounts add up to " + itemSum + " but subtotal is " + inv.subtotal()));
        }

        if (inv.subtotal() != null && inv.total() != null) {
            BigDecimal tax = inv.tax() == null ? BigDecimal.ZERO : inv.tax();
            BigDecimal expected = inv.subtotal().add(tax);
            if (differs(expected, inv.total())) {
                issues.add(new Issue("total", "TOTAL_SUM", "subtotal + tax is " + expected + " but total is " + inv.total()));
            }
        }
        return issues;
    }

    private static void require(List<Issue> issues, String field, String value) {
        if (value == null || value.isBlank()) {
            issues.add(new Issue(field, "MISSING_FIELD", field + " is missing"));
        }
    }

    private static boolean differs(BigDecimal a, BigDecimal b) {
        return a.subtract(b).abs().compareTo(TOLERANCE) > 0;
    }
}
