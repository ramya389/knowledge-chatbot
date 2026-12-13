package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.*;

/** Daily totals are kept as aggregates, so they stay exact however many requests happen; only the display list is capped. */
class UsageTrackerTest {
    private final TestSupport.MutableClock clock = new TestSupport.MutableClock();
    private final UsageTracker tracker = new UsageTracker(clock, ZoneOffset.UTC);

    private UsageRecord rec(String user, String status, int in, int out, int emb) {
        return new UsageRecord(clock.instant(), user, "c", status, in, out, 0, 0, 0, 0, emb, 0.001, 1, 1, false, false);
    }

    @Test
    void dailyTotalsStayExactAfterMoreRequestsThanTheDisplayListKeeps() {
        for (int i = 0; i < 5_000; i++) tracker.record(rec("u", "ANSWERED", 8, 2, 0));       // 10 tokens each
        assertEquals(50_000L, tracker.today("u").tokens());
        assertEquals(5_000L, tracker.today("u").requests());
        UsageSnapshot s = tracker.snapshot("u");
        assertEquals(5_000L, s.requests());
        assertEquals(40_000L, s.inputTokens());
        assertEquals(10_000L, s.outputTokens());
        assertEquals(20, s.recent().size(), "only the 20 newest requests are kept for display");
    }

    @Test
    void theDailyBudgetStillBlocksAfterThousandsOfRequests() {
        for (int i = 0; i < 4_000; i++) tracker.record(rec("u", "ANSWERED", 8, 2, 0));       // 40,000 tokens today
        AiSettings.Budget b = new AiSettings.Budget();
        b.setMaxDailyTokensPerUser(35_000);
        b.setMaxDailyCostPerUser(0);
        BudgetGuard guard = new BudgetGuard(b, new CostCalculator(new AiSettings.Pricing()), tracker);
        BudgetDecision d = guard.check("u");
        assertFalse(d.allowed(), "old usage must not disappear from the budget calculation");
        assertEquals("DAILY_TOKEN_BUDGET_REACHED", d.reason());
    }

    @Test
    void recentListIsNewestFirstAndCapped() {
        for (int i = 1; i <= 30; i++) tracker.record(rec("u", "ANSWERED", i, 0, 0));
        var recent = tracker.snapshot("u").recent();
        assertEquals(20, recent.size());
        assertEquals(30, recent.get(0).inputTokens());
        assertEquals(11, recent.get(19).inputTokens());
    }

    @Test
    void onlyTodayCountsTowardsTodayAndAnotherDayStartsFromZero() {
        tracker.record(rec("u", "ANSWERED", 100, 50, 10));                // today (day 1)
        clock.advanceSeconds(24 * 3600);
        assertEquals(0L, tracker.today("u").tokens(), "a new day starts at zero");
        tracker.record(rec("u", "ANSWERED", 5, 5, 0));                    // day 2
        assertEquals(10L, tracker.today("u").tokens());
        assertEquals(2L, tracker.snapshot("u").requests(), "lifetime totals keep both days");
        assertEquals(170L, tracker.snapshot("u").inputTokens() + tracker.snapshot("u").outputTokens()
                + tracker.snapshot("u").inputBreakdown().embeddingTokens());
    }

    @Test
    void veryOldDaysAreForgottenWithoutTouchingTodaysTotal() {
        tracker.record(rec("u", "ANSWERED", 100, 0, 0));
        clock.advanceSeconds(30L * 24 * 3600);                            // a month later
        tracker.record(rec("u", "ANSWERED", 7, 0, 0));
        assertEquals(7L, tracker.today("u").tokens());
        assertEquals(107L, tracker.snapshot("u").inputTokens(), "lifetime totals are not pruned");
    }

    @Test
    void usersAreIndependent() {
        tracker.record(rec("alice", "ANSWERED", 100, 0, 0));
        assertEquals(0L, tracker.today("bob").tokens());
        assertEquals(0L, tracker.snapshot("bob").requests());
    }

    @Test
    void everyStatusIsCountedExactlyEvenPastTheDisplayLimit() {
        for (int i = 0; i < 30; i++) {
            tracker.record(rec("u", "ANSWERED", 10, 1, 2));
            tracker.record(rec("u", "NO_CONTEXT", 0, 0, 3));
            tracker.record(rec("u", "BLOCKED_BUDGET", 0, 0, 0));
            tracker.record(rec("u", "FAILED", 0, 0, 4));
        }
        UsageSnapshot s = tracker.snapshot("u");
        assertEquals(120L, s.requests());
        assertEquals(30L, s.llmCalls());
        assertEquals(30L, s.noContextAnswers());
        assertEquals(30L, s.blockedRequests());
        assertEquals(30L, s.failedRequests());
        assertEquals(30L * (2 + 3 + 4), s.inputBreakdown().embeddingTokens());
        assertEquals(30L * 11 + 30L * 9, tracker.today("u").tokens());
        assertEquals(30L, tracker.today("u").blockedRequests());
    }
}
