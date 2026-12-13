package com.example.chatbot.core;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Per-user usage, kept in memory.
 *
 * Two separate things are stored, on purpose:
 *  - AGGREGATES (lifetime totals and one total per day). They are updated on every request and never trimmed while the
 *    day is current, so the daily budget and the totals in /api/usage stay exact no matter how many requests happen.
 *  - A small list of the most recent requests, only for display. It is capped (20 newest) and is never used for any
 *    budget calculation, so dropping old entries from it can not change what a user is allowed to spend.
 * Only whole old days are discarded (after {@value #KEEP_DAYS} days): the budget only ever needs today's total.
 */
public class UsageTracker {
    static final int RECENT_RECORDS = 20;
    static final int KEEP_DAYS = 7;

    /** Running totals; used for the lifetime total and for each day. */
    private static final class Totals {
        long requests, llmCalls, noContext, blocked, failed;
        long inputTokens, outputTokens, systemTokens, contextTokens, historyTokens, questionTokens, embeddingTokens;
        long chatReported, chatEstimated, embeddingReported, embeddingEstimated;
        double cost;

        void add(UsageRecord r) {
            requests++;
            switch (r.status()) {
                case "BLOCKED_BUDGET" -> blocked++;
                case "NO_CONTEXT" -> noContext++;
                case "FAILED" -> failed++;
                default -> {
                    llmCalls++;
                    if (r.chatTokensEstimated()) chatEstimated++; else chatReported++;
                }
            }
            inputTokens += r.inputTokens();
            outputTokens += r.outputTokens();
            systemTokens += r.systemTokens();
            contextTokens += r.contextTokens();
            historyTokens += r.historyTokens();
            questionTokens += r.questionTokens();
            embeddingTokens += r.embeddingTokens();
            if (r.embeddingTokensEstimated()) embeddingEstimated += r.embeddingTokens(); else embeddingReported += r.embeddingTokens();
            cost += r.cost();
        }

        /** Everything that counts against the daily budget. */
        long billableTokens() { return inputTokens + outputTokens + embeddingTokens; }
    }

    private static final class UserUsage {
        final Totals lifetime = new Totals();
        final TreeMap<LocalDate, Totals> days = new TreeMap<>();
        final ArrayDeque<UsageRecord> recent = new ArrayDeque<>();   // newest first, display only
    }

    private final Map<String, UserUsage> byUser = new ConcurrentHashMap<>();
    private final Clock clock;
    private final ZoneId zone;

    public UsageTracker(Clock clock, ZoneId zone) {
        this.clock = clock;
        this.zone = zone;
    }

    public void record(UsageRecord r) {
        UserUsage u = byUser.computeIfAbsent(r.userId(), k -> new UserUsage());
        LocalDate day = r.time().atZone(zone).toLocalDate();
        synchronized (u) {
            u.lifetime.add(r);
            u.days.computeIfAbsent(day, d -> new Totals()).add(r);
            u.days.headMap(day.minusDays(KEEP_DAYS)).clear();         // forget whole old days only
            u.recent.addFirst(r);
            while (u.recent.size() > RECENT_RECORDS) u.recent.removeLast();
        }
    }

    /**
     * What this user has already spent today. "Tokens" means ALL AI tokens (chat input + chat output + embedding),
     * because the daily budget exists to cap AI consumption, and embedding calls are billed too.
     */
    public UsageSnapshot.Today today(String userId) {
        UserUsage u = byUser.get(userId);
        if (u == null) return new UsageSnapshot.Today(0, 0, 0, 0);
        LocalDate today = LocalDate.now(clock.withZone(zone));
        synchronized (u) {
            Totals t = u.days.get(today);
            if (t == null) return new UsageSnapshot.Today(0, 0, 0, 0);
            return new UsageSnapshot.Today(t.billableTokens(), round6(t.cost), t.requests, t.blocked);
        }
    }

    public UsageSnapshot snapshot(String userId) {
        UserUsage u = byUser.get(userId);
        Totals t;
        List<UsageRecord> recent;
        if (u == null) {
            t = new Totals();
            recent = List.of();
        } else {
            synchronized (u) {
                t = copyOf(u.lifetime);
                recent = new ArrayList<>(u.recent);
            }
        }
        double n = Math.max(1, t.llmCalls);
        var averages = new UsageSnapshot.Averages(round1(t.inputTokens / n), round1(t.outputTokens / n),
                round1((t.inputTokens + t.outputTokens) / n), round6(t.cost / Math.max(1, t.llmCalls)));
        return new UsageSnapshot(t.requests, t.llmCalls, t.noContext, t.blocked, t.failed,
                t.inputTokens, t.outputTokens, t.inputTokens + t.outputTokens, round6(t.cost),
                new UsageSnapshot.Breakdown(t.systemTokens, t.contextTokens, t.historyTokens, t.questionTokens, t.embeddingTokens),
                new UsageSnapshot.TokenAccuracy(t.chatReported, t.chatEstimated, t.embeddingReported, t.embeddingEstimated),
                averages, today(userId), recent);
    }

    private static Totals copyOf(Totals s) {
        Totals c = new Totals();
        c.requests = s.requests; c.llmCalls = s.llmCalls; c.noContext = s.noContext; c.blocked = s.blocked; c.failed = s.failed;
        c.inputTokens = s.inputTokens; c.outputTokens = s.outputTokens; c.systemTokens = s.systemTokens;
        c.contextTokens = s.contextTokens; c.historyTokens = s.historyTokens; c.questionTokens = s.questionTokens;
        c.embeddingTokens = s.embeddingTokens; c.chatReported = s.chatReported; c.chatEstimated = s.chatEstimated;
        c.embeddingReported = s.embeddingReported; c.embeddingEstimated = s.embeddingEstimated; c.cost = s.cost;
        return c;
    }

    private static double round1(double v) { return Math.round(v * 10d) / 10d; }
    private static double round6(double v) { return Math.round(v * 1_000_000d) / 1_000_000d; }
}
