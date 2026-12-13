package com.example.chatbot.core;

import java.util.List;

public record ChatResult(String conversationId, String answer, List<String> sources, Usage usage,
                         boolean blocked, String blockReason) {

    /**
     * inputTokens/outputTokens/totalTokens: reported by the model server unless chatTokensEstimated is true.
     * system/context/history/question: always the application's own estimate of the prompt parts, so they live on
     * a different scale from inputTokens and do not have to add up to it exactly.
     * embeddingTokens: reported by the embedding server unless embeddingTokensEstimated is true.
     */
    public record Usage(int inputTokens, int outputTokens, int totalTokens, double estimatedCost,
                        int systemTokens, int contextTokens, int historyTokens, int questionTokens,
                        int embeddingTokens, boolean chatTokensEstimated, boolean embeddingTokensEstimated) {
        public static Usage none() { return new Usage(0, 0, 0, 0, 0, 0, 0, 0, 0, false, false); }

        /** Estimated size of the whole prompt = sum of its parts (same scale as system/context/history/question). */
        public int estimatedInputTokens() { return systemTokens + contextTokens + historyTokens + questionTokens; }
    }
}
