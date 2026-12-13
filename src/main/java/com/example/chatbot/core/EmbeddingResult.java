package com.example.chatbot.core;

/**
 * One embedded text. {@code tokens} is only meaningful when {@code reported} is true, i.e. the embedding server
 * said how many tokens it used. When it did not, the caller must fall back to an estimate AND label it as one.
 */
public record EmbeddingResult(float[] vector, int tokens, boolean reported) {
    public static EmbeddingResult unreported(float[] vector) { return new EmbeddingResult(vector, 0, false); }
}
