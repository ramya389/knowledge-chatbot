package com.example.chatbot.core;

/** Token estimation. Swap in a real tokenizer (e.g. jtokkit) by implementing this interface. */
public interface TokenCounter {
    int count(String text);
}
