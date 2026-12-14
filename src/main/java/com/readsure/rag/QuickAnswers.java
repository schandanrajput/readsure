package com.readsure.rag;

import com.readsure.model.DocStatus;
import com.readsure.model.ExtractedInvoice;
import com.readsure.model.Issue;
import com.readsure.rag.Models.Answer;
import com.readsure.rag.Models.Source;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Answers the everyday messages with ordinary code, so they cost no model tokens: small talk, help,
 * counts, the list of invoices with problems, and simple facts about one invoice number.
 * Anything it does not recognise is left for the retrieval code.
 */
@Component
public class QuickAnswers {

    public record Item(long id, String label, DocStatus status, ExtractedInvoice invoice, List<Issue> issues) {
    }

    private static final int MAX_LISTED = 8;
    private static final String HELP = """
            You can ask me:
            • How many invoices are there?
            • Which invoices are incorrect?
            • List all invoices
            • What is the total (or tax, date, supplier, status) of invoice INV-2026-0156?
            • Why does invoice INV-2026-0156 need review?
            • How do I upload an invoice?
            You can also ask about the text inside the uploaded documents.""";

    /** Something shaped like an invoice number: letters and digits joined by - or /, ending in digits. */
    private static final Pattern LOOKS_LIKE_NUMBER = Pattern.compile("\\b[a-z]{2,}(?:[-/][a-z0-9]+)*[-/]\\d{2,}\\b");

    public Optional<Answer> answer(String question, Supplier<List<Item>> documents) {
        String q = question.toLowerCase(Locale.ROOT).replaceAll("[\"'“”‘’?!.,]+", " ").replaceAll("\\s+", " ").trim();
        String chat = smallTalk(q);
        if (chat != null) {
            return reply(chat);
        }
        List<Item> all = documents.get();
        Optional<Answer> one = aboutOneInvoice(q, all);
        if (one.isPresent() || LOOKS_LIKE_NUMBER.matcher(q).find()) {
            return one;
        }
        return aboutAllInvoices(q, all);
    }

    private static String smallTalk(String q) {
        if (q.matches("(hi+|hello|hey|namaste|good (morning|afternoon|evening))( there| readsure)?")) {
            return "Hello! Ask me about the uploaded invoices, or type \"help\" to see examples.";
        }
        if (q.matches("how are you( doing)?( today)?")) {
            return "I'm working fine, thank you. How can I help with your invoices?";
        }
        if (q.matches("(ok |okay |great |good |nice )?(thanks|thank you|thankyou|thx)( so much| a lot| very much)?")) {
            return "You're welcome.";
        }
        if (q.matches("(ok |okay )?(bye|goodbye|good bye|see you|good night)")) {
            return "Goodbye!";
        }
        if (q.matches("(ok|okay|fine|good|great|nice|cool|awesome|got it|yes|no)")) {
            return "Okay. Ask me anything about your invoices, or type \"help\".";
        }
        if (q.matches("(who|what) are you|what is (your name|readsure)|what does (this app|readsure) do")) {
            return "I'm the ReadSure assistant. ReadSure reads invoices, checks that the numbers add up, "
                    + "and sends doubtful ones to a person.";
        }
        if (q.matches("help( me)?|what can (you|i) (do|ask)( you| here)?|how (can|do) (you help|i use (this|this app|you|readsure))")) {
            return HELP;
        }
        if (q.matches("how (do|can|to) (i )?(upload|add) .{0,40}")) {
            return "Go to the Dashboard, click Choose files, then Read documents. Only reviewer accounts can upload.";
        }
        return null;
    }

    private Optional<Answer> aboutOneInvoice(String q, List<Item> all) {
        List<Item> named = new ArrayList<>();
        for (Item it : all) {
            String number = it.invoice().invoiceNumber();
            if (number != null && !number.isBlank()
                    && Pattern.compile("(?<![a-z0-9/-])" + Pattern.quote(number.toLowerCase(Locale.ROOT)) + "(?![a-z0-9/-])")
                    .matcher(q).find()) {
                named.add(it);
            }
        }
        if (named.isEmpty()) {
            Matcher m = LOOKS_LIKE_NUMBER.matcher(q);
            // Other references in the text (a PO number, say) are left to the retrieval code.
            if (!m.find() || !has(q, "invoice|bill")) return Optional.empty();
            return reply("I can't find invoice " + m.group().toUpperCase(Locale.ROOT)
                    + ". Check the number on the Documents page. Uploads are cleared when the server restarts.");
        }
        // Comparing two different invoices is left to the retrieval code.
        if (named.stream().map(i -> i.invoice().invoiceNumber().toLowerCase(Locale.ROOT)).distinct().count() > 1) {
            return Optional.empty();
        }
        StringBuilder out = new StringBuilder();
        for (Item it : named) {
            String facts = factsAsked(q, it);
            if (facts == null) return Optional.empty();
            if (out.length() > 0) out.append('\n');
            out.append(facts);
        }
        return Optional.of(new Answer(out.toString(), sources(named), true, "app"));
    }

