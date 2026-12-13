package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Brute-force cosine search over an in-memory list. For a knowledge base of a few dozen chunks this is
 * exact, instant, and has zero setup. (For thousands+ of chunks swap in pgvector/Chroma behind VectorStore.)
 */
public class InMemoryVectorStore implements VectorStore {
    private record Entry(Chunk chunk, float[] vector) {}
    private final List<Entry> entries = new CopyOnWriteArrayList<>();

    @Override public void add(Chunk chunk, float[] vector) { entries.add(new Entry(chunk, vector)); }
    @Override public void clear() { entries.clear(); }
    @Override public int size() { return entries.size(); }

    @Override
    public List<ScoredChunk> search(float[] query, int k) {
        List<ScoredChunk> scored = new ArrayList<>();
        for (Entry e : entries) scored.add(new ScoredChunk(e.chunk(), VectorMath.dot(query, e.vector())));
        scored.sort(Comparator.comparingDouble(ScoredChunk::score).reversed()
                .thenComparing(sc -> sc.chunk().id()));
        return scored.subList(0, Math.min(k, scored.size()));
    }
}
