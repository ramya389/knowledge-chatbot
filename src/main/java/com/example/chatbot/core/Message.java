package com.example.chatbot.core;

/** One chat message. role is "user" or "assistant". */
public record Message(String role, String content, int tokens) {}
