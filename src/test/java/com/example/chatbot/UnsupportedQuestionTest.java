package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Hallucination test: facts that are not in the knowledge base are never invented. */
class UnsupportedQuestionTest {
    @Test
    void unsupportedQuestionsReturnNotFoundWithoutCallingTheModel() {
        AiSettings s = new AiSettings();
        TestSupport.SpyLlm llm = TestSupport.spy(s);
        ChatService chat = TestSupport.build(s, llm).service();
        for (String q : new String[]{"What is the CEO's salary?", "What is the company's current revenue?",
                "How many employees does the company have?"}) {
            ChatResult r = chat.chat("tester", null, q);
            assertEquals(Prompts.NOT_FOUND, r.answer(), q);
            assertTrue(r.sources().isEmpty(), q);
            assertEquals(0, r.usage().inputTokens(), q);
        }
        assertEquals(0, llm.calls.get(), "the LLM must not be called when nothing relevant is retrieved");
    }

    @Test
    void modelIsToldToAnswerOnlyFromContext() {
        assertTrue(Prompts.SYSTEM.contains("ONLY from the CONTEXT"));
        assertTrue(Prompts.SYSTEM.contains(Prompts.NOT_FOUND));
    }

    @Test
    void modelSayingNotFoundHasNoSources() {
        AiSettings s = new AiSettings();
        LlmClient refuses = (prompt, max) -> new LlmResponse(Prompts.NOT_FOUND, prompt.inputTokens(), 10);
        ChatService chat = TestSupport.build(s, PipelineOptions.optimized(s), new TestSupport.SpyLlm(refuses),
                new TestSupport.MutableClock()).service();
        ChatResult r = chat.chat("tester", null, "How many sick leave days are provided?");
        assertTrue(r.sources().isEmpty());
    }
}
