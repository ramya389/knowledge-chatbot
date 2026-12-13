package com.example.chatbot.core;

import java.util.List;

/** Folds old messages into a short summary. Plug in an LLM-based summarizer here if you want one. */
public interface Summarizer {
    String summarize(String previousSummary, List<Message> moved);
}
