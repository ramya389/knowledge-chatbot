package com.example.chatbot.core;

/** Cost = tokens / 1000 * configured price. Prices come from configuration, never from code. */
public class CostCalculator {
    private final AiSettings.Pricing pricing;

    public CostCalculator(AiSettings.Pricing pricing) { this.pricing = pricing; }

    public double cost(int inputTokens, int outputTokens, int embeddingTokens) {
        double c = inputTokens / 1000.0 * pricing.getInputCostPer1kTokens()
                + outputTokens / 1000.0 * pricing.getOutputCostPer1kTokens()
                + embeddingTokens / 1000.0 * pricing.getEmbeddingCostPer1kTokens();
        return Math.round(c * 1_000_000d) / 1_000_000d;
    }

    public double cost(int inputTokens, int outputTokens) { return cost(inputTokens, outputTokens, 0); }
}
