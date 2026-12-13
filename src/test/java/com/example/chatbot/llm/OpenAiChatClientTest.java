package com.example.chatbot.llm;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Chat client against a fake OpenAI-compatible server. */
class OpenAiChatClientTest {
    private static AiSettings settings(FakeServer fs) {
        AiSettings s = new AiSettings();
        s.setBaseUrl(fs.baseUrl());
        s.setApiKey("test-key");
        s.setModel("llama3.2:latest");
        s.setHttpTimeoutSeconds(5);
        return s;
    }

    private static Prompt prompt() {
        return new Prompt("How many sick leave days?", List.of(), History.EMPTY, 10, 10, 0, 10, false, false);
    }

    @Test
    void serverReportedUsageIsKeptAndMarkedReported() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"choices\":[{\"message\":{\"content\":\"12 working days.\"}}],\"usage\":{\"prompt_tokens\":120,\"completion_tokens\":9}}";
            LlmResponse r = new OpenAiChatClient(settings(fs)).complete(prompt(), 50);
            assertEquals("12 working days.", r.text());
            assertEquals(120, r.inputTokens());
            assertEquals(9, r.outputTokens());
            assertTrue(r.reported());
            assertEquals("/chat/completions", fs.lastPath);
            assertEquals("Bearer test-key", fs.lastAuthorization);
            assertTrue(fs.lastRequestBody.contains("llama3.2:latest"));
            assertTrue(fs.lastRequestBody.contains("\"max_tokens\":50"), fs.lastRequestBody);
        }
    }

    @Test
    void missingUsageIsMarkedNotReported() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
            LlmResponse r = new OpenAiChatClient(settings(fs)).complete(prompt(), 50);
            assertEquals("ok", r.text());
            assertFalse(r.reported());
        }
    }

    @Test
    void maxTokensParameterNameIsConfigurable() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"choices\":[{\"message\":{\"content\":\"ok\"}}]}";
            AiSettings s = settings(fs);
            s.setMaxTokensParam("max_completion_tokens");
            new OpenAiChatClient(s).complete(prompt(), 33);
            assertTrue(fs.lastRequestBody.contains("\"max_completion_tokens\":33"), fs.lastRequestBody);
        }
    }

    @Test
    void httpErrorBecomesLlmException() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.status = 503;
            fs.body = "overloaded: secret";
            LlmException e = assertThrows(LlmException.class, () -> new OpenAiChatClient(settings(fs)).complete(prompt(), 50));
            assertTrue(e.getMessage().contains("HTTP 503"));
            assertFalse(e.getMessage().contains("secret"));
        }
    }

    @Test
    void unreachableServerBecomesLlmException() throws Exception {
        AiSettings s;
        try (FakeServer fs = new FakeServer()) { s = settings(fs); }
        assertThrows(LlmException.class, () -> new OpenAiChatClient(s).complete(prompt(), 50));
    }
}
