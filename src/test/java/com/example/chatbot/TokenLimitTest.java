package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Token-limit test: a request never exceeds the configured limits - context/history are trimmed instead. */
class TokenLimitTest {
    @Test
    void inputIsTrimmedToMaxInputTokens() {
        AiSettings s = new AiSettings();
        s.setMaxInputTokens(150);              // very small on purpose
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        ChatResult r = chat.chat("tester", null, "How many annual leave days are provided each year?");
        assertTrue(r.usage().inputTokens() <= 150, "input was " + r.usage().inputTokens());
        assertTrue(llm.lastPrompt.contextTokens() > 0, "best context must survive trimming");
    }

    @Test
    void historyIsTrimmedToMaxHistoryTokens() {
        AiSettings s = new AiSettings();
        s.setMaxHistoryTokens(120);
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        String id = null;
        for (String q : new String[]{"How many sick leave days are provided?", "What are the WFH core hours?",
                "What is the domestic hotel reimbursement limit?", "How quickly should IT acknowledge a standard ticket?"}) {
            id = chat.chat("tester", id, q).conversationId();
        }
        assertTrue(llm.lastPrompt.historyTokens() <= 120, "history was " + llm.lastPrompt.historyTokens());
    }

    @Test
    void contextIsLimitedByMaxContextChunksAndTokens() {
        AiSettings s = new AiSettings();
        s.setMaxContextChunks(1);
        s.setMaxContextTokens(60);
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        TestSupport.build(s, llm).service().chat("tester", null, "How many annual leave days can be carried forward?");
        assertTrue(llm.lastPrompt.contextTokens() <= 60 + 3, "context was " + llm.lastPrompt.contextTokens());
    }

    @Test
    void outputLimitIsPassedToTheModel() {
        AiSettings s = new AiSettings();
        s.setMaxOutputTokens(7);
        ChatResult r = TestSupport.build(s, TestSupport.spy(s)).service()
                .chat("tester", null, "How many annual leave days are provided each year?");
        assertTrue(r.usage().outputTokens() <= 7, "output was " + r.usage().outputTokens());
    }

    @Test
    void tooLongMessageIsRejected() {
        AiSettings s = new AiSettings();
        ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();
        assertThrows(IllegalArgumentException.class, () -> chat.chat("tester", null, "x".repeat(5000)));
        assertThrows(IllegalArgumentException.class, () -> chat.chat("tester", null, "   "));
        assertThrows(IllegalArgumentException.class, () -> chat.chat("tester", "bad id!", "hello there"));
    }
}
