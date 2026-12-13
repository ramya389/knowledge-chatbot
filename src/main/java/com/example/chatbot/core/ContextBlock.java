package com.example.chatbot.core;

/** Text from one source file that will be placed in the prompt. */
public record ContextBlock(String source, String text, double score, int tokens) {
    public String render() { return "[" + source + "]\n" + text; }
}
