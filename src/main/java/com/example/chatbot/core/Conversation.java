package com.example.chatbot.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * A conversation. The full transcript is kept for display (capped), while prompts only use the recent window
 * plus a rolling summary of everything before it. Not thread-safe: ChatService locks per conversation.
 */
public class Conversation {
    static final int MAX_STORED_MESSAGES = 200;

    private final String id;
    private final String ownerId;
    private final Instant createdAt = Instant.now();
    private final List<Message> messages = new ArrayList<>();
    /** Messages before this index have been folded into {@link #summary}. */
    private int summarizedCount = 0;
    private String summary = "";

    public Conversation(String id, String ownerId) {
        this.id = id;
        this.ownerId = ownerId;
    }

    public String id() { return id; }
    public String ownerId() { return ownerId; }
    public Instant createdAt() { return createdAt; }
    public List<Message> messages() { return messages; }
    public int summarizedCount() { return summarizedCount; }
    public void setSummarizedCount(int n) { this.summarizedCount = n; }
    public String summary() { return summary; }
    public void setSummary(String s) { this.summary = s == null ? "" : s; }

    public void append(Message m) {
        messages.add(m);
        while (messages.size() > MAX_STORED_MESSAGES) {
            messages.remove(0);
            if (summarizedCount > 0) summarizedCount--;
        }
    }

    /** Messages not yet folded into the summary (the "recent window"). */
    public List<Message> windowMessages() {
        return messages.subList(Math.min(summarizedCount, messages.size()), messages.size());
    }

    public String lastUserMessage() {
        for (int i = messages.size() - 1; i >= 0; i--) {
            if ("user".equals(messages.get(i).role())) return messages.get(i).content();
        }
        return null;
    }
}
