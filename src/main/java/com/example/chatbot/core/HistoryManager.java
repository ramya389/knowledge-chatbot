package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Conversation memory strategy (see README "Design decisions"):
 *  1. recent window  - the last N exchanges are kept verbatim,
 *  2. rolling summary - older exchanges are squeezed into a capped summary,
 *  3. hard budget     - whatever is left is trimmed (oldest first) to maxHistoryTokens.
 */
public class HistoryManager {
    public static final int MESSAGE_OVERHEAD = 4;

    private final TokenCounter counter;
    private final Summarizer summarizer;
    private final int windowExchanges;

    public HistoryManager(TokenCounter counter, Summarizer summarizer, int windowExchanges) {
        this.counter = counter;
        this.summarizer = summarizer;
        this.windowExchanges = Math.max(1, windowExchanges);
    }

    /** Call after each exchange: folds exchanges that fell out of the window into the summary. */
    public void compact(Conversation c) {
        int windowMessages = windowExchanges * 2;
        while (c.messages().size() - c.summarizedCount() > windowMessages) {
            int from = c.summarizedCount();
            List<Message> moved = new ArrayList<>(c.messages().subList(from, Math.min(from + 2, c.messages().size())));
            c.setSummary(summarizer.summarize(c.summary(), moved));
            c.setSummarizedCount(from + moved.size());
        }
    }

    public History select(Conversation c, PipelineOptions options) {
        if (!options.windowedHistory()) {
            // baseline: the whole conversation, every time
            List<Message> all = List.copyOf(c.messages());
            return new History("", all, tokensOf("", all));
        }
        String summary = c.summary();
        List<Message> msgs = new ArrayList<>(c.windowMessages());
        int budget = options.maxHistoryTokens();
        while (tokensOf(summary, msgs) > budget && msgs.size() >= 2) {
            msgs.remove(0);
            msgs.remove(0);
        }
        while (tokensOf(summary, msgs) > budget && !msgs.isEmpty()) msgs.remove(0);
        if (tokensOf(summary, msgs) > budget) {
            int chars = Math.max(0, (budget - MESSAGE_OVERHEAD) * 4);
            summary = summary.length() > chars ? summary.substring(summary.length() - chars) : summary;
        }
        return new History(summary, List.copyOf(msgs), tokensOf(summary, msgs));
    }

    public int tokensOf(String summary, List<Message> msgs) {
        int t = 0;
        if (summary != null && !summary.isBlank()) t += counter.count(Prompts.SUMMARY_PREFIX + summary) + MESSAGE_OVERHEAD;
        for (Message m : msgs) t += m.tokens() + MESSAGE_OVERHEAD;
        return t;
    }
}
