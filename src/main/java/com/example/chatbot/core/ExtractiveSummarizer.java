package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Free, deterministic summarizer: one short "Q ... / A ..." line per old exchange, oldest lines dropped first
 * when the summary exceeds its token cap. Chosen over an LLM summary because a summary call would itself
 * cost tokens - the opposite of what this project is trying to achieve.
 */
public class ExtractiveSummarizer implements Summarizer {
    private final TokenCounter counter;
    private final int maxTokens;

    public ExtractiveSummarizer(TokenCounter counter, int maxTokens) {
        this.counter = counter;
        this.maxTokens = maxTokens;
    }

    @Override
    public String summarize(String previousSummary, List<Message> moved) {
        List<String> lines = new ArrayList<>();
        if (previousSummary != null && !previousSummary.isBlank()) lines.addAll(List.of(previousSummary.split("\n")));
        String q = null;
        for (Message m : moved) {
            if ("user".equals(m.role())) {
                q = TextUtil.truncateWords(m.content(), 14);
            } else {
                String a = TextUtil.truncateWords(firstSentence(m.content()), 22);
                lines.add("- Q: " + (q == null ? "?" : q) + " A: " + a);
                q = null;
            }
        }
        while (lines.size() > 1 && counter.count(String.join("\n", lines)) > maxTokens) lines.remove(0);
        String joined = String.join("\n", lines);
        if (counter.count(joined) > maxTokens) joined = joined.substring(0, Math.max(0, maxTokens * 4));
        return joined;
    }

    private static String firstSentence(String s) {
        int i = s.indexOf(". ");
        return i > 0 ? s.substring(0, i + 1) : s;
    }
}
