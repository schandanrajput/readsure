package com.readsure.gst;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.readsure.gst.InvestigationAgent.Outcome;
import com.readsure.gst.InvestigationAgent.Task;
import com.readsure.gst.InvestigationAgent.Tool;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The model is faked, so these tests check the loop and its limits, not how clever any model is. */
class AgentTest {

    private final InvestigationAgent agent = new InvestigationAgent(new ObjectMapper());

    private Task task(String related) {
        Map<String, Tool> tools = new LinkedHashMap<>();
        tools.put("related_invoices", new Tool("related", () -> related));
        tools.put("supplier_history", new Tool("history", () -> "No problems earlier."));
        tools.put("our_invoice", new Tool("ours", () -> "GST Rs 180.00"));
        tools.put("claim_deadline", new Tool("deadline", () -> "100 days left."));
        tools.put("rules", new Tool("rules", () -> "Rule text"));
        return new Task("GST in our books: Rs 180.00", "NOT_IN_SUPPLIER_STATEMENT", "PENDING",
                "Supplier has not reported it.", "Dear supplier, please report it.", tools);
    }

    private static UnaryOperator<String> script(String... replies) {
        ArrayDeque<String> q = new ArrayDeque<>(List.of(replies));
        return prompt -> q.isEmpty() ? "{\"action\":\"tool\",\"tool\":\"rules\"}" : q.poll();
    }

    private static final String CHECK = "{\"action\":\"tool\",\"tool\":\"rules\"}";

    @Test
    void cannotConcludeWithoutCheckingAnything() {
        Outcome o = agent.investigate(task("none"), script(finish("PENDING", "Please report it.")));
        assertEquals("fallback", o.mode());
        assertFalse(o.steps().isEmpty());
    }

    private static String finish(String rec, String message) {
        return "{\"action\":\"finish\",\"summary\":\"Looked into it.\",\"recommendation\":\"" + rec + "\",\"message\":\"" + message + "\"}";
    }

    @Test
    void modelChoosesToolsAndFinishes() {
        Outcome o = agent.investigate(task("none"), script("{\"action\":\"tool\",\"tool\":\"our_invoice\",\"why\":\"check\"}",
                finish("PENDING", "Please report Rs 180.00.")));
        assertEquals("ai", o.mode());
        assertEquals(1, o.steps().size());
        assertEquals(2, o.modelCalls());
        assertTrue(o.warnings().isEmpty(), o.warnings().toString());
    }

    @Test
    void cannotAcceptAMismatch() {
        Outcome o = agent.investigate(task("none"), script(CHECK, finish("ACCEPT", "All fine.")));
        assertEquals("PENDING", o.recommendation());
        assertFalse(o.warnings().isEmpty());
    }

    @Test
    void inventedAmountsAreDiscarded() {
        Outcome o = agent.investigate(task("none"), script(CHECK, finish("PENDING", "You owe Rs 999.00.")));
        assertEquals("Dear supplier, please report it.", o.message());
        assertFalse(o.warnings().isEmpty());
    }

    @Test
    void unknownOrRepeatedToolFallsBack() {
        Outcome unknown = agent.investigate(task("none"), script("{\"action\":\"tool\",\"tool\":\"delete_everything\"}"));
        assertEquals("fallback", unknown.mode());
        Outcome repeat = agent.investigate(task("none"), script("{\"action\":\"tool\",\"tool\":\"rules\"}", "{\"action\":\"tool\",\"tool\":\"rules\"}"));
        assertEquals("fallback", repeat.mode());
        assertEquals(1, repeat.steps().stream().filter(s -> s.tool().equals("rules")).count());
    }

    @Test
    void brokenModelFallsBack() {
        Outcome o = agent.investigate(task("none"), p -> {
            throw new IllegalStateException("quota");
        });
        assertEquals("fallback", o.mode());
        assertEquals("PENDING", o.recommendation());
    }

    @Test
    void stopsAtTheStepLimit() {
        List<String> prompts = new ArrayList<>();
        String[] names = {"related_invoices", "supplier_history", "our_invoice", "claim_deadline", "rules"};
        Map<String, Tool> tools = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) tools.put("t" + i, new Tool("x", () -> "ok"));
        for (String n : names) tools.put(n, new Tool("x", () -> "ok"));
        Task t = new Task("f", "TAX_AMOUNT_DIFF", "PENDING", "e", "d", tools);
        Outcome o = agent.investigate(t, p -> {
            prompts.add(p);
            return "{\"action\":\"tool\",\"tool\":\"t" + (prompts.size() - 1) + "\"}";
        });
        assertEquals(InvestigationAgent.MAX_MODEL_CALLS, o.modelCalls());
        assertEquals("fallback", o.mode());
    }

    @Test
    void ruleGuidedPlanAdaptsWhenTheInvoiceIsFoundElsewhere() {
        Outcome plain = agent.investigate(task("none"), null);
        Outcome found = agent.investigate(task(InvestigationAgent.RELATED_FLAG + " found"), null);
        assertEquals(5, plain.steps().size());
        assertEquals(2, found.steps().size());
        assertEquals("rule-guided", plain.mode());
    }

    @Test
    void claimDeadlineFollowsTheFinancialYear() {
        assertEquals(LocalDate.of(2027, 11, 30), InvestigationService.claimDeadline(LocalDate.of(2026, 4, 1)));
        assertEquals(LocalDate.of(2026, 11, 30), InvestigationService.claimDeadline(LocalDate.of(2026, 3, 31)));
    }
}
