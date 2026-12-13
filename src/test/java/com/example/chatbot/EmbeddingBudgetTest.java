package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Daily budget vs embedding usage: embeddings are reserved BEFORE they are made, unsupported questions count,
 * failures leave no reservation behind, and nothing is counted twice.
 */
class EmbeddingBudgetTest {
    private static final String SUPPORTED = "How many sick leave days are provided?";
    private static final String UNSUPPORTED = "What is the CEO's salary?";
    private static final String USER = "tester";

    private final TestSupport.MutableClock clock = new TestSupport.MutableClock();

    private AiSettings settings(long maxTokens) {
        AiSettings s = new AiSettings();
        s.getBudget().setMaxDailyTokensPerUser(maxTokens);
        s.getBudget().setMaxDailyCostPerUser(0);
        return s;
    }

    private ChatbotFactory.Built build(AiSettings s, TestSupport.CountingEmbeddings emb, LlmClient llm) {
        return TestSupport.build(s, PipelineOptions.optimized(s), llm, emb, clock);
    }

    private static LlmClient offlineLlm(AiSettings s) {
        return new LocalExtractiveLlmClient(new CharTokenCounter(), s.getRetrieval().getExtraStopWords());
    }

    /** Proves "nothing reserved and nothing counted twice": exactly (max - used) more tokens fit, one more does not. */
    private void assertBudgetExactlyUsed(ChatbotFactory.Built b, long max, long used) {
        assertTrue(b.budget().check(USER, (int) (max - used), 0).allowed(), "remaining budget should be exactly max - used");
        assertFalse(b.budget().check(USER, (int) (max - used) + 1, 0).allowed(), "one token more must not fit");
    }

    // ---- 1. normal supported question
    @Test
    void supportedQuestionCountsChatAndEmbeddingTokensExactlyOnce() {
        AiSettings s = settings(10_000);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        ChatbotFactory.Built b = build(s, emb, offlineLlm(s));
        ChatResult r = b.service().chat(USER, null, SUPPORTED);
        assertFalse(r.blocked());
        UsageSnapshot u = b.service().usage(USER);
        long expected = (long) r.usage().inputTokens() + r.usage().outputTokens() + r.usage().embeddingTokens();
        assertTrue(r.usage().embeddingTokens() > 0);
        assertEquals(expected, u.today().tokens());
        assertBudgetExactlyUsed(b, 10_000, expected);

        b.service().chat(USER, null, SUPPORTED);                      // a second request adds up, still exactly once each
        UsageSnapshot u2 = b.service().usage(USER);
        assertEquals(u2.inputTokens() + u2.outputTokens() + u2.inputBreakdown().embeddingTokens(), u2.today().tokens());
    }

    // ---- 2. unsupported question
    @Test
    void unsupportedQuestionStillCountsItsEmbeddingTokens() {
        AiSettings s = settings(10_000);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        TestSupport.SpyLlm llm = new TestSupport.SpyLlm(offlineLlm(s));
        ChatbotFactory.Built b = build(s, emb, llm);
        ChatResult r = b.service().chat(USER, null, UNSUPPORTED);
        assertEquals(Prompts.NOT_FOUND, r.answer());
        assertEquals(0, llm.calls.get());
        assertEquals(1, emb.calls.get());
        UsageSnapshot u = b.service().usage(USER);
        assertEquals(1L, u.noContextAnswers());
        assertTrue(u.inputBreakdown().embeddingTokens() > 0);
        assertEquals(u.inputBreakdown().embeddingTokens(), u.today().tokens());
        assertBudgetExactlyUsed(b, 10_000, u.today().tokens());
    }

    // ---- 3. repeated unsupported questions
    @Test
    void repeatedUnsupportedQuestionsEventuallyHitTheBudgetBeforeEmbeddingAgain() {
        AiSettings s = settings(30);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        ChatbotFactory.Built b = build(s, emb, offlineLlm(s));
        int perQuestion = new CharTokenCounter().count(UNSUPPORTED);          // what one embedding is reserved/recorded as
        int fit = 30 / perQuestion;
        for (int i = 0; i < fit; i++) assertFalse(b.service().chat(USER, null, UNSUPPORTED).blocked(), "request " + (i + 1));
        assertEquals(fit, emb.calls.get());

        for (int i = 0; i < 3; i++) {
            ChatResult blocked = b.service().chat(USER, null, UNSUPPORTED);
            assertTrue(blocked.blocked());
            assertEquals("DAILY_TOKEN_BUDGET_REACHED", blocked.blockReason());
        }
        assertEquals(fit, emb.calls.get(), "blocked requests must not reach the embedding model");
        UsageSnapshot u = b.service().usage(USER);
        assertTrue(u.today().tokens() <= 30, "spent " + u.today().tokens());
        assertEquals(3L, u.blockedRequests());
    }

