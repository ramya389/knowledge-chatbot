package com.example.chatbot.core;

/** Bound from the "rate-limit" section of application.yml. */
public class RateLimitSettings {
    private int requestsPerMinute = 10;
    public int getRequestsPerMinute() { return requestsPerMinute; }
    public void setRequestsPerMinute(int v) { this.requestsPerMinute = v; }
}
