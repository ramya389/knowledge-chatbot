package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Combines question + filtered context + controlled history and guarantees the result fits maxInputTokens.
 * When it does not fit, things are removed in this order (least valuable first):
 *  1. weakest context blocks, 2. oldest history, 3. text of the single remaining block, 4. the question itself.
 */
public class PromptBuilder {
    private static final int O = HistoryManager.MESSAGE_OVERHEAD;
    private final TokenCounter counter;
    private final HistoryManager historyManager;
    private final ContextSelector selector;

    public PromptBuilder(TokenCounter counter, HistoryManager historyManager, ContextSelector selector) {
        this.counter = counter;
        this.historyManager = historyManager;
        this.selector = selector;
    }

    public Prompt build(String question, List<ContextBlock> contextBlocks, History history, PipelineOptions opt) {
        int systemTokens = counter.count(Prompts.SYSTEM) + O;
        List<ContextBlock> blocks = new ArrayList<>(contextBlocks);
        List<Message> msgs = new ArrayList<>(history.messages());
        String summary = history.summary();
        boolean historyTrimmed = false, contextTrimmed = false;

        int limit = opt.maxInputTokens();
        // 4. The question must fit next to the system prompt, or it gets shortened.
        int questionCap = Math.max(10, limit - systemTokens - O - 5);
        if (limit != Integer.MAX_VALUE && counter.count(question) > questionCap) {
            question = question.substring(0, Math.min(question.length(), questionCap * 4));
        }

        while (total(systemTokens, blocks, msgs, summary, question) > limit) {
            if (blocks.size() > 1) {                       // 1. weakest context
                blocks.remove(blocks.size() - 1);
                contextTrimmed = true;
            } else if (!msgs.isEmpty()) {                  // 2. oldest history (an exchange at a time)
                msgs.remove(0);
                if (!msgs.isEmpty() && "assistant".equals(msgs.get(0).role())) msgs.remove(0);
                historyTrimmed = true;
            } else if (summary != null && !summary.isBlank()) {
                summary = "";
                historyTrimmed = true;
            } else if (blocks.size() == 1) {               // 3. shrink the last block
                int over = total(systemTokens, blocks, msgs, summary, question) - limit;
                ContextBlock b = blocks.get(0);
                blocks.set(0, selector.truncate(b, Math.max(1, b.tokens() - over)));
                contextTrimmed = true;
                break;
            } else {
                break;
            }
        }

        History finalHistory = new History(summary, List.copyOf(msgs), historyManager.tokensOf(summary, msgs));
        int contextTokens = blocks.isEmpty() ? 0 : selector.totalTokens(blocks) + counter.count(Prompts.CONTEXT_PREFIX);
        int questionTokens = counter.count(Prompts.QUESTION_PREFIX + question) + O;
        return new Prompt(question, List.copyOf(blocks), finalHistory, systemTokens, contextTokens,
                finalHistory.tokens(), questionTokens, historyTrimmed, contextTrimmed);
    }

    private int total(int systemTokens, List<ContextBlock> blocks, List<Message> msgs, String summary, String question) {
        int ctx = blocks.isEmpty() ? 0 : selector.totalTokens(blocks) + counter.count(Prompts.CONTEXT_PREFIX);
        return systemTokens + ctx + historyManager.tokensOf(summary, msgs)
                + counter.count(Prompts.QUESTION_PREFIX + question) + O;
    }
}
