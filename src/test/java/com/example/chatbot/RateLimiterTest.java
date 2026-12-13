package com.example.chatbot;

import com.example.chatbot.core.TokenBucketRateLimiter;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RateLimiterTest {
    @Test
    void allowsTenThenRejectsTheEleventh() {
        TestSupport.MutableClock clock = new TestSupport.MutableClock();
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(10, clock);
        for (int i = 0; i < 10; i++) assertTrue(limiter.tryAcquire("1.2.3.4").allowed(), "request " + (i + 1));
        TokenBucketRateLimiter.Result r = limiter.tryAcquire("1.2.3.4");
        assertFalse(r.allowed());
        assertTrue(r.retryAfterSeconds() >= 1);
    }

    @Test
    void usersHaveSeparateBuckets() {
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(1, new TestSupport.MutableClock());
        assertTrue(limiter.tryAcquire("alice").allowed());
        assertFalse(limiter.tryAcquire("alice").allowed());
        assertTrue(limiter.tryAcquire("bob").allowed());
    }

    @Test
    void bucketRefillsOverTime() {
        TestSupport.MutableClock clock = new TestSupport.MutableClock();
        TokenBucketRateLimiter limiter = new TokenBucketRateLimiter(10, clock);
        for (int i = 0; i < 10; i++) limiter.tryAcquire("u");
        assertFalse(limiter.tryAcquire("u").allowed());
        clock.advanceSeconds(7);          // 10 per minute = one token every 6 seconds
        assertTrue(limiter.tryAcquire("u").allowed());
        assertFalse(limiter.tryAcquire("u").allowed());
    }
}