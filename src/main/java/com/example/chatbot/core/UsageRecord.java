package com.example.chatbot.core;

import java.time.Instant;

/**
 * One chat request as seen by the usage tracker.
 * status: ANSWERED | NO_CONTEXT | BLOCKED_BUDGET | FAILED (the model call failed after the question was embedded).
 * The *Estimated flags say whether the numbers are application estimates (true) or reported by the model server (false).
 */
public record UsageRecord(Instant time, String userId, String conversationId, String status,
                          int inputTokens, int outputTokens,
                          int systemTokens, int contextTokens, int historyTokens, int questionTokens,
                          int embeddingTokens, double cost, int chunksRetrieved, int contextBlocks,
                          boolean chatTokensEstimated, boolean embeddingTokensEstimated) {

    /** Chat-model tokens (what the answer cost). */
    public int totalTokens() { return inputTokens + outputTokens; }

    /** Everything that counts against the daily budget: chat input + chat output + embedding tokens. */
    public int billableTokens() { return inputTokens + outputTokens + embeddingTokens; }
}
