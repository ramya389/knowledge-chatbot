package com.example.chatbot.core;

import java.util.List;

/** Ingestion half of the RAG pipeline: documents -> chunks -> embeddings -> vector store. */
public class KnowledgeBaseIndexer {
    private final Chunker chunker;
    private final EmbeddingModel embeddings;
    private final VectorStore store;

    public KnowledgeBaseIndexer(Chunker chunker, EmbeddingModel embeddings, VectorStore store) {
        this.chunker = chunker;
        this.embeddings = embeddings;
        this.store = store;
    }

    /** @return number of chunks indexed */
    public int index(List<Document> documents) {
        List<Chunk> chunks = chunker.chunkAll(documents);
        embeddings.prepare(chunks.stream().map(Chunk::embedText).toList());
        List<float[]> vectors = embeddings.embedAll(chunks.stream().map(Chunk::embedText).toList());
        store.clear();
        for (int i = 0; i < chunks.size(); i++) store.add(chunks.get(i), vectors.get(i));
        return chunks.size();
    }
}
