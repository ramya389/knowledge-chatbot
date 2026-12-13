package com.example.chatbot.core;

import java.util.List;

/** Result of context filtering, including counters that explain where chunks were dropped. */
public record Selection(List<ContextBlock> blocks, int retrieved, int droppedLowScore,
                        int droppedDuplicates, int droppedByBudget) {}
