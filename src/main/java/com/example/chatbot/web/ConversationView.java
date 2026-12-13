package com.example.chatbot.web;

import com.example.chatbot.core.Conversation;

import java.util.List;

public record ConversationView(String conversationId, String summaryOfOlderMessages, int messagesInPrompt,
                               List<Msg> messages) {
    public record Msg(String role, String content) {}

    public static ConversationView of(Conversation c) {
        return new ConversationView(c.id(), c.summary(), c.windowMessages().size(),
                c.messages().stream().map(m -> new Msg(m.role(), m.content())).toList());
    }
}
