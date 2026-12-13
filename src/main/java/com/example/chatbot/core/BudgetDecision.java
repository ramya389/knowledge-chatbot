package com.example.chatbot.core;

public record BudgetDecision(boolean allowed, String reason, String message) {
    public static BudgetDecision ok() { return new BudgetDecision(true, null, null); }
}
