package com.example.chatbot.core;

import java.util.List;

/** The slice of conversation that will actually be sent to the model. */
public record History(String summary, List<Message> messages, int tokens) {
    public static final History EMPTY = new History("", List.of(), 0);
}