    /** Null when the question asks for something this class does not know. */
    private static String factsAsked(String q, Item it) {
        ExtractedInvoice i = it.invoice();
        String currency = i.currency() == null ? "" : " " + i.currency();
        List<String> parts = new ArrayList<>();
        if (has(q, "subtotal|sub total")) parts.add("subtotal " + value(i.subtotal()) + currency);
        if (has(q, "total|amount")) parts.add("total " + value(i.total()) + currency);
        if (has(q, "tax|gst")) parts.add("tax " + value(i.tax()) + currency);
        if (has(q, "date|dated|when")) parts.add("dated " + value(i.invoiceDate()));
        if (has(q, "who|vendor|supplier|issued")) parts.add("issued by " + value(i.vendor()));
        if (has(q, "currency")) parts.add("currency " + value(i.currency()));
        boolean status = has(q, "status|why|wrong|incorrect|problem|issue|issues|error|review|approved|accepted|rejected|correct");
        if (status) parts.add("status: " + name(it.status()) + reasons(it));
        return parts.isEmpty() ? null : "Invoice " + i.invoiceNumber() + ": " + String.join("; ", parts) + ".";
    }

    private Optional<Answer> aboutAllInvoices(String q, List<Item> all) {
        boolean aboutDocs = has(q, "invoices?|documents?|files?|bills?");
        boolean count = has(q, "how (many|any)|number of|count of|total number");
        boolean problems = has(q, "incorrect|wrong|invalid|errors?|failed|problems?|issues|mistakes?|needs? review|review queue|pending review");
        boolean filtered = has(q, "above|below|over|under|more than|less than|between|from|by|month|week|year");

        if (filtered) return Optional.empty();
        if (problems && (aboutDocs || has(q, "review"))) {
            List<Item> bad = withStatus(all, DocStatus.NEEDS_REVIEW);
            if (bad.isEmpty()) return reply("No invoices are waiting for review.");
            StringBuilder s = new StringBuilder(bad.size() + (bad.size() == 1 ? " invoice needs" : " invoices need") + " review:");
            listed(bad).forEach(i -> s.append("\n• ").append(title(i)).append(reasons(i)));
            return Optional.of(new Answer(more(s, bad), sources(listed(bad)), true, "app"));
        }
        for (DocStatus status : new DocStatus[]{DocStatus.APPROVED, DocStatus.REJECTED, DocStatus.AUTO_ACCEPTED}) {
            String word = status == DocStatus.APPROVED ? "approved" : status == DocStatus.REJECTED ? "rejected" : "(auto )?accepted";
            if (has(q, word) && aboutDocs) return Optional.of(listOf(withStatus(all, status), name(status) + " invoices"));
        }
        if (count && aboutDocs) {
            if (all.isEmpty()) return reply("There are no invoices yet.");
            return reply(all.size() + (all.size() == 1 ? " invoice: " : " invoices: ")
                    + withStatus(all, DocStatus.AUTO_ACCEPTED).size() + " auto accepted, "
                    + withStatus(all, DocStatus.APPROVED).size() + " approved, "
                    + withStatus(all, DocStatus.NEEDS_REVIEW).size() + " need review, "
                    + withStatus(all, DocStatus.REJECTED).size() + " rejected.");
        }
        if (q.matches("(please )?(list|show|show me|which are|what are)( all)?( the| my)? (invoices|documents)|all (invoices|documents)")) {
            return Optional.of(listOf(all, "invoices"));
        }
        return Optional.empty();
    }

    private static Answer listOf(List<Item> items, String what) {
        if (items.isEmpty()) return new Answer("There are no " + what + ".", List.of(), true, "app");
        StringBuilder s = new StringBuilder(items.size() + " " + what + ":");
        listed(items).forEach(i -> s.append("\n• ").append(title(i)).append(", total ").append(value(i.invoice().total()))
                .append(" (").append(name(i.status())).append(')'));
        return new Answer(more(s, items), sources(listed(items)), true, "app");
    }

    private static Optional<Answer> reply(String text) {
        return Optional.of(new Answer(text, List.of(), true, "app"));
    }

    private static boolean has(String q, String words) {
        return Pattern.compile("\\b(" + words + ")\\b").matcher(q).find();
    }

    private static List<Item> withStatus(List<Item> all, DocStatus status) {
        return all.stream().filter(i -> i.status() == status).toList();
    }

    private static List<Item> listed(List<Item> items) {
        return items.size() > MAX_LISTED ? items.subList(0, MAX_LISTED) : items;
    }

    private static String more(StringBuilder s, List<Item> items) {
        if (items.size() > MAX_LISTED) s.append("\n…and ").append(items.size() - MAX_LISTED).append(" more on the Documents page.");
        return s.toString();
    }

    private static List<Source> sources(List<Item> items) {
        return items.stream().map(i -> new Source(i.id(), i.label(), title(i))).toList();
    }

    private static String title(Item i) {
        String number = i.invoice().invoiceNumber();
        return number == null ? i.label() : number + " from " + value(i.invoice().vendor());
    }

    private static String reasons(Item i) {
        if (i.status() != DocStatus.NEEDS_REVIEW) return "";
        if (i.issues().isEmpty()) return " (the reading was not confident enough)";
        return " (" + String.join("; ", i.issues().stream().map(Issue::message).toList()) + ")";
    }

    private static String name(DocStatus status) {
        return status.name().toLowerCase(Locale.ROOT).replace('_', ' ');
    }

    private static String value(Object o) {
        return o == null ? "not read" : o.toString();
    }
}
