package com.readsure;

import com.readsure.rag.Bm25;
import com.readsure.rag.Models.Chunk;
import com.readsure.rag.Models.Scored;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class Bm25Test {
    @Test
    void relevantChunkRanksFirst() {
        Bm25 bm25 = new Bm25(List.of(
                new Chunk(1, "INV-2026-0107", "Invoice INV-2026-0107 from Northwind total 5000 INR"),
                new Chunk(2, "INV-2026-0142", "Packing tape roll and cable ties pack for office")));
        List<Scored> hits = bm25.search("total of invoice INV-2026-0107", 3);
        assertTrue(!hits.isEmpty());
        assertEquals(1, hits.get(0).chunk().docId());
    }

    @Test
    void unrelatedQueryScoresNothing() {
        Bm25 bm25 = new Bm25(List.of(new Chunk(1, "a", "Invoice total 5000")));
        assertTrue(bm25.search("weather forecast tomorrow", 3).isEmpty());
    }
}
