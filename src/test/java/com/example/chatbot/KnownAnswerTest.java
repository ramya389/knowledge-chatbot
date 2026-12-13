package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Known-answer test: the four success-criteria questions (plus a few more) give the facts in the documents. */
class KnownAnswerTest {
    private final AiSettings s = new AiSettings();
    private final ChatService chat = TestSupport.build(s, TestSupport.spy(s)).service();

    private ChatResult ask(String q) { return chat.chat("tester", null, q); }

    @Test
    void annualLeave() {
        ChatResult r = ask("How many annual leave days do I get?");
        assertTrue(r.answer().contains("24 working days"), r.answer());
        assertEquals(java.util.List.of("Leave_Policy.txt"), r.sources());
    }

    @Test
    void workFromHomeThreeDaysIsNotAllowed() {
        ChatResult r = ask("Can I work from home three days every week?");
        assertTrue(r.answer().contains("up to 2 working days per week"), r.answer());
        assertEquals(java.util.List.of("Work_From_Home_Policy.txt"), r.sources());
    }

    @Test
    void hotelLimit() {
        ChatResult r = ask("What is the domestic hotel reimbursement limit?");
        assertTrue(r.answer().contains("INR 6,000"), r.answer());
        assertEquals(java.util.List.of("Travel_Policy.txt"), r.sources());
    }

    @Test
    void itTicketAcknowledgement() {
        ChatResult r = ask("How quickly does IT acknowledge a standard ticket?");
        assertTrue(r.answer().contains("1 business day"), r.answer());
        assertEquals(java.util.List.of("IT_Support_Policy.txt"), r.sources());
    }

    @Test
    void carryForwardAndMealLimit() {
        assertTrue(ask("How many annual leave days can be carried forward?").answer().contains("5 unused"));
        assertTrue(ask("What is the domestic meal reimbursement limit?").answer().contains("INR 1,200"));
    }

    @Test
    void responseCarriesUsageAndCost() {
        ChatResult r = ask("How many sick leave days are provided?");
        assertTrue(r.usage().inputTokens() > 0);
        assertTrue(r.usage().outputTokens() > 0);
        assertEquals(r.usage().inputTokens() + r.usage().outputTokens(), r.usage().totalTokens());
        assertTrue(r.usage().contextTokens() > 0);
    }
}
