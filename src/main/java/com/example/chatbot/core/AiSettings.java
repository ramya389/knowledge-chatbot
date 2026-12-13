package com.example.chatbot.core;

import java.util.List;

/**
 * All tunable settings (bound from the "ai" section of application.yml).
 * Plain Java bean on purpose: the core pipeline has no Spring dependency, so it is easy to unit test.
 */
public class AiSettings {
    /** "local" = offline extractive model + hashing embeddings (no API key needed); "openai" = OpenAI-compatible API. */
    private String provider = "local";
    private String model = "your-model-name";
    private String embeddingModel = "text-embedding-3-small";
    private String baseUrl = "https://api.openai.com/v1";
    /** Never put a key in a file: set the OPENAI_API_KEY environment variable (see application.yml). */
    private String apiKey = "";
    /** "max_tokens" for most OpenAI-compatible servers, "max_completion_tokens" for newer OpenAI models. */
    private String maxTokensParam = "max_tokens";
    private int httpTimeoutSeconds = 30;

    /** true = optimized pipeline, false = baseline (used for the experiment). */
    private boolean optimizationEnabled = true;

    private int maxInputTokens = 4000;
    private int maxOutputTokens = 500;
    private int maxContextChunks = 5;
    private int maxContextTokens = 1500;
    private int maxHistoryTokens = 1200;
    private int maxQuestionChars = 1000;

    /** Empty = use the knowledge-base folder bundled in the jar (classpath). Otherwise a folder on disk. */
    private String knowledgeBasePath = "";
    private List<String> knowledgeBaseExclude = List.of("README_KNOWLEDGE_BASE.txt", "RAG_Validation_Questions.txt");

    private Pricing pricing = new Pricing();
    private Budget budget = new Budget();
    private Retrieval retrieval = new Retrieval();
    private Memory memory = new Memory();
    private Chunking chunking = new Chunking();
    private Baseline baseline = new Baseline();

    public static class Pricing {
        private double inputCostPer1kTokens = 0.0;
        private double outputCostPer1kTokens = 0.0;
        private double embeddingCostPer1kTokens = 0.0;
        public double getInputCostPer1kTokens() { return inputCostPer1kTokens; }
        public void setInputCostPer1kTokens(double v) { this.inputCostPer1kTokens = v; }
        public double getOutputCostPer1kTokens() { return outputCostPer1kTokens; }
        public void setOutputCostPer1kTokens(double v) { this.outputCostPer1kTokens = v; }
        public double getEmbeddingCostPer1kTokens() { return embeddingCostPer1kTokens; }
        public void setEmbeddingCostPer1kTokens(double v) { this.embeddingCostPer1kTokens = v; }
    }

    public static class Budget {
        /** 0 or less = unlimited. */
        private long maxDailyTokensPerUser = 10000;
        /** 0 or less = unlimited. */
        private double maxDailyCostPerUser = 0.10;
        /** Time zone that decides when "a day" starts. */
        private String zone = "UTC";
        public long getMaxDailyTokensPerUser() { return maxDailyTokensPerUser; }
        public void setMaxDailyTokensPerUser(long v) { this.maxDailyTokensPerUser = v; }
        public double getMaxDailyCostPerUser() { return maxDailyCostPerUser; }
        public void setMaxDailyCostPerUser(double v) { this.maxDailyCostPerUser = v; }
        public String getZone() { return zone; }
        public void setZone(String zone) { this.zone = zone; }
    }

    public static class Retrieval {
        /** Candidates fetched from the vector store = maxContextChunks * this. */
        private int candidateMultiplier = 3;
        /** Cosine score below which a chunk is considered unrelated. Depends on the embedding model! */
        private double minScore = 0.30;
        /** Keep only chunks scoring at least this fraction of the best chunk's score. */
        private double relativeCutoff = 0.7;
        /** Extra stop-words: words that appear in nearly every policy and carry no meaning for search. */
        private List<String> extraStopWords = List.of("employee", "employees", "company", "policy", "eligible", "fictional");
        public int getCandidateMultiplier() { return candidateMultiplier; }
        public void setCandidateMultiplier(int v) { this.candidateMultiplier = v; }
        public double getMinScore() { return minScore; }
        public void setMinScore(double v) { this.minScore = v; }
        public double getRelativeCutoff() { return relativeCutoff; }
        public void setRelativeCutoff(double v) { this.relativeCutoff = v; }
        public List<String> getExtraStopWords() { return extraStopWords; }
        public void setExtraStopWords(List<String> v) { this.extraStopWords = v; }
    }

