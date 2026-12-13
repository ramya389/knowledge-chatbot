package com.example.chatbot.core;

import java.time.Clock;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Orchestrates one chat turn:
 * validate -> budget check -> query cleanup -> vector search -> context filtering -> prompt (history + limits)
 * -> budget check on the real prompt size -> LLM -> usage + cost -> memory update.
 * (The rate limit is applied earlier, in the web layer.)
 */
public class ChatService {
    public static final Pattern ID_PATTERN = Pattern.compile("^[A-Za-z0-9_-]{1,64}$");

    private final AiSettings settings;
    private final PipelineOptions options;
    private final TokenCounter counter;
    private final EmbeddingModel embeddings;
    private final VectorStore store;
    private final QueryProcessor queryProcessor;
    private final ContextSelector selector;
    private final HistoryManager history;
    private final PromptBuilder promptBuilder;
    private final LlmClient llm;
    private final CostCalculator cost;
    private final BudgetGuard budget;
    private final UsageTracker usage;
    private final ConversationStore conversations;
    private final Clock clock;

    public ChatService(AiSettings settings, PipelineOptions options, TokenCounter counter, EmbeddingModel embeddings,
                       VectorStore store, QueryProcessor queryProcessor, ContextSelector selector,
                       HistoryManager history, PromptBuilder promptBuilder, LlmClient llm, CostCalculator cost,
                       BudgetGuard budget, UsageTracker usage, ConversationStore conversations, Clock clock) {
        this.settings = settings;
        this.options = options;
        this.counter = counter;
        this.embeddings = embeddings;
        this.store = store;
        this.queryProcessor = queryProcessor;
        this.selector = selector;
        this.history = history;
        this.promptBuilder = promptBuilder;
        this.llm = llm;
        this.cost = cost;
        this.budget = budget;
        this.usage = usage;
        this.conversations = conversations;
        this.clock = clock;
    }

    public ChatResult chat(String userId, String conversationId, String message) {
        if (message == null || message.isBlank()) throw new IllegalArgumentException("message must not be blank");
        if (message.length() > settings.getMaxQuestionChars()) {
            throw new IllegalArgumentException("message is too long (max " + settings.getMaxQuestionChars() + " characters)");
        }
        if (conversationId != null && !conversationId.isBlank() && !ID_PATTERN.matcher(conversationId).matches()) {
            throw new IllegalArgumentException("conversationId may only contain letters, digits, '-' and '_' (max 64)");
        }
        Conversation conv = conversations.getOrCreate(userId, conversationId);
        synchronized (conv) {
            return doChat(userId, conv, message.trim());
        }
    }

