package com.example.chatbot.core;

import java.time.Clock;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;

/** Wires the framework-free pipeline together. Used by Spring config, tests and the experiment runner. */
public final class ChatbotFactory {
    private ChatbotFactory() {}

    public record Built(ChatService service, UsageTracker usage, VectorStore store, int chunks, BudgetGuard budget) {}

    public static Built build(AiSettings s, PipelineOptions options, List<Document> docs,
                              EmbeddingModel embeddings, LlmClient llmOrNull, Clock clock) {
        TokenCounter counter = new CharTokenCounter();
        VectorStore store = new InMemoryVectorStore();
        Chunker chunker = new Chunker(counter, s.getChunking().getMaxTokens(), s.getChunking().getOverlapUnits());
        int chunks = new KnowledgeBaseIndexer(chunker, embeddings, store).index(docs);

        var stop = new HashSet<>(s.getRetrieval().getExtraStopWords());
        LlmClient llm = llmOrNull != null ? llmOrNull : new LocalExtractiveLlmClient(counter, stop);
        QueryProcessor qp = new QueryProcessor(stop);
        ContextSelector selector = new ContextSelector(counter, s.getRetrieval().getMinScore(),
                s.getRetrieval().getRelativeCutoff());
        Summarizer summarizer = new ExtractiveSummarizer(counter, s.getMemory().getMaxSummaryTokens());
        HistoryManager hm = new HistoryManager(counter, summarizer, s.getMemory().getWindowExchanges());
        PromptBuilder pb = new PromptBuilder(counter, hm, selector);
        CostCalculator cost = new CostCalculator(s.getPricing());
        UsageTracker usage = new UsageTracker(clock, ZoneId.of(s.getBudget().getZone()));
        BudgetGuard guard = new BudgetGuard(s.getBudget(), cost, usage);
        ChatService svc = new ChatService(s, options, counter, embeddings, store, qp, selector, hm, pb, llm, cost,
                guard, usage, new ConversationStore(), clock);
        return new Built(svc, usage, store, chunks, guard);
    }

    public static EmbeddingModel localEmbeddings(AiSettings s) {
        return new HashingEmbeddingModel(s.getRetrieval().getExtraStopWords());
    }
}
