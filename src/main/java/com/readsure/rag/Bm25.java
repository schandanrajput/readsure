package com.readsure.rag;

import com.readsure.rag.Models.Chunk;
import com.readsure.rag.Models.Scored;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Keyword ranking (BM25). Exact tokens such as invoice numbers are matched well, which embeddings often miss. */
public class Bm25 {

    private static final double K1 = 1.5;
    private static final double B = 0.75;
    private static final Set<String> STOP = Set.of(
            "a", "an", "the", "is", "are", "was", "of", "to", "in", "on", "for", "and", "or", "what", "which",
            "who", "how", "much", "many", "me", "my", "do", "does", "did", "with", "by", "from", "at", "it", "this",
            "that", "tell", "show", "give", "please");

    private final List<Chunk> chunks;
    private final List<Map<String, Integer>> termFreq = new ArrayList<>();
    private final List<Integer> lengths = new ArrayList<>();
    private final Map<String, Integer> docFreq = new HashMap<>();
    private final double avgLen;

    public Bm25(List<Chunk> chunks) {
        this.chunks = chunks;
        long total = 0;
        for (Chunk c : chunks) {
            List<String> tokens = tokenize(c.label() + " " + c.text());
            Map<String, Integer> tf = new HashMap<>();
            for (String t : tokens) {
                tf.merge(t, 1, Integer::sum);
            }
            termFreq.add(tf);
            lengths.add(tokens.size());
            total += tokens.size();
            for (String t : tf.keySet()) {
                docFreq.merge(t, 1, Integer::sum);
            }
        }
        this.avgLen = chunks.isEmpty() ? 1 : (double) total / chunks.size();
    }

    public List<Scored> search(String query, int k) {
        List<String> q = tokenize(query);
        List<Scored> out = new ArrayList<>();
        int n = chunks.size();
        for (int i = 0; i < n; i++) {
            double score = 0;
            Map<String, Integer> tf = termFreq.get(i);
            for (String term : q) {
                Integer f = tf.get(term);
                if (f == null) continue;
                int df = docFreq.getOrDefault(term, 0);
                double idf = Math.log(1 + (n - df + 0.5) / (df + 0.5));
                double norm = f + K1 * (1 - B + B * lengths.get(i) / avgLen);
                score += idf * (f * (K1 + 1)) / norm;
            }
            if (score > 0) {
                out.add(new Scored(chunks.get(i), score, score));
            }
        }
        out.sort(Comparator.comparingDouble(Scored::bm25).reversed());
        return out.size() > k ? out.subList(0, k) : out;
    }

    static List<String> tokenize(String text) {
        List<String> tokens = new ArrayList<>();
        for (String t : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (t.length() >= 2 && !STOP.contains(t)) {
                tokens.add(t);
            }
        }
        return tokens;
    }
}
