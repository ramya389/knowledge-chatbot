package com.example.chatbot.web;

import jakarta.servlet.http.HttpServletRequest;

import java.util.regex.Pattern;

/**
 * Decides who "the user" is for rate limiting, budgets and conversation ownership.
 * Default: the client IP. The X-User-Id header is honoured only when app.trust-user-id-header=true, because
 * anyone can type any header value - with it enabled a client could dodge limits by rotating ids.
 * In production, replace this with the authenticated principal (Spring Security / JWT).
 */
public class ClientIdentity {
    private static final Pattern SAFE = Pattern.compile("^[A-Za-z0-9_.-]{1,64}$");
    private final boolean trustHeader;

    public ClientIdentity(boolean trustHeader) { this.trustHeader = trustHeader; }

    public String resolve(HttpServletRequest request) {
        if (trustHeader) {
            String h = request.getHeader("X-User-Id");
            if (h != null && SAFE.matcher(h).matches()) return "user:" + h;
        }
        return "ip:" + request.getRemoteAddr();
    }
}
