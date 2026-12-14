package com.readsure;

import com.readsure.model.DocStatus;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.rag.QuickAnswers;
import com.readsure.rag.QuickAnswers.Item;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class QuickAnswersTest {

    private final QuickAnswers quick = new QuickAnswers();

    private static Item item(long id, String number, String total, DocStatus status, Issue... issues) {
        ExtractedInvoice inv = new ExtractedInvoice("Sunrise Traders", number, "2026-09-01", "INR",
                new BigDecimal("6000"), new BigDecimal("1080"), new BigDecimal(total), List.of(), Map.of());
        return new Item(id, "Doc " + id, status, inv, List.of(issues));
    }

    private final List<Item> docs = List.of(
            item(1, "SUN-2026-0901", "7080", DocStatus.AUTO_ACCEPTED),
            item(2, "SUN-2026-0902", "7880", DocStatus.NEEDS_REVIEW,
                    new Issue("total", "TOTAL_SUM", "subtotal + tax is 7080 but total is 7880")));

    private String ask(String question) {
        return quick.answer(question, () -> docs).orElseThrow().answer();
    }

    @Test
    void smallTalkNeedsNoDocuments() {
        for (String q : new String[]{"Hi!", "hello", "Thank you so much", "bye", "ok", "who are you?", "help", "How do I upload an invoice?"}) {
            assertTrue(quick.answer(q, () -> {
                throw new AssertionError("documents were loaded for: " + q);
            }).isPresent(), q);
        }
    }

    @Test
    void countsAndProblemsAreAnswered() {
        assertTrue(ask("how any invoices in document").startsWith("2 invoices: 1 auto accepted"));
        assertTrue(ask("How many invoices are there?").contains("1 need review"));
        String bad = ask("tell me about the incorrect invoices");
        assertTrue(bad.contains("SUN-2026-0902") && bad.contains("total is 7880"), bad);
        assertTrue(!bad.contains("SUN-2026-0901"), bad);
        assertTrue(ask("list all invoices").contains("SUN-2026-0901"));
    }

    @Test
    void factsAboutOneInvoice() {
        assertEquals("Invoice SUN-2026-0901: issued by Sunrise Traders.", ask("\"Who issued invoice SUN-2026-0901?\""));
        assertEquals("Invoice SUN-2026-0901: total 7080 INR.", ask("What is the total of invoice sun-2026-0901?"));
        assertTrue(ask("Why does invoice SUN-2026-0902 need review?").contains("needs review (subtotal + tax"));
        assertTrue(ask("total of invoice SUN-2026-9999").startsWith("I can't find invoice SUN-2026-9999"));
    }

    @Test
    void everythingElseGoesToRetrieval() {
        for (String q : new String[]{"Which invoices have a total above 10000?", "What did we buy from Sunrise?",
                "What items are on invoice SUN-2026-0901?", "What is PO-4471?", "What is the weather today?",
                "Compare totals of SUN-2026-0901 and SUN-2026-0902"}) {
            assertTrue(quick.answer(q, () -> docs).isEmpty(), q);
        }
    }
}
