package com.example.chatbot.core;

public interface LlmClient {
    LlmResponse complete(Prompt prompt, int maxOutputTokens);
}