    private ChatResult doChat(String userId, Conversation conv, String message) {
        // 1. budget already used up (counting requests still in flight)? -> stop before doing any work
        BudgetDecision pre = budget.check(userId);
        if (!pre.allowed()) return blocked(userId, conv, pre, null, 0, false);

        // 2. query cleanup, then reserve the EMBEDDING budget BEFORE the embedding call is made.
        //    (The estimate is only a reservation; the real number replaces it when the server reports it.)
        String query = queryProcessor.process(message, conv);
        int embeddingEstimate = counter.count(query);
        BudgetGuard.Reservation embeddingReservation = budget.reserve(userId, 0, embeddingEstimate);
        if (!embeddingReservation.allowed()) {
            return blocked(userId, conv, embeddingReservation.decision(), null, 0, false);   // nothing was embedded
        }

        BudgetGuard.Reservation llmReservation = null;
        UsageRecord failureRecord = null;      // set once the embedding has really happened and cost something
        boolean settled = false;
        try {
            // 3. embed + search
            EmbeddingResult embedded = embeddings.embedWithUsage(query);
            boolean embeddingEstimated = !embedded.reported();
            int embeddingTokens = embedded.reported() ? embedded.tokens() : embeddingEstimate;
            double embeddingCost = cost.cost(0, 0, embeddingTokens);
            failureRecord = new UsageRecord(clock.instant(), userId, conv.id(), "FAILED", 0, 0, 0, 0, 0, 0,
                    embeddingTokens, embeddingCost, 0, 0, false, embeddingEstimated);
            int fetch = options.topK() * Math.max(1, settings.getRetrieval().getCandidateMultiplier());
            List<ScoredChunk> hits = store.search(embedded.vector(), fetch);

            // 4. context filtering: threshold, dedup/merge, token budget
            Selection selection = selector.select(hits, options);

            // 5. nothing relevant: answer "not found" without calling the LLM. The embedding was still used, so it counts.
            if (selection.blocks().isEmpty()) {
                UsageRecord record = new UsageRecord(clock.instant(), userId, conv.id(), "NO_CONTEXT", 0, 0, 0, 0, 0, 0,
                        embeddingTokens, embeddingCost, selection.retrieved(), 0, false, embeddingEstimated);
                budget.settle(userId, () -> usage.record(record), embeddingReservation);
                settled = true;
                remember(conv, message, Prompts.NOT_FOUND);
                return new ChatResult(conv.id(), Prompts.NOT_FOUND, List.of(),
                        new ChatResult.Usage(0, 0, 0, embeddingCost, 0, 0, 0, 0, embeddingTokens, false, embeddingEstimated),
                        false, null);
            }

            // 6. prompt = system + context + controlled history + question, trimmed to max-input-tokens
            Prompt prompt = promptBuilder.build(message, selection.blocks(), history.select(conv, options), options);

            // 7. would the chat call exceed the daily budget? Atomic check + reservation of the prompt's input tokens AND the
            //    maximum answer length (the real answer length is unknown until the model replies). settle() below replaces the
            //    reservation with the real usage, so whatever part of the maximum was not used goes back to the user's budget.
            llmReservation = budget.reserve(userId, prompt.inputTokens(), options.maxOutputTokens(), 0);
            if (!llmReservation.allowed()) {
                UsageRecord record = new UsageRecord(clock.instant(), userId, conv.id(), "BLOCKED_BUDGET", 0, 0, 0, 0, 0, 0,
                        embeddingTokens, embeddingCost, selection.retrieved(), prompt.blocks().size(), false, embeddingEstimated);
                BudgetDecision d = llmReservation.decision();
                budget.settle(userId, () -> usage.record(record), embeddingReservation, llmReservation);
                settled = true;
                return new ChatResult(conv.id(), d.message(), List.of(), ChatResult.Usage.none(), true, d.reason());
            }

            // 8. LLM call
            LlmResponse response = llm.complete(prompt, options.maxOutputTokens());
            boolean chatReported = response.reported() && response.inputTokens() > 0;
            int in = chatReported ? response.inputTokens() : prompt.inputTokens();
            int out = chatReported ? response.outputTokens() : counter.count(response.text());
            double c = cost.cost(in, out, embeddingTokens);
            String answer = response.text() == null ? "" : response.text().trim();

            UsageRecord record = new UsageRecord(clock.instant(), userId, conv.id(), "ANSWERED", in, out,
                    prompt.systemTokens(), prompt.contextTokens(), prompt.historyTokens(), prompt.questionTokens(),
                    embeddingTokens, c, selection.retrieved(), prompt.blocks().size(), !chatReported, embeddingEstimated);
            budget.settle(userId, () -> usage.record(record), embeddingReservation, llmReservation);
            settled = true;
            remember(conv, message, answer);

            List<String> sources = answer.startsWith(Prompts.NOT_FOUND) ? List.of() : sourcesOf(prompt);
            return new ChatResult(conv.id(), answer, sources,
                    new ChatResult.Usage(in, out, in + out, c, prompt.systemTokens(), prompt.contextTokens(),
                            prompt.historyTokens(), prompt.questionTokens(), embeddingTokens, !chatReported, embeddingEstimated),
                    false, null);
        } finally {
            if (!settled) {
                // Something threw (embedding failed, chat call failed, ...). Give every reservation back. If the question had
                // already been embedded, that embedding really was spent, so it is recorded as a FAILED request.
                UsageRecord failed = failureRecord;
                budget.settle(userId, () -> { if (failed != null) usage.record(failed); },
                        embeddingReservation, llmReservation);
            }
        }
    }

    private ChatResult blocked(String userId, Conversation conv, BudgetDecision d, Prompt prompt,
                               int embeddingTokens, boolean embeddingEstimated) {
        double c = cost.cost(0, 0, embeddingTokens);
        usage.record(new UsageRecord(clock.instant(), userId, conv.id(), "BLOCKED_BUDGET", 0, 0, 0, 0, 0, 0,
                embeddingTokens, c, 0, prompt == null ? 0 : prompt.blocks().size(), false, embeddingEstimated));
        return new ChatResult(conv.id(), d.message(), List.of(), ChatResult.Usage.none(), true, d.reason());
    }

    private void remember(Conversation conv, String question, String answer) {
        conv.append(new Message("user", question, counter.count(question)));
        conv.append(new Message("assistant", answer, counter.count(answer)));
        history.compact(conv);
    }

    private static List<String> sourcesOf(Prompt prompt) {
        Set<String> s = new LinkedHashSet<>();
        for (ContextBlock b : prompt.blocks()) s.add(b.source());
        return new ArrayList<>(s);
    }

    /** Conversation view for GET /api/conversations/{id}. */
    public Conversation getConversation(String userId, String id) { return conversations.get(userId, id); }

    public Conversation newConversation(String userId) { return conversations.create(userId); }

    public void deleteConversation(String userId, String id) { conversations.delete(userId, id); }

    public UsageSnapshot usage(String userId) { return usage.snapshot(userId); }

    public PipelineOptions options() { return options; }
}