    // ---- 4. budget nearly exhausted
    @Test
    void nearlyExhaustedBudgetAllowsTheEmbeddingButBlocksTheChatCall() {
        AiSettings s = settings(150);                        // an embedding fits, a ~190-token prompt does not
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        TestSupport.SpyLlm llm = new TestSupport.SpyLlm(offlineLlm(s));
        ChatbotFactory.Built b = build(s, emb, llm);
        ChatResult r = b.service().chat(USER, null, SUPPORTED);
        assertTrue(r.blocked());
        assertEquals("DAILY_TOKEN_BUDGET_REACHED", r.blockReason());
        assertEquals(0, llm.calls.get());
        assertEquals(1, emb.calls.get());
        UsageSnapshot u = b.service().usage(USER);
        assertEquals(1L, u.blockedRequests());
        assertTrue(u.inputBreakdown().embeddingTokens() > 0, "the embedding that really happened is recorded");
        assertEquals(u.inputBreakdown().embeddingTokens(), u.today().tokens());
        assertBudgetExactlyUsed(b, 150, u.today().tokens());
    }

    // ---- 5. budget already exhausted
    @Test
    void exhaustedBudgetBlocksBeforeAnyEmbeddingOrChatCall() {
        AiSettings s = settings(500);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        TestSupport.SpyLlm llm = new TestSupport.SpyLlm(offlineLlm(s));
        ChatbotFactory.Built b = build(s, emb, llm);
        b.usage().record(new UsageRecord(clock.instant(), USER, "old", "ANSWERED", 300, 100, 0, 0, 0, 0, 100, 0, 1, 1, false, false));
        ChatResult r = b.service().chat(USER, null, SUPPORTED);
        assertTrue(r.blocked());
        assertEquals(0, emb.calls.get());
        assertEquals(0, llm.calls.get());
        assertEquals(500L, b.service().usage(USER).today().tokens(), "a blocked request adds nothing");
    }

    // ---- 6. failed embedding / failed LLM
    @Test
    void failedEmbeddingRecordsNothingAndLeavesNoReservation() {
        AiSettings s = settings(100);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        ChatbotFactory.Built b = build(s, emb, offlineLlm(s));
        emb.fail = true;
        assertThrows(LlmException.class, () -> b.service().chat(USER, null, SUPPORTED));
        assertEquals(0L, b.service().usage(USER).today().tokens());
        assertTrue(b.budget().check(USER, 0, 100).allowed(), "a leaked reservation would make this fail");
        emb.fail = false;
        assertFalse(b.service().chat(USER, null, UNSUPPORTED).blocked(), "service recovers after the embedding server comes back");
    }

    @Test
    void failedChatCallCountsTheEmbeddingThatWasSpentAndLeavesNoReservation() {
        AiSettings s = settings(10_000);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        LlmClient broken = (prompt, max) -> { throw new LlmException("chat server down"); };
        ChatbotFactory.Built b = build(s, emb, broken);
        assertThrows(LlmException.class, () -> b.service().chat(USER, null, SUPPORTED));
        UsageSnapshot u = b.service().usage(USER);
        assertEquals(1L, u.failedRequests());
        assertTrue(u.inputBreakdown().embeddingTokens() > 0);
        assertEquals(u.inputBreakdown().embeddingTokens(), u.today().tokens(), "only the embedding was spent");
        assertBudgetExactlyUsed(b, 10_000, u.today().tokens());
    }

    // ---- 7. no double counting even when settle() is hit twice
    @Test
    void settlingTwiceNeverCountsAReservationTwice() {
        AiSettings s = settings(1_000);
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        ChatbotFactory.Built b = build(s, emb, offlineLlm(s));
        BudgetGuard.Reservation r = b.budget().reserve(USER, 400, 0);
        assertTrue(r.allowed());
        b.budget().settle(USER, () -> { }, r);
        b.budget().settle(USER, () -> { }, r);
        r.release();
        assertTrue(b.budget().check(USER, 1_000, 0).allowed());
    }
}
