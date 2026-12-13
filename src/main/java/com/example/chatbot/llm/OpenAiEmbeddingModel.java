package com.example.chatbot.llm;

import com.example.chatbot.core.AiSettings;
import com.example.chatbot.core.EmbeddingModel;
import com.example.chatbot.core.EmbeddingResult;
import com.example.chatbot.core.LlmException;
import com.example.chatbot.core.VectorMath;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/** Embeddings from an OpenAI-compatible /embeddings endpoint (real semantic vectors). */
public class OpenAiEmbeddingModel implements EmbeddingModel {
    private static final int BATCH = 64;
    private final AiSettings settings;
    private final HttpClient http;
    private final ObjectMapper mapper = new ObjectMapper();

    public OpenAiEmbeddingModel(AiSettings settings) {
        this.settings = settings;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(settings.getHttpTimeoutSeconds())).build();
    }

    /** Vectors plus the token usage the server reported (reported=false when the response has no usage). */
    private record Batch(List<float[]> vectors, int tokens, boolean reported) {}

    @Override
    public float[] embed(String text) {
        return embedWithUsage(text).vector();
    }

    /** The server's own token count (usage.prompt_tokens, else usage.total_tokens) when it sends one. */
    @Override
    public EmbeddingResult embedWithUsage(String text) {
        Batch b = callApi(List.of(text));
        return new EmbeddingResult(b.vectors().get(0), b.tokens(), b.reported());
    }

    @Override
    public List<float[]> embedAll(List<String> texts) {
        List<float[]> out = new ArrayList<>();
        for (int i = 0; i < texts.size(); i += BATCH) {
            out.addAll(callApi(texts.subList(i, Math.min(texts.size(), i + BATCH))).vectors());
        }
        return out;
    }

    private Batch callApi(List<String> batch) {
        ObjectNode body = mapper.createObjectNode();
        body.put("model", settings.getEmbeddingModel());
        var input = body.putArray("input");
        batch.forEach(input::add);
        try {
            HttpRequest req = HttpRequest.newBuilder(URI.create(settings.getBaseUrl() + "/embeddings"))
                    .timeout(Duration.ofSeconds(settings.getHttpTimeoutSeconds()))
                    .header("Authorization", "Bearer " + settings.getApiKey())
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(mapper.writeValueAsString(body)))
                    .build();
            HttpResponse<String> res = http.send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 != 2) throw new LlmException("Embedding provider returned HTTP " + res.statusCode());
            JsonNode root = mapper.readTree(res.body());
            JsonNode data = root.path("data");
            List<float[]> vectors = new ArrayList<>();
            for (JsonNode item : data) {
                JsonNode emb = item.path("embedding");
                float[] v = new float[emb.size()];
                for (int i = 0; i < v.length; i++) v[i] = (float) emb.get(i).asDouble();
                vectors.add(VectorMath.normalize(v));
            }
            if (vectors.size() != batch.size()) throw new LlmException("Embedding provider returned an unexpected result");
            JsonNode usage = root.path("usage");
            JsonNode tokens = usage.path("prompt_tokens").isNumber() ? usage.path("prompt_tokens") : usage.path("total_tokens");
            boolean reported = tokens.isNumber();
            return new Batch(vectors, reported ? tokens.asInt() : 0, reported);
        } catch (IOException e) {
            throw new LlmException("Embedding request failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new LlmException("Embedding request interrupted", e);
        }
    }
}
