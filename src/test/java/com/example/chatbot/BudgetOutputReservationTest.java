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

/**
 * Strict daily budget: the MAXIMUM answer length is reserved before the model is called, and the reservation is replaced by the
 * real usage afterwards, so even worst-case answers can never push a user over the daily limit.
 */
class BudgetOutputReservationTest {
    private static final String Q = "How many sick leave days are provided?";
    private static final String USER = "tester";
    private final TestSupport.MutableClock clock = new TestSupport.MutableClock();

    private AiSettings settings(long maxTokens, int maxOutput) {
        AiSettings s = new AiSettings();
        s.getBudget().setMaxDailyTokensPerUser(maxTokens);
        s.getBudget().setMaxDailyCostPerUser(0);
        s.setMaxOutputTokens(maxOutput);
        return s;
    }

    private ChatbotFactory.Built build(AiSettings s, LlmClient llm) {
        return TestSupport.build(s, PipelineOptions.optimized(s), llm, new TestSupport.CountingEmbeddings(s), clock);
    }

    private static LlmClient offlineLlm(AiSettings s) {
        return new LocalExtractiveLlmClient(new CharTokenCounter(), s.getRetrieval().getExtraStopWords());
    }

    private static BudgetGuard guard(long maxTokens, double maxCost, AiSettings.Pricing pricing) {
        AiSettings.Budget b = new AiSettings.Budget();
        b.setMaxDailyTokensPerUser(maxTokens);
        b.setMaxDailyCostPerUser(maxCost);
        CostCalculator cost = new CostCalculator(pricing);
        return new BudgetGuard(b, cost, new UsageTracker(new TestSupport.MutableClock(), ZoneOffset.UTC));
    }

    @Test
    void theMaximumAnswerLengthIsReservedBeforeTheModelIsCalled() {
        // the prompt is about 190 tokens; with a 500-token maximum answer the request needs ~700 > 600
        AiSettings tooBig = settings(600, 500);
        TestSupport.SpyLlm llm = new TestSupport.SpyLlm(offlineLlm(tooBig));
        ChatResult blocked = build(tooBig, llm).service().chat(USER, null, Q);
        assertTrue(blocked.blocked());
        assertEquals("DAILY_TOKEN_BUDGET_REACHED", blocked.blockReason());
        assertTrue(blocked.answer().contains("maximum answer length"), blocked.answer());
        assertEquals(0, llm.calls.get(), "the model must not be called when its worst case does not fit");

        AiSettings fits = settings(600, 100);                // same budget, shorter maximum answer: needs ~300
        TestSupport.SpyLlm llm2 = new TestSupport.SpyLlm(offlineLlm(fits));
        assertFalse(build(fits, llm2).service().chat(USER, null, Q).blocked());
        assertEquals(1, llm2.calls.get());
    }

    @Test
    void theReservationIsReplacedByTheRealUsageAfterwards() {
        AiSettings s = settings(10_000, 300);
        ChatbotFactory.Built b = build(s, offlineLlm(s));
        ChatResult r = b.service().chat(USER, null, Q);
        assertFalse(r.blocked());
        long real = (long) r.usage().inputTokens() + r.usage().outputTokens() + r.usage().embeddingTokens();
        assertEquals(real, b.service().usage(USER).today().tokens(), "recorded usage is the real usage, not the reserved maximum");
        // nothing stays reserved: exactly (max - real) more tokens fit, one more does not
        assertTrue(b.budget().check(USER, (int) (10_000 - real), 0).allowed());
        assertFalse(b.budget().check(USER, (int) (10_000 - real) + 1, 0).allowed());
    }

    @Test
    void worstCaseAnswersNeverPushTheDayOverBudget() {
        AiSettings s = settings(2_000, 300);
        LlmClient alwaysMaxLength = (prompt, max) -> new LlmResponse("long answer", prompt.inputTokens(), max);   // uses the whole allowance
        ChatbotFactory.Built b = build(s, alwaysMaxLength);
        int answered = 0;
        for (int i = 0; i < 12; i++) {
            ChatResult r = b.service().chat(USER, null, Q);
            if (!r.blocked()) answered++;
            assertTrue(b.service().usage(USER).today().tokens() <= 2_000,
                    "request " + (i + 1) + ": spent " + b.service().usage(USER).today().tokens());
        }
        assertTrue(answered >= 1 && answered < 12, "some requests fit, later ones are refused (answered " + answered + ")");
    }

    @Test
    void concurrentRequestsEachReserveTheirOutputToo() throws Exception {
        BudgetGuard g = guard(1_000, 0, new AiSettings.Pricing());
        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger allowed = new AtomicInteger();
        for (int i = 0; i < threads; i++) {
            pool.submit(() -> {
                try {
                    start.await();
                    if (g.reserve("same-user", 100, 200, 0).allowed()) allowed.incrementAndGet();   // 300 each, never released
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        start.countDown();
        pool.shutdown();
        assertTrue(pool.awaitTermination(10, TimeUnit.SECONDS));
        assertEquals(3, allowed.get(), "1000 tokens fit exactly three requests of 100 input + 200 output");
    }

    @Test
    void theCostOfTheMaximumAnswerIsReservedToo() {
        AiSettings.Pricing p = new AiSettings.Pricing();
        p.setOutputCostPer1kTokens(1.0);                      // only output tokens cost money in this test
        BudgetGuard g = guard(0, 0.2, p);
        BudgetGuard.Reservation tooExpensive = g.reserve("u", 100, 500, 0);   // worst case 0.5 > 0.2
        assertFalse(tooExpensive.allowed());
        assertEquals("DAILY_COST_BUDGET_REACHED", tooExpensive.decision().reason());
        assertTrue(g.reserve("u", 100, 100, 0).allowed());                    // worst case 0.1 <= 0.2
    }

    @Test
    void aFailedModelCallGivesTheWholeReservationBack() {
        AiSettings s = settings(10_000, 300);
        LlmClient broken = (prompt, max) -> { throw new LlmException("chat server down"); };
        ChatbotFactory.Built b = build(s, broken);
        assertThrows(LlmException.class, () -> b.service().chat(USER, null, Q));
        long spent = b.service().usage(USER).today().tokens();                 // only the embedding that really happened
        assertTrue(spent > 0 && spent < 50, "spent " + spent);
        assertTrue(b.budget().check(USER, (int) (10_000 - spent), 0).allowed());
        assertFalse(b.budget().check(USER, (int) (10_000 - spent) + 1, 0).allowed());
    }

    @Test
    void reservationAndSettleReconcileExactly() {
        BudgetGuard g = guard(900, 0, new AiSettings.Pricing());
        BudgetGuard.Reservation r = g.reserve("u", 100, 400, 0);               // 500 reserved
        assertFalse(g.reserve("u", 100, 400, 0).allowed(), "another 500 would make 1000 > 900 while the first call is running");
        g.settle("u", () -> { }, r);                                           // the first call used nothing
        assertTrue(g.check("u", 900, 0).allowed(), "the reserved maximum is fully returned");
        assertTrue(g.reserve("u", 100, 400, 0).allowed());
    }
}
