package com.example.chatbot.core;

import java.util.*;

/**
 * Offline stand-in for an LLM: answers by quoting the context line that best matches the question, and says
 * "not found" when nothing in the context matches. It never uses outside knowledge, which makes it a safe default
 * and a deterministic model for tests and for the token experiment. Token counts are estimates.
 */
public class LocalExtractiveLlmClient implements LlmClient {
    private final TokenCounter counter;
    private final Set<String> extraStopWords;

    public LocalExtractiveLlmClient(TokenCounter counter, Collection<String> extraStopWords) {
        this.counter = counter;
        this.extraStopWords = new HashSet<>(extraStopWords);
    }

    @Override
    public LlmResponse complete(Prompt prompt, int maxOutputTokens) {
        String answer = answer(prompt);
        int maxChars = Math.max(1, maxOutputTokens * 4);
        if (answer.length() > maxChars) answer = answer.substring(0, maxChars);
        return new LlmResponse(answer, prompt.inputTokens(), counter.count(answer), false);   // estimates
    }

    private String answer(Prompt prompt) {
        Set<String> q = new HashSet<>(TextUtil.terms(prompt.question(), extraStopWords));
        String best = null;
        int bestHits = 0;
        for (ContextBlock b : prompt.blocks()) {
            for (String line : b.text().split("\n")) {
                Set<String> lineTerms = new HashSet<>(TextUtil.terms(line, extraStopWords));
                int hits = 0;
                for (String t : q) if (lineTerms.contains(t)) hits++;
                if (hits > bestHits) { bestHits = hits; best = line; }
            }
        }
        if (best == null || bestHits == 0) return Prompts.NOT_FOUND;
        int colon = best.indexOf(": ");
        return colon > 0 && colon < 40 ? best.substring(colon + 2) : best;
    }
}
