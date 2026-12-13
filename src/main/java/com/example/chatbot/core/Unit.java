package com.example.chatbot.core;

/** The smallest piece of a document (one line / one sentence). Chunks are made of consecutive units. */
public record Unit(String key, String text) {}