    public static class Memory {
        /** Number of most recent user/assistant exchanges kept verbatim. */
        private int windowExchanges = 5;
        /** Cap for the rolling summary of older exchanges. */
        private int maxSummaryTokens = 250;
        public int getWindowExchanges() { return windowExchanges; }
        public void setWindowExchanges(int v) { this.windowExchanges = v; }
        public int getMaxSummaryTokens() { return maxSummaryTokens; }
        public void setMaxSummaryTokens(int v) { this.maxSummaryTokens = v; }
    }

    public static class Chunking {
        private int maxTokens = 60;
        private int overlapUnits = 1;
        public int getMaxTokens() { return maxTokens; }
        public void setMaxTokens(int v) { this.maxTokens = v; }
        public int getOverlapUnits() { return overlapUnits; }
        public void setOverlapUnits(int v) { this.overlapUnits = v; }
    }

    /** Deliberately wasteful settings used only as the experiment baseline. */
    public static class Baseline {
        private int topK = 10;
        private int maxOutputTokens = 1000;
        public int getTopK() { return topK; }
        public void setTopK(int v) { this.topK = v; }
        public int getMaxOutputTokens() { return maxOutputTokens; }
        public void setMaxOutputTokens(int v) { this.maxOutputTokens = v; }
    }

    public String getProvider() { return provider; }
    public void setProvider(String v) { this.provider = v; }
    public String getModel() { return model; }
    public void setModel(String v) { this.model = v; }
    public String getEmbeddingModel() { return embeddingModel; }
    public void setEmbeddingModel(String v) { this.embeddingModel = v; }
    public String getBaseUrl() { return baseUrl; }
    public void setBaseUrl(String v) { this.baseUrl = v; }
    public String getApiKey() { return apiKey; }
    public void setApiKey(String v) { this.apiKey = v; }
    public String getMaxTokensParam() { return maxTokensParam; }
    public void setMaxTokensParam(String v) { this.maxTokensParam = v; }
    public int getHttpTimeoutSeconds() { return httpTimeoutSeconds; }
    public void setHttpTimeoutSeconds(int v) { this.httpTimeoutSeconds = v; }
    public boolean isOptimizationEnabled() { return optimizationEnabled; }
    public void setOptimizationEnabled(boolean v) { this.optimizationEnabled = v; }
    public int getMaxInputTokens() { return maxInputTokens; }
    public void setMaxInputTokens(int v) { this.maxInputTokens = v; }
    public int getMaxOutputTokens() { return maxOutputTokens; }
    public void setMaxOutputTokens(int v) { this.maxOutputTokens = v; }
    public int getMaxContextChunks() { return maxContextChunks; }
    public void setMaxContextChunks(int v) { this.maxContextChunks = v; }
    public int getMaxContextTokens() { return maxContextTokens; }
    public void setMaxContextTokens(int v) { this.maxContextTokens = v; }
    public int getMaxHistoryTokens() { return maxHistoryTokens; }
    public void setMaxHistoryTokens(int v) { this.maxHistoryTokens = v; }
    public int getMaxQuestionChars() { return maxQuestionChars; }
    public void setMaxQuestionChars(int v) { this.maxQuestionChars = v; }
    public String getKnowledgeBasePath() { return knowledgeBasePath; }
    public void setKnowledgeBasePath(String v) { this.knowledgeBasePath = v; }
    public List<String> getKnowledgeBaseExclude() { return knowledgeBaseExclude; }
    public void setKnowledgeBaseExclude(List<String> v) { this.knowledgeBaseExclude = v; }
    public Pricing getPricing() { return pricing; }
    public void setPricing(Pricing v) { this.pricing = v; }
    public Budget getBudget() { return budget; }
    public void setBudget(Budget v) { this.budget = v; }
    public Retrieval getRetrieval() { return retrieval; }
    public void setRetrieval(Retrieval v) { this.retrieval = v; }
    public Memory getMemory() { return memory; }
    public void setMemory(Memory v) { this.memory = v; }
    public Chunking getChunking() { return chunking; }
    public void setChunking(Chunking v) { this.chunking = v; }
    public Baseline getBaseline() { return baseline; }
    public void setBaseline(Baseline v) { this.baseline = v; }
}
