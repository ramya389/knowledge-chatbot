package com.example.chatbot.config;

import com.example.chatbot.core.*;
import com.example.chatbot.llm.OpenAiChatClient;
import com.example.chatbot.llm.OpenAiEmbeddingModel;
import com.example.chatbot.web.ClientIdentity;
import com.example.chatbot.web.RateLimitFilter;
import com.example.chatbot.web.SecurityHeadersFilter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.time.Clock;
import java.util.List;

@Configuration
public class AiConfig {
    private static final Logger log = LoggerFactory.getLogger(AiConfig.class);

    @Bean
    @ConfigurationProperties(prefix = "ai")
    public AiSettings aiSettings() { return new AiSettings(); }

    @Bean
    @ConfigurationProperties(prefix = "rate-limit")
    public RateLimitSettings rateLimitSettings() { return new RateLimitSettings(); }

    @Bean
    public Clock clock() { return Clock.systemUTC(); }

    @Bean
    public EmbeddingModel embeddingModel(AiSettings s) {
        if (isOpenAi(s)) {
            requireKey(s);
            return new OpenAiEmbeddingModel(s);
        }
        return ChatbotFactory.localEmbeddings(s);
    }

    @Bean
    public LlmClient llmClient(AiSettings s) {
        if (isOpenAi(s)) {
            requireKey(s);
            return new OpenAiChatClient(s);
        }
        return new LocalExtractiveLlmClient(new CharTokenCounter(), s.getRetrieval().getExtraStopWords());
    }

    /** Builds the whole pipeline and indexes the knowledge base once at start-up. */
    @Bean
    public ChatbotFactory.Built chatbot(AiSettings s, EmbeddingModel embeddings, LlmClient llm, Clock clock) throws IOException {
        List<Document> docs = new KnowledgeBaseLoader().load(s);
        if (docs.isEmpty()) throw new IllegalStateException("No knowledge-base documents found");
        ChatbotFactory.Built built = ChatbotFactory.build(s, PipelineOptions.from(s), docs, embeddings, llm, clock);
        log.info("Knowledge base indexed: {} documents, {} chunks; provider={}, mode={}",
                docs.size(), built.chunks(), s.getProvider(), built.service().options().name());
        return built;
    }

    @Bean
    public ChatService chatService(ChatbotFactory.Built chatbot) { return chatbot.service(); }

    @Bean
    public TokenBucketRateLimiter rateLimiter(RateLimitSettings r, Clock clock) {
        return new TokenBucketRateLimiter(r.getRequestsPerMinute(), clock);
    }

    @Bean
    public ClientIdentity clientIdentity(@Value("${app.trust-user-id-header:false}") boolean trustHeader) {
        return new ClientIdentity(trustHeader);
    }

    @Bean
    public RateLimitFilter rateLimitFilter(TokenBucketRateLimiter limiter, ClientIdentity identity) {
        return new RateLimitFilter(limiter, identity);
    }

    @Bean
    public SecurityHeadersFilter securityHeadersFilter() { return new SecurityHeadersFilter(); }

    private static boolean isOpenAi(AiSettings s) { return "openai".equalsIgnoreCase(s.getProvider()); }

    private static void requireKey(AiSettings s) {
        if (s.getApiKey() == null || s.getApiKey().isBlank()) {
            throw new IllegalStateException("ai.provider=openai needs an API key: set the OPENAI_API_KEY environment variable");
        }
    }
}
