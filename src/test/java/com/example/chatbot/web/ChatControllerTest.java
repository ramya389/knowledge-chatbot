package com.example.chatbot.web;

import com.example.chatbot.TestSupport;
import com.example.chatbot.core.AiSettings;
import com.example.chatbot.core.ChatService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Controller tests: HTTP status codes, JSON shape, validation, ownership, budget response. */
class ChatControllerTest {
    private MockMvc mvc;

    private void setUp(AiSettings s) {
        ChatService svc = TestSupport.build(s, TestSupport.spy(s)).service();
        mvc = MockMvcBuilders.standaloneSetup(new ChatController(svc, new ClientIdentity(false)))
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    @BeforeEach
    void defaults() { setUp(new AiSettings()); }

    private static String json(String conversationId, String message) {
        return "{" + (conversationId == null ? "" : "\"conversationId\":\"" + conversationId + "\",")
                + "\"message\":\"" + message + "\"}";
    }

    @Test
    void chatReturnsAnswerSourcesAndUsage() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON)
                        .content(json("abc123", "How many annual leave days do I get?")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.conversationId").value("abc123"))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("24 working days")))
                .andExpect(jsonPath("$.sources[0]").value("Leave_Policy.txt"))
                .andExpect(jsonPath("$.usage.inputTokens").isNumber())
                .andExpect(jsonPath("$.usage.estimatedCost").isNumber());
    }

    @Test
    void invalidInputIsRejectedWith400() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content(json(null, "   ")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content(json("bad id!", "hello there")))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON).content("not json"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void conversationCanBeReadAndCleared() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON)
                .content(json("conv1", "How many sick leave days are provided?"))).andExpect(status().isOk());
        mvc.perform(get("/api/conversations/conv1")).andExpect(status().isOk())
                .andExpect(jsonPath("$.messages.length()").value(2))
                .andExpect(jsonPath("$.messages[0].role").value("user"));
        mvc.perform(delete("/api/conversations/conv1")).andExpect(status().isNoContent());
        mvc.perform(get("/api/conversations/conv1")).andExpect(status().isNotFound());
    }

    @Test
    void newConversationReturnsAnId() throws Exception {
        mvc.perform(post("/api/conversations")).andExpect(status().isCreated())
                .andExpect(jsonPath("$.conversationId").isString());
    }

    @Test
    void usageEndpointReportsTotals() throws Exception {
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON)
                .content(json(null, "How many sick leave days are provided?"))).andExpect(status().isOk());
        mvc.perform(get("/api/usage")).andExpect(status().isOk())
                .andExpect(jsonPath("$.requests").value(1))
                .andExpect(jsonPath("$.totalTokens").isNumber())
                .andExpect(jsonPath("$.inputBreakdown.contextTokens").isNumber());
    }

    @Test
    void exhaustedBudgetReturns402WithAClearMessage() throws Exception {
        AiSettings s = new AiSettings();
        s.getBudget().setMaxDailyTokensPerUser(1);
        setUp(s);
        mvc.perform(post("/api/chat").contentType(MediaType.APPLICATION_JSON)
                        .content(json(null, "How many sick leave days are provided?")))
                .andExpect(status().isPaymentRequired())
                .andExpect(jsonPath("$.blocked").value(true))
                .andExpect(jsonPath("$.answer").value(org.hamcrest.Matchers.containsString("daily AI budget has been reached")));
        mvc.perform(get("/api/usage")).andExpect(jsonPath("$.blockedRequests").value(1));
    }
}
