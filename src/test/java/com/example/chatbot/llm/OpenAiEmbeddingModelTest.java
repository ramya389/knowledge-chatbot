package com.example.chatbot.llm;

import com.example.chatbot.core.AiSettings;
import com.example.chatbot.core.EmbeddingResult;
import com.example.chatbot.core.LlmException;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Embedding client against a fake OpenAI-compatible server: real usage, missing usage, errors. */
class OpenAiEmbeddingModelTest {
    private static AiSettings settings(FakeServer fs) {
        AiSettings s = new AiSettings();
        s.setBaseUrl(fs.baseUrl());
        s.setApiKey("test-key");
        s.setEmbeddingModel("nomic-embed-text");
        s.setHttpTimeoutSeconds(5);
        return s;
    }

    @Test
    void actualTokenUsageIsParsedAndMarkedReported() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"data\":[{\"embedding\":[3,4]}],\"usage\":{\"prompt_tokens\":7,\"total_tokens\":7}}";
            EmbeddingResult r = new OpenAiEmbeddingModel(settings(fs)).embedWithUsage("hello");
            assertTrue(r.reported());
            assertEquals(7, r.tokens());
            assertEquals(0.6, r.vector()[0], 1e-6);                       // vector is normalised: [3,4] -> [0.6,0.8]
            assertEquals(0.8, r.vector()[1], 1e-6);
            assertEquals("/embeddings", fs.lastPath);
            assertEquals("Bearer test-key", fs.lastAuthorization);
            assertTrue(fs.lastRequestBody.contains("nomic-embed-text"));
        }
    }

    @Test
    void totalTokensIsUsedWhenPromptTokensIsMissing() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"data\":[{\"embedding\":[1,0]}],\"usage\":{\"total_tokens\":9}}";
            EmbeddingResult r = new OpenAiEmbeddingModel(settings(fs)).embedWithUsage("hello");
            assertTrue(r.reported());
            assertEquals(9, r.tokens());
        }
    }

    @Test
    void missingUsageIsReportedAsNotReportedSoTheCallerCanLabelItsEstimate() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"data\":[{\"embedding\":[1,0]}]}";
            EmbeddingResult r = new OpenAiEmbeddingModel(settings(fs)).embedWithUsage("hello");
            assertFalse(r.reported());
            assertEquals(0, r.tokens());
            assertEquals(1.0, r.vector()[0], 1e-6);
        }
    }

    @Test
    void embedStillWorksAndIgnoresUsage() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.body = "{\"data\":[{\"embedding\":[0,2]}],\"usage\":{\"prompt_tokens\":3}}";
            float[] v = new OpenAiEmbeddingModel(settings(fs)).embed("hello");
            assertEquals(1.0, v[1], 1e-6);
        }
    }

    @Test
    void httpErrorBecomesLlmExceptionWithoutLeakingTheResponseBody() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            fs.status = 500;
            fs.body = "secret internal detail";
            LlmException e = assertThrows(LlmException.class, () -> new OpenAiEmbeddingModel(settings(fs)).embedWithUsage("x"));
            assertTrue(e.getMessage().contains("HTTP 500"), e.getMessage());
            assertFalse(e.getMessage().contains("secret"), "provider response body must not be exposed");
        }
    }

    @Test
    void malformedOrUnexpectedResponsesBecomeLlmException() throws Exception {
        try (FakeServer fs = new FakeServer()) {
            OpenAiEmbeddingModel model = new OpenAiEmbeddingModel(settings(fs));
            fs.body = "this is not json";
            assertThrows(LlmException.class, () -> model.embedWithUsage("x"));
            fs.body = "{\"data\":[]}";                                    // no vector for the one text we sent
            assertThrows(LlmException.class, () -> model.embedWithUsage("x"));
        }
    }

    @Test
    void unreachableServerBecomesLlmException() throws Exception {
        AiSettings s;
        try (FakeServer fs = new FakeServer()) { s = settings(fs); }     // server is closed when we call
        assertThrows(LlmException.class, () -> new OpenAiEmbeddingModel(s).embedWithUsage("x"));
    }
}
