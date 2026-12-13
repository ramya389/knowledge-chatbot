package com.example.chatbot.web;

import com.example.chatbot.core.TokenBucketRateLimiter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Request-rate limit for every POST request. Answers HTTP 429 + Retry-After when the bucket is empty.
 * It deliberately keys on the HTTP method only, not on the URL: Spring also routes variants such as
 * "/api/chat;x=1" or "/api/%63hat" to the chat endpoint, so an exact-path check could be bypassed.
 * The only write endpoints are POST /api/chat and POST /api/conversations.
 */
public class RateLimitFilter extends OncePerRequestFilter {
    private final TokenBucketRateLimiter limiter;
    private final ClientIdentity identity;

    public RateLimitFilter(TokenBucketRateLimiter limiter, ClientIdentity identity) {
        this.limiter = limiter;
        this.identity = identity;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equalsIgnoreCase(request.getMethod());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        TokenBucketRateLimiter.Result r = limiter.tryAcquire(identity.resolve(request));
        if (r.allowed()) {
            chain.doFilter(request, response);
            return;
        }
        response.setStatus(429);
        response.setHeader("Retry-After", String.valueOf(r.retryAfterSeconds()));
        response.setContentType("application/json");
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"RATE_LIMITED\",\"message\":\"Too many requests. Please retry in "
                + r.retryAfterSeconds() + " seconds.\"}");
    }
}