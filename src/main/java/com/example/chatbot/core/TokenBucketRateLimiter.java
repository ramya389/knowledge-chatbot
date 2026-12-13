package com.example.chatbot.core;

import java.time.Clock;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token-bucket limiter per key (user id or IP): the bucket holds `perMinute` tokens, refilled continuously.
 * Same algorithm Bucket4j uses; written out here so it is easy to read and to unit test with a fake clock.
 */
public class TokenBucketRateLimiter {
    private static final class Bucket {
        double tokens;
        long lastRefillMillis;
    }

    private final int perMinute;
    private final Clock clock;
    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    public TokenBucketRateLimiter(int perMinute, Clock clock) {
        if (perMinute < 1) throw new IllegalArgumentException("requests-per-minute must be >= 1");
        this.perMinute = perMinute;
        this.clock = clock;
    }

    public record Result(boolean allowed, long retryAfterSeconds) {}

    public Result tryAcquire(String key) {
        long now = clock.millis();
        Bucket b = buckets.computeIfAbsent(key, k -> {
            Bucket nb = new Bucket();
            nb.tokens = perMinute;
            nb.lastRefillMillis = now;
            return nb;
        });
        synchronized (b) {
            double refill = (now - b.lastRefillMillis) * (perMinute / 60_000.0);
            b.tokens = Math.min(perMinute, b.tokens + refill);
            b.lastRefillMillis = now;
            if (b.tokens >= 1) {
                b.tokens -= 1;
                return new Result(true, 0);
            }
            double missing = 1 - b.tokens;
            long wait = (long) Math.ceil(missing / (perMinute / 60.0));
            return new Result(false, Math.max(1, wait));
        }
    }
}
