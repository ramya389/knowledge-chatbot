package com.example.chatbot;

import com.example.chatbot.core.*;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

/** Shared helpers: builds the real pipeline on the real knowledge base, with a controllable clock. */
public final class TestSupport {
    private TestSupport() {}

    /** A clock tests can move forward. */
    public static final class MutableClock extends Clock {
        private Instant now = Instant.parse("2026-12-12T10:00:00Z");
        public void advanceSeconds(long s) { now = now.plusSeconds(s); }
        @Override public java.time.ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    /** Wraps an LLM and counts calls / remembers the last prompt. */
    public static final class SpyLlm implements LlmClient {
        final LlmClient delegate;
        public final AtomicInteger calls = new AtomicInteger();
        public volatile Prompt lastPrompt;
        public SpyLlm(LlmClient delegate) { this.delegate = delegate; }
        @Override public LlmResponse complete(Prompt p, int max) {
            calls.incrementAndGet();
            lastPrompt = p;
            return delegate.complete(p, max);
        }
    }

    public static List<Document> docs(AiSettings s) {
        try {
            return DocumentLoader.loadFolder(Path.of("src/main/resources/knowledge-base"), s.getKnowledgeBaseExclude());
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    public static SpyLlm spy(AiSettings s) {
        return new SpyLlm(new LocalExtractiveLlmClient(new CharTokenCounter(), s.getRetrieval().getExtraStopWords()));
    }

    public static ChatbotFactory.Built build(AiSettings s, PipelineOptions o, SpyLlm llm, Clock clock) {
        return ChatbotFactory.build(s, o, docs(s), ChatbotFactory.localEmbeddings(s), llm, clock);
    }

    /** Full control: any LLM and any embedding model. */
    public static ChatbotFactory.Built build(AiSettings s, PipelineOptions o, LlmClient llm, EmbeddingModel emb, Clock clock) {
        return ChatbotFactory.build(s, o, docs(s), emb, llm, clock);
    }

    /**
     * Wraps the offline embedding model: counts question embeddings, can be told to fail, and can pretend the server
     * reported token usage (reportedTokens >= 0) or did not (reportedTokens = -1).
     */
    public static final class CountingEmbeddings implements EmbeddingModel {
        private final EmbeddingModel delegate;
        public final AtomicInteger calls = new AtomicInteger();
        public volatile boolean fail = false;
        public volatile int reportedTokens = -1;
        public CountingEmbeddings(AiSettings s) { this.delegate = ChatbotFactory.localEmbeddings(s); }
        @Override public float[] embed(String text) { return delegate.embed(text); }     // used while indexing (not counted)
        @Override public void prepare(List<String> corpus) { delegate.prepare(corpus); }
        @Override public EmbeddingResult embedWithUsage(String text) {                   // used for questions (counted)
            calls.incrementAndGet();
            if (fail) throw new LlmException("embedding server down");
            float[] v = delegate.embed(text);
            return reportedTokens >= 0 ? new EmbeddingResult(v, reportedTokens, true) : EmbeddingResult.unreported(v);
        }
    }

    public static ChatbotFactory.Built build(AiSettings s, SpyLlm llm) {
        return build(s, PipelineOptions.optimized(s), llm, new MutableClock());
    }
}
