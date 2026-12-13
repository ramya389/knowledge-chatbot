package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Cost + daily budget tests. */
class CostBudgetTest {
    @Test
    void costIsComputedFromConfiguredPrices() {
        AiSettings.Pricing p = new AiSettings.Pricing();
        p.setInputCostPer1kTokens(0.5);
        p.setOutputCostPer1kTokens(1.5);
        CostCalculator c = new CostCalculator(p);
        assertEquals(0.5 * 2 + 1.5 * 0.5, c.cost(2000, 500), 1e-9);
        assertEquals(0.0, new CostCalculator(new AiSettings.Pricing()).cost(1000, 1000), 1e-9);
    }

    @Test
    void tokenBudgetStopsTheLlmCallAndRecordsTheBlockedRequest() {
        AiSettings s = new AiSettings();
        s.getBudget().setMaxDailyTokensPerUser(400);
        s.setMaxOutputTokens(40);                        // the maximum answer length is reserved up front, so keep it small here
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();

        ChatResult first = chat.chat("alice", null, "How many annual leave days are provided each year?");
        assertFalse(first.blocked());
        ChatResult second = chat.chat("alice", null, "How many sick leave days are provided?");
        ChatResult third = chat.chat("alice", null, "What are the WFH core hours?");

        assertTrue(second.blocked() || third.blocked(), "budget of 400 tokens must be hit within three requests");
        ChatResult blocked = second.blocked() ? second : third;
        assertEquals("DAILY_TOKEN_BUDGET_REACHED", blocked.blockReason());
        assertTrue(blocked.answer().contains("daily AI budget has been reached"));
        assertEquals(0, blocked.usage().totalTokens());
        assertTrue(llm.calls.get() < 3, "blocked requests must not reach the LLM");

        UsageSnapshot u = chat.usage("alice");
        assertTrue(u.blockedRequests() >= 1, "blocked request must be recorded");
        // another user is unaffected
        assertFalse(chat.chat("bob", null, "How many annual leave days are provided each year?").blocked());
    }

    @Test
    void costBudgetStopsTheLlmCall() {
        AiSettings s = new AiSettings();
        s.getPricing().setInputCostPer1kTokens(1.0);
        s.getPricing().setOutputCostPer1kTokens(1.0);
        s.getBudget().setMaxDailyCostPerUser(0.30);     // ~300 tokens at 1.0 per 1k
        s.getBudget().setMaxDailyTokensPerUser(0);      // token budget off, only cost budget active
        s.setMaxOutputTokens(50);
        ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();
        boolean sawBlock = false;
        for (int i = 0; i < 5 && !sawBlock; i++) {
            ChatResult r = chat.chat("carol", null, "How many annual leave days are provided each year?");
            if (r.blocked()) {
                sawBlock = true;
                assertEquals("DAILY_COST_BUDGET_REACHED", r.blockReason());
            }
        }
        assertTrue(sawBlock);
    }

    @Test
    void budgetResetsOnTheNextDay() {
        AiSettings s = new AiSettings();
        s.getBudget().setMaxDailyTokensPerUser(300);
        s.setMaxOutputTokens(40);
        TestSupport.MutableClock clock = new TestSupport.MutableClock();
        ChatService chat = TestSupport.build(s, PipelineOptions.optimized(s), TestSupport.spy(s), clock).service();
        ChatResult r;
        int guard = 0;
        do { r = chat.chat("dave", null, "How many annual leave days are provided each year?"); } while (!r.blocked() && ++guard < 5);
        assertTrue(r.blocked());
        clock.advanceSeconds(24 * 3600);
        assertFalse(chat.chat("dave", null, "How many annual leave days are provided each year?").blocked());
    }

    @Test
    void usageTotalsAddUp() {
        AiSettings s = new AiSettings();
        s.getPricing().setInputCostPer1kTokens(2.0);
        s.getBudget().setMaxDailyCostPerUser(0);   // no cost cap, we only check the totals here
        ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();
        chat.chat("erin", null, "How many sick leave days are provided?");
        chat.chat("erin", null, "What is the CEO's salary?");
        UsageSnapshot u = chat.usage("erin");
        assertEquals(2L, u.requests());
        assertEquals(1L, u.llmCalls());
        assertEquals(1L, u.noContextAnswers());
        assertEquals(u.inputTokens() + u.outputTokens(), u.totalTokens());
        assertTrue(u.estimatedCost() > 0);
        assertEquals(u.inputTokens(), u.inputBreakdown().systemTokens() + u.inputBreakdown().contextTokens()
                + u.inputBreakdown().historyTokens() + u.inputBreakdown().questionTokens());
    }
}
