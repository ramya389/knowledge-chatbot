package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/** A fully built prompt plus the (estimated) token cost of each part. */
public record Prompt(String question, List<ContextBlock> blocks, History history,
                     int systemTokens, int contextTokens, int historyTokens, int questionTokens,
                     boolean historyTrimmed, boolean contextTrimmed) {

    public int inputTokens() { return systemTokens + contextTokens + historyTokens + questionTokens; }

    public String contextText() {
        return blocks.stream().map(ContextBlock::render).collect(Collectors.joining("\n\n"));
    }

    public String userMessage() {
        String ctx = blocks.isEmpty() ? "" : Prompts.CONTEXT_PREFIX + contextText() + "\n\n";
        return ctx + Prompts.QUESTION_PREFIX + question;
    }

    public List<LlmMessage> toMessages() {
        List<LlmMessage> out = new ArrayList<>();
        out.add(new LlmMessage("system", Prompts.SYSTEM));
        if (history.summary() != null && !history.summary().isBlank()) {
            out.add(new LlmMessage("system", Prompts.SUMMARY_PREFIX + history.summary()));
        }
        for (Message m : history.messages()) out.add(new LlmMessage(m.role(), m.content()));
        out.add(new LlmMessage("user", userMessage()));
        return out;
    }
}
