package com.readsure.rag;

import java.util.List;

/** Small value types shared by the retrieval code. */
public final class Models {
    private Models() {
    }

    /** One document as the retriever sees it: a label, a one-line summary of its fields and its full text. */
    public record DocText(long id, String label, String facts, String text) {
    }

    public record Chunk(long docId, String label, String text) {
    }

    public record Scored(Chunk chunk, double bm25, double fused) {
    }

    public record Source(long docId, String label, String snippet) {
    }

    /** {@code grounded} is false when the system declined to answer because nothing relevant was found. */
    public record Answer(String answer, List<Source> sources, boolean grounded, String mode) {
    }
}
