package com.example.chatbot.core;

import java.util.*;

/**
 * Offline embedding model: TF-IDF weighted bag of (stemmed) words, hashed into a fixed-size vector.
 * It needs no API key or network, so the project runs and is testable anywhere.
 * It is lexical (matches words, not meaning) - use provider "openai" for real semantic embeddings.
 */
public class HashingEmbeddingModel implements EmbeddingModel {
    private static final int DIMENSIONS = 1024;
    private final Set<String> extraStopWords;
    private final Map<String, Integer> docFreq = new HashMap<>();
    private int docCount = 0;

    public HashingEmbeddingModel(Collection<String> extraStopWords) {
        this.extraStopWords = new HashSet<>(extraStopWords);
    }

    @Override
    public synchronized void prepare(List<String> corpus) {
        docFreq.clear();
        docCount = corpus.size();
        for (String text : corpus) {
            for (String term : new HashSet<>(TextUtil.terms(text, extraStopWords))) docFreq.merge(term, 1, Integer::sum);
        }
    }

    private double idf(String term) {
        int df = docFreq.getOrDefault(term, 0);
        return Math.log((docCount + 1.0) / (df + 1.0)) + 1.0;
    }

    @Override
    public synchronized float[] embed(String text) {
        float[] v = new float[DIMENSIONS];
        Map<String, Integer> tf = new HashMap<>();
        for (String t : TextUtil.terms(text, extraStopWords)) tf.merge(t, 1, Integer::sum);
        for (Map.Entry<String, Integer> e : tf.entrySet()) {
            int bucket = Math.floorMod(e.getKey().hashCode() * 31 + 17, DIMENSIONS);
            v[bucket] += (float) ((1.0 + Math.log(e.getValue())) * idf(e.getKey()));
        }
        return VectorMath.normalize(v);
    }
}
