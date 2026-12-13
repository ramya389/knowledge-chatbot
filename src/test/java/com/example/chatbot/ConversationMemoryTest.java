package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ConversationMemoryTest {
    private static final String[] QUESTIONS = {
            "How many annual leave days are provided each year?", "How many sick leave days are provided?",
            "What are the WFH core hours?", "What is the domestic hotel reimbursement limit?",
            "What is the domestic meal reimbursement limit?", "How quickly should IT acknowledge a standard ticket?",
            "Does IT ever ask for an employee password?", "Are personal expenses generally reimbursable?"};

    @Test
    void oldExchangesAreSummarisedAndOnlyTheWindowIsSentVerbatim() {
        AiSettings s = new AiSettings();
        s.getMemory().setWindowExchanges(2);
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        String id = null;
        for (String q : QUESTIONS) id = chat.chat("tester", id, q).conversationId();

        Conversation c = chat.getConversation("tester", id);
        assertEquals(QUESTIONS.length * 2, c.messages().size(), "full transcript is kept for display");
        assertEquals(4, c.windowMessages().size(), "only 2 exchanges stay verbatim");
        assertFalse(c.summary().isBlank(), "older exchanges must be summarised");
        assertTrue(c.summary().contains("annual leave"), c.summary());
        assertEquals(4, llm.lastPrompt.history().messages().size());
        assertFalse(llm.lastPrompt.history().summary().isBlank());
    }

    @Test
    void historySentToTheModelStaysBoundedWhileBaselineGrows() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm optLlm = TestSupport.spy(s), baseLlm = TestSupport.spy(s);
        ChatService opt = TestSupport.build(s, PipelineOptions.optimized(s), optLlm, new TestSupport.MutableClock()).service();
        ChatService base = TestSupport.build(s, PipelineOptions.baseline(s), baseLlm, new TestSupport.MutableClock()).service();
        String a = null, b = null;
        for (String q : QUESTIONS) { a = opt.chat("u", a, q).conversationId(); b = base.chat("u", b, q).conversationId(); }
        assertTrue(optLlm.lastPrompt.historyTokens() <= s.getMaxHistoryTokens());
        assertTrue(optLlm.lastPrompt.historyTokens() < baseLlm.lastPrompt.historyTokens(),
                "optimized history must be smaller than the full history");
        assertEquals(14, baseLlm.lastPrompt.history().messages().size(), "baseline re-sends everything");
    }

    @Test
    void followUpUsesThePreviousQuestionForRetrieval() {
        AiSettings s = new AiSettings();
        ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();
        ChatResult first = chat.chat("tester", null, "What is the domestic hotel reimbursement limit?");
        ChatResult follow = chat.chat("tester", first.conversationId(), "And meals?");
        assertTrue(follow.answer().contains("1,200"), follow.answer());
    }

    @Test
    void longFollowUpThatReferencesThePreviousAnswerStillRetrievesContext() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        ChatResult first = chat.chat("tester", null, "How many annual leave days are provided each year?");
        int callsBefore = llm.calls.get();
        ChatResult follow = chat.chat("tester", first.conversationId(),
                "Can you summarize that leave entitlement in one sentence?");
        assertEquals(callsBefore + 1, llm.calls.get(), "the LLM must be called, not short-circuited to NOT_FOUND");
        assertFalse(follow.answer().startsWith(Prompts.NOT_FOUND), follow.answer());
        assertTrue(follow.sources().contains("Leave_Policy.txt"));
        assertTrue(llm.lastPrompt.historyTokens() > 0, "history must still reach the prompt");
        assertTrue(follow.usage().inputTokens() <= s.getMaxInputTokens());
    }

    @Test
    void standaloneUnsupportedQuestionAfterASupportedOneIsStillRefused() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        ChatResult first = chat.chat("tester", null, "How many annual leave days are provided each year?");
        ChatResult r = chat.chat("tester", first.conversationId(), "What is the company's current revenue?");
        assertTrue(r.answer().startsWith(Prompts.NOT_FOUND), r.answer());
    }

    @Test
    void theItDepartmentIsNotMistakenForThePronounIt() {
        AiSettings s = new AiSettings();
        QueryProcessor qp = new QueryProcessor(java.util.Set.copyOf(s.getRetrieval().getExtraStopWords()));
        Conversation c = new Conversation("c", "u");
        c.append(new Message("user", "How many sick leave days are provided?", 9));
        assertEquals("Does IT ever ask for an employee password?", qp.process("Does IT ever ask for an employee password?", c));
        assertTrue(qp.process("How long does it take to carry them forward?", c).startsWith("How many sick leave"));
    }

    // ---- follow-up question resolution -------------------------------------------------------------------

    private static final String HOTEL = "What is the domestic hotel reimbursement limit?";

    @Test
    void shortFollowUpWithAPronounIsResolved() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        ChatResult first = chat.chat("tester", null, HOTEL);
        ChatResult follow = chat.chat("tester", first.conversationId(), "What is that hotel limit?");
        assertTrue(follow.answer().contains("6,000"), follow.answer());
        assertEquals(2, llm.calls.get());
    }

    @Test
    void longFollowUpWithoutAnyPronounStillGetsContext() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        ChatResult first = chat.chat("tester", null, HOTEL);
        ChatResult follow = chat.chat("tester", first.conversationId(),
                "Can you summarize the hotel reimbursement limit in one sentence?");
        assertEquals(2, llm.calls.get(), "must reach the LLM instead of short-circuiting to NOT_FOUND");
        assertTrue(follow.answer().contains("6,000"), follow.answer());
        assertTrue(follow.sources().contains("Travel_Policy.txt"));
        assertTrue(follow.usage().historyTokens() > 0);
        assertTrue(follow.usage().inputTokens() <= s.getMaxInputTokens());
    }

    @Test
    void followUpChainKeepsTheOriginalTopic() {
        AiSettings s = new AiSettings();
        ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();
        ChatResult r = chat.chat("tester", null, HOTEL);
        r = chat.chat("tester", r.conversationId(), "What is that hotel limit?");
        r = chat.chat("tester", r.conversationId(), "Can you summarize the hotel reimbursement limit in one sentence?");
        assertTrue(r.answer().contains("6,000"), r.answer());

        // A content-free 4th turn ("explain it briefly") must still search for the original topic. (The offline
        // extractive LLM cannot answer a question with no keywords, so this is asserted on the search text.)
        QueryProcessor qp = new QueryProcessor(java.util.Set.copyOf(s.getRetrieval().getExtraStopWords()));
        String search = qp.process("Please explain it briefly", chat.getConversation("tester", r.conversationId()));
        assertTrue(search.contains("domestic hotel reimbursement"), search);
        assertFalse(search.toLowerCase().contains("summarize"), search);
    }

    @Test
    void standaloneQuestionsAreSearchedOnTheirOwn() {
        AiSettings s = new AiSettings();
        QueryProcessor qp = new QueryProcessor(java.util.Set.copyOf(s.getRetrieval().getExtraStopWords()));
        Conversation c = new Conversation("c", "u");
        c.append(new Message("user", HOTEL, 9));
        // new topic, no back-reference: previous question must not leak into the search text
        assertEquals("What is the domestic meal reimbursement limit?",
                qp.process("What is the domestic meal reimbursement limit?", c));
        // new topic phrased as a request: only the formatting words are removed
        String sick = qp.process("Can you explain the sick leave policy briefly?", c);
        assertTrue(sick.contains("sick leave policy") && !sick.contains("hotel") && !sick.contains("explain"), sick);
        // no conversation yet: nothing to borrow
        assertEquals(HOTEL, qp.process(HOTEL, null));
    }

    @Test
    void followUpsDoNotWeakenTheUnsupportedQuestionGuard() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        ChatResult first = chat.chat("tester", null, HOTEL);
        ChatResult r = chat.chat("tester", first.conversationId(), "What is the company's current revenue?");
        assertTrue(r.answer().startsWith(Prompts.NOT_FOUND), r.answer());
        assertEquals(1, llm.calls.get(), "unsupported question must not reach the LLM");
        assertEquals(0, r.usage().totalTokens());
    }

    @Test
    void conversationsCanBeReadAndDeletedOnlyByTheirOwner() {
        AiSettings s = new AiSettings();
        ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();
        String id = chat.chat("alice", null, "How many sick leave days are provided?").conversationId();
        assertEquals(2, chat.getConversation("alice", id).messages().size());
        assertThrows(ConversationNotFoundException.class, () -> chat.getConversation("mallory", id));
        assertThrows(ConversationNotFoundException.class, () -> chat.deleteConversation("mallory", id));
        chat.deleteConversation("alice", id);
        assertThrows(ConversationNotFoundException.class, () -> chat.getConversation("alice", id));
    }
}