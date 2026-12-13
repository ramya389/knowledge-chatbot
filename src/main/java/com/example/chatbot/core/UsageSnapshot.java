package com.example.chatbot.core;

import java.util.List;

public record UsageSnapshot(long requests, long llmCalls, long noContextAnswers, long blockedRequests,
                            long failedRequests,
                            long inputTokens, long outputTokens, long totalTokens, double estimatedCost,
                            Breakdown inputBreakdown, TokenAccuracy tokenAccuracy, Averages averagesPerLlmCall,
                            Today today, List<UsageRecord> recent) {

    /**
     * Where the tokens went. system/context/history/question are always ESTIMATES (the application's own
     * 4-characters-per-token count of each prompt part); embeddingTokens is the sum of reported + estimated
     * (see {@link TokenAccuracy}).
     */
    public record Breakdown(long systemTokens, long contextTokens, long historyTokens, long questionTokens,
                            long embeddingTokens) {}

    /** How many of the numbers are real (reported by the model server) and how many are fallbacks. */
    public record TokenAccuracy(long chatCallsReported, long chatCallsEstimated,
                                long embeddingTokensReported, long embeddingTokensEstimated) {}

    public record Averages(double inputTokens, double outputTokens, double totalTokens, double estimatedCost) {}

    /** tokens = all AI tokens today (chat input + output + embeddings). */
    public record Today(long tokens, double estimatedCost, long requests, long blockedRequests) {}
}
