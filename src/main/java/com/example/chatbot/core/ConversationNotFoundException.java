package com.example.chatbot.core;

public class ConversationNotFoundException extends RuntimeException {
    public ConversationNotFoundException(String id) { super("Conversation not found: " + id); }
}
