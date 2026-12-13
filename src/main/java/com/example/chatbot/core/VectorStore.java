package com.example.chatbot.core;

import java.util.List;

public interface VectorStore {
    void add(Chunk chunk, float[] vector);
    void clear();
    int size();
    /** Best matches first. */
    List<ScoredChunk> search(float[] query, int k);
}
