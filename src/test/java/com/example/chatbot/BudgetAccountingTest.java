package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** The daily budget counts ALL AI consumption (chat + embeddings), projects embedding cost, and is race-free. */
class BudgetAccountingTest {
    private final TestSupport.MutableClock clock = new TestSupport.MutableClock();

    private UsageRecord record(String user, int in, int out, int embedding, double cost) {
        return new UsageRecord(clock.instant(), user, "c1", "ANSWERED", in, out, 0, 0, 0, 0, embedding, cost, 1, 1, false, false);
    }

    private UsageTracker tracker() { return new UsageTracker(clock, ZoneOffset.UTC); }

    @Test
    void embeddingTokensCountTowardsTheDailyTokenBudget() {
        UsageTracker tracker = tracker();
        tracker.record(record("u", 0, 0, 500, 0));                 // only embedding usage
        assertEquals(500L, tracker.today("u").tokens());

        AiSettings.Budget b = new AiSettings.Budget();
        b.setMaxDailyTokensPerUser(400);
        b.setMaxDailyCostPerUser(0);
        BudgetGuard guard = new BudgetGuard(b, new CostCalculator(new AiSettings.Pricing()), tracker);
        BudgetDecision d = guard.check("u");
        assertFalse(d.allowed());
        assertEquals("DAILY_TOKEN_BUDGET_REACHED", d.reason());
    }

    @Test
    void projectedCostIncludesTheEmbeddingCost() {
        AiSettings.Pricing p = new AiSettings.Pricing();
        p.setEmbeddingCostPer1kTokens(0.001);                     // input/output are free in this test
        AiSettings.Budget b = new AiSettings.Budget();
        b.setMaxDailyTokensPerUser(0);
        b.setMaxDailyCostPerUser(0.001);
        BudgetGuard guard = new BudgetGuard(b, new CostCalculator(p), tracker());

        assertTrue(guard.check("u", 100, 500).allowed(), "0.0005 is within 0.001");
        BudgetDecision over = guard.check("u", 100, 2000);          // embedding alone costs 0.002
        assertFalse(over.allowed());
        assertEquals("DAILY_COST_BUDGET_REACHED", over.reason());
    }

    @Test
    void embeddingTokensOfAQuestionAreCountedInTheEndToEndBudget() {
        AiSettings s = new AiSettings();
        s.getBudget().setMaxDailyTokensPerUser(0);
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        chat.chat("erin", null, "How many sick leave days are provided?");
        UsageSnapshot u = chat.usage("erin");
        assertTrue(u.inputBreakdown().embeddingTokens() > 0);
        assertEquals(u.inputTokens() + u.outputTokens() + u.inputBreakdown().embeddingTokens(), u.today().tokens());
    }

    @Test
    void concurrentRequestsCannotOverspendTheBudget() throws Exception {
        AiSettings.Budget b = new AiSettings.Budget();
        b.setMaxDailyTokensPerUser(1000);
        b.setMaxDailyCostPerUser(0);
        BudgetGuard guard = new BudgetGuard(b, new CostCalculator(new AiSettings.Pricing()), tracker());

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    if (guard.reserve("same-user", 300, 0).allowed()) allowed.incrementAndGet();  // never released
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(3, allowed.get(), "1000 tokens fit exactly three 300-token requests");
    }

    @Test
    void releasedReservationFreesTheBudgetAgain() {
        AiSettings.Budget b = new AiSettings.Budget();
        b.setMaxDailyTokensPerUser(500);
        b.setMaxDailyCostPerUser(0);
        BudgetGuard guard = new BudgetGuard(b, new CostCalculator(new AiSettings.Pricing()), tracker());
        BudgetGuard.Reservation first = guard.reserve("u", 400, 0);
        assertTrue(first.allowed());
        assertFalse(guard.reserve("u", 400, 0).allowed(), "first request still in flight");
        first.release();
        first.release();                                            // releasing twice must not free more than once
        assertTrue(guard.reserve("u", 400, 0).allowed());
    }
}
