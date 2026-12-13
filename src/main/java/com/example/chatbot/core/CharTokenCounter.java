package com.example.chatbot.core;

/** Rule of thumb for English text: about 4 characters per token. Deterministic and dependency free. */
public class CharTokenCounter implements TokenCounter {
    @Override
    public int count(String text) {
        if (text == null || text.isEmpty()) return 0;
        return (int) Math.ceil(text.length() / 4.0);
    }
}
