package com.example.chatbot.llm;

import com.example.chatbot.core.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/**
 * Chat client for any OpenAI-compatible /chat/completions endpoint. The API key comes from configuration
 * (environment variable) and is only ever sent in the Authorization header - it is never logged.
 * Prompts and answers are not logged either; error messages contain only the HTTP status.
 */
public class OpenAiChatClient implements LlmClient {
    private final AiSettings settings;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public OpenAiChatClient(AiSettings settings) {
        this.settings = settings;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(settings.getHttpTimeoutSeconds())).build();
    }

    @Override
    public LlmResponse complete(Prompt prompt, int maxOutputTokens) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", settings.getModel());
        body.put("temperature", 0);
        body.put(settings.getMaxTokensParam(), maxOutputTokens);
        ArrayNode messages = body.putArray("messages");
        for (LlmMessage m : prompt.toMessages()) {
            messages.addObject().put("role", m.role()).put("content", m.content());
        }
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(settings.getBaseUrl() + "/chat/completions"))
                    .timeout(Duration.ofSeconds(settings.getHttpTimeoutSeconds()))
                    .header("Authorization", "Bearer " + settings.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) throw new LlmException("LLM provider returned HTTP " + res.statusCode());
            JsonNode json = mapper.readTree(res.body());
            String text = json.path("choices").path(0).path("message").path("content").asText("");
            JsonNode usage = json.path("usage");
            boolean reported = usage.path("prompt_tokens").isNumber() && usage.path("completion_tokens").isNumber();
            int in = usage.path("prompt_tokens").asInt(0);
            int out = usage.path("completion_tokens").asInt(0);
            return new LlmResponse(text, in, out, reported);   // reported=false -> the app falls back to labelled estimates
        } catch (IOException e) {
            throw new LlmException("LLM request failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("LLM request interrupted", e);
        }
    }
}
