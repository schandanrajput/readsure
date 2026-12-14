package com.readsure.rag;

import com.readsure.extract.GeminiClient;
import com.readsure.rag.Models.Answer;
import com.readsure.rag.Models.Chunk;
import com.readsure.rag.Models.DocText;
import com.readsure.rag.Models.Scored;
import com.readsure.rag.Models.Source;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Answers questions about the uploaded documents, and only from them.
 * Retrieval: BM25 keyword ranking, then (when a Gemini key exists) embeddings re-rank the candidates and
 * both rankings are merged with reciprocal rank fusion. Generation: Gemini answers from the retrieved text and
 * cites its sources; offline, the answer is the matching document's extracted fields.
 * If nothing relevant is found the service says it does not know instead of guessing.
 */
@Service
public class RagService {

    private static final Logger log = LoggerFactory.getLogger(RagService.class);
    private static final int WINDOW = 600;
    private static final int OVERLAP = 100;
    private static final int CANDIDATES = 12;
    private static final String DONT_KNOW = "I don't know based on the uploaded documents.";

    private final GeminiClient client;
    private final double minScore;
    private final int topK;
    private final Map<String, float[]> embeddingCache = new ConcurrentHashMap<>();

    public RagService(GeminiClient client,
                      @Value("${readsure.rag.min-score}") double minScore,
                      @Value("${readsure.rag.top-k}") int topK) {
        this.client = client;
        this.minScore = minScore;
        this.topK = topK;
    }

    public List<Chunk> chunk(List<DocText> docs) {
        List<Chunk> chunks = new ArrayList<>();
        for (DocText d : docs) {
            chunks.add(new Chunk(d.id(), d.label(), d.facts()));
            String text = d.text() == null ? "" : d.text().trim();
            for (int start = 0; start < text.length(); start += WINDOW - OVERLAP) {
                int end = Math.min(text.length(), start + WINDOW);
                chunks.add(new Chunk(d.id(), d.label(), text.substring(start, end)));
                if (end == text.length()) break;
            }
        }
        return chunks;
    }

    public List<Scored> retrieve(String question, List<DocText> docs) {
        return retrieve(question, docs, client.available());
    }

    /** Keyword search only: used by the evaluation so it never spends model quota. */
    public List<Scored> retrieveOffline(String question, List<DocText> docs) {
        return retrieve(question, docs, false);
    }

    private List<Scored> retrieve(String question, List<DocText> docs, boolean useModel) {
        Bm25 bm25 = new Bm25(chunk(docs));
        List<Scored> candidates = bm25.search(question, CANDIDATES);
        // A weak keyword match ends in "I don't know" anyway, so do not spend embedding calls on it.
        if (candidates.isEmpty() || !useModel || candidates.stream().mapToDouble(Scored::bm25).max().orElse(0) < minScore) {
            return candidates.size() > topK ? candidates.subList(0, topK) : candidates;
        }
        try {
            float[] q = client.embed(question);
            List<double[]> sims = new ArrayList<>();
            for (Scored s : candidates) {
                float[] v = embeddingCache.computeIfAbsent(s.chunk().text(), client::embed);
                sims.add(new double[]{cosine(q, v)});
            }
            Map<Integer, Integer> embRank = rankOf(sims);
            List<Scored> fused = new ArrayList<>();
            for (int i = 0; i < candidates.size(); i++) {
                double rrf = 1.0 / (60 + (i + 1)) + 1.0 / (60 + embRank.get(i));
                Scored s = candidates.get(i);
                fused.add(new Scored(s.chunk(), s.bm25(), rrf));
            }
            fused.sort(Comparator.comparingDouble(Scored::fused).reversed());
            return fused.size() > topK ? fused.subList(0, topK) : fused;
        } catch (Exception e) {
            log.warn("Embedding re-rank failed, keeping keyword order: {}", e.toString());
            return candidates.size() > topK ? candidates.subList(0, topK) : candidates;
        }
    }

    public Answer ask(String question, List<DocText> docs) {
        return ask(question, docs, client.available());
    }

    public Answer askOffline(String question, List<DocText> docs) {
        return ask(question, docs, false);
    }

    private Answer ask(String question, List<DocText> docs, boolean useModel) {
        String mode = useModel ? "gemini" : "offline";
        if (question == null || question.isBlank() || docs.isEmpty()) {
            return new Answer(DONT_KNOW, List.of(), false, mode);
        }
        List<Scored> hits = retrieve(question, docs, useModel);
        if (hits.isEmpty() || hits.stream().mapToDouble(Scored::bm25).max().orElse(0) < minScore) {
            return new Answer(DONT_KNOW, List.of(), false, mode);
        }
        List<Source> sources = new ArrayList<>();
        for (Scored s : hits) {
            String snippet = s.chunk().text().length() > 220 ? s.chunk().text().substring(0, 220) + "…" : s.chunk().text();
            sources.add(new Source(s.chunk().docId(), s.chunk().label(), snippet.replaceAll("\\s+", " ")));
        }

        if (useModel) {
            try {
                StringBuilder ctx = new StringBuilder();
                for (Scored s : hits) {
                    ctx.append("[Doc ").append(s.chunk().docId()).append("] ").append(s.chunk().text()).append("\n\n");
                }
                String prompt = "You answer questions about uploaded business documents. Use ONLY the context below. "
                        + "If the answer is not in the context, reply exactly: " + DONT_KNOW + " "
                        + "Be brief and cite the document like [Doc 3].\n\nCONTEXT:\n" + ctx + "QUESTION: " + question;
                String text = client.generate(prompt, null, null, false).trim();
                return new Answer(text.isEmpty() ? DONT_KNOW : text, sources, !text.startsWith("I don't know"), "gemini");
            } catch (Exception e) {
                log.warn("Gemini answer failed, using extractive answer: {}", e.toString());
            }
        }
        Chunk best = hits.get(0).chunk();
        String facts = docs.stream().filter(d -> d.id() == best.docId()).map(DocText::facts).findFirst().orElse(best.text());
        return new Answer("Best match is Doc " + best.docId() + ": " + facts, sources, true, "offline");
    }

    private static Map<Integer, Integer> rankOf(List<double[]> sims) {
        List<Integer> order = new ArrayList<>();
        for (int i = 0; i < sims.size(); i++) order.add(i);
        order.sort((a, b) -> Double.compare(sims.get(b)[0], sims.get(a)[0]));
        Map<Integer, Integer> rank = new HashMap<>();
        for (int r = 0; r < order.size(); r++) rank.put(order.get(r), r + 1);
        return rank;
    }

    static double cosine(float[] a, float[] b) {
        double dot = 0, na = 0, nb = 0;
        int n = Math.min(a.length, b.length);
        for (int i = 0; i < n; i++) {
            dot += a[i] * b[i];
            na += a[i] * a[i];
            nb += b[i] * b[i];
        }
        return na == 0 || nb == 0 ? 0 : dot / (Math.sqrt(na) * Math.sqrt(nb));
    }
}
