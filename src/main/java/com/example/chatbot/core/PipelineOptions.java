package com.example.chatbot.core;

/**
 * The knobs that differ between the BASELINE and OPTIMIZED pipelines.
 * Everything else (documents, questions, scoring, model) stays identical so the experiment is fair.
 */
public record PipelineOptions(
        String name,
        int topK,
        boolean dedupAndMerge,
        boolean relativeCutoff,
        boolean enforceContextBudget,
        boolean windowedHistory,
        int maxInputTokens,
        int maxOutputTokens,
        int maxContextTokens,
        int maxHistoryTokens) {

    public static PipelineOptions optimized(AiSettings s) {
        return new PipelineOptions("optimized", s.getMaxContextChunks(), true, true, true, true,
                s.getMaxInputTokens(), s.getMaxOutputTokens(), s.getMaxContextTokens(), s.getMaxHistoryTokens());
    }

    /** Big top-K, no de-duplication, whole conversation re-sent every time, no token limits. */
    public static PipelineOptions baseline(AiSettings s) {
        return new PipelineOptions("baseline", s.getBaseline().getTopK(), false, false, false, false,
                Integer.MAX_VALUE, s.getBaseline().getMaxOutputTokens(), Integer.MAX_VALUE, Integer.MAX_VALUE);
    }

    public static PipelineOptions from(AiSettings s) {
        return s.isOptimizationEnabled() ? optimized(s) : baseline(s);
    }
}
