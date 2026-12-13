package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Reported (real) usage is used and labelled as such; missing usage falls back to a clearly labelled estimate. */
class EmbeddingUsageTest {
    private static final String Q = "How many sick leave days are provided?";
    private final TestSupport.MutableClock clock = new TestSupport.MutableClock();

    private ChatbotFactory.Built build(AiSettings s, TestSupport.CountingEmbeddings emb, LlmClient llm) {
        return TestSupport.build(s, PipelineOptions.optimized(s), llm, emb, clock);
    }

    @Test
    void reportedEmbeddingUsageIsRecordedAsReported() {
        AiSettings s = new AiSettings();
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);
        emb.reportedTokens = 42;
        ChatbotFactory.Built b = build(s, emb, TestSupport.spy(s));
        ChatResult r = b.service().chat("u", null, Q);
        assertEquals(42, r.usage().embeddingTokens());
        assertFalse(r.usage().embeddingTokensEstimated());
        UsageSnapshot u = b.service().usage("u");
        assertEquals(42L, u.tokenAccuracy().embeddingTokensReported());
        assertEquals(0L, u.tokenAccuracy().embeddingTokensEstimated());
        assertEquals(u.inputTokens() + u.outputTokens() + 42, u.today().tokens());
    }

    @Test
    void missingEmbeddingUsageFallsBackToALabelledEstimate() {
        AiSettings s = new AiSettings();
        TestSupport.CountingEmbeddings emb = new TestSupport.CountingEmbeddings(s);   // reportedTokens = -1: server sent no usage
        ChatbotFactory.Built b = build(s, emb, TestSupport.spy(s));
        ChatResult r = b.service().chat("u", null, Q);
        int estimate = new CharTokenCounter().count(Q);
        assertEquals(estimate, r.usage().embeddingTokens());
        assertTrue(r.usage().embeddingTokensEstimated());
        UsageSnapshot u = b.service().usage("u");
        assertEquals(0L, u.tokenAccuracy().embeddingTokensReported());
        assertEquals((long) estimate, u.tokenAccuracy().embeddingTokensEstimated());
    }

    @Test
    void reportedChatUsageIsKeptAndEstimatedChatUsageIsLabelled() {
        AiSettings s = new AiSettings();
        LlmClient reporting = (prompt, max) -> new LlmResponse("Eligible employees receive 12 working days of sick leave.", 777, 11);   // reported
        ChatResult real = build(s, new TestSupport.CountingEmbeddings(s), reporting).service().chat("u", null, Q);
        assertEquals(777, real.usage().inputTokens());
        assertEquals(11, real.usage().outputTokens());
        assertFalse(real.usage().chatTokensEstimated());

        LlmClient silent = (prompt, max) -> new LlmResponse("Twelve days.", 0, 0, false);                   // server sent no usage
        ChatbotFactory.Built b = build(s, new TestSupport.CountingEmbeddings(s), silent);
        ChatResult est = b.service().chat("u", null, Q);
        assertTrue(est.usage().chatTokensEstimated());
        assertTrue(est.usage().inputTokens() > 0, "falls back to the application's estimate, not zero");
        UsageSnapshot u = b.service().usage("u");
        assertEquals(1L, u.tokenAccuracy().chatCallsEstimated());
        assertEquals(0L, u.tokenAccuracy().chatCallsReported());
    }
}
