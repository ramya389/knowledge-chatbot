package com.example.chatbot.core;

/**
 * Model answer plus token usage. {@code reported} = the numbers came from the model server; false = they are
 * estimates made by this application (offline model, or a server that did not send usage).
 */
public record LlmResponse(String text, int inputTokens, int outputTokens, boolean reported) {
    /** Convenience: numbers supplied by the caller as real (reported) usage. */
    public LlmResponse(String text, int inputTokens, int outputTokens) {
        this(text, inputTokens, outputTokens, true);
    }
}
