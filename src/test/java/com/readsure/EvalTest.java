package com.readsure;

import com.readsure.eval.EvalService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

@SpringBootTest(properties = {"readsure.gemini.api-key=", "readsure.seed-samples=false"})
class EvalTest {

    @Autowired
    EvalService eval;

    @Test
    void offlineModeNeverAcceptsAWrongInvoiceSilently() {
        EvalService.EvalReport r = eval.run();
        assertEquals(0, r.extraction().silentErrors(), r.toString());
        assertEquals(r.extraction().inconsistentDocs(), r.extraction().inconsistentFlagged(), r.toString());
        assertTrue(r.extraction().fieldAccuracy() >= 0.9, r.toString());
    }

    @Test
    void offTopicQuestionsAreRefused() {
        EvalService.EvalReport r = eval.run();
        assertEquals(r.rag().unanswerable(), r.rag().correctlyRefused(), r.toString());
        assertTrue(r.rag().retrievalHitAt3() >= 0.8, r.toString());
    }
}
