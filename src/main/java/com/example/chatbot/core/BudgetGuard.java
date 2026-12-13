package com.example.chatbot.core;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Daily per-user budget for ALL AI consumption: chat input + chat output + embedding tokens, and their cost.
 * (Separate from rate limiting.)
 *
 * Strict enforcement by reservation: before a model call, the tokens and cost the call COULD use are reserved:
 *  - the question's embedding tokens (reserved before the embedding is made),
 *  - the chat prompt's input tokens, and
 *  - the configured MAXIMUM output tokens (max-output-tokens), because the answer length is not known yet.
 * A request is refused when used-so-far + already-reserved-by-other-requests + this reservation would exceed the budget.
 * When the call ends, {@link #settle} records the REAL usage and releases the whole reservation, so the unused part of the
 * output reservation goes straight back to the user's budget (reconciliation).
 *
 * Why this is strict: the model server enforces max-output-tokens, so the real output can not exceed what was reserved.
 * Two honest limits remain: the input count is an estimate made before the call (the server's tokenizer may count a few
 * tokens differently), and a server that ignores max-output-tokens could still overshoot.
 *
 * Concurrency: {@link #reserve} checks and reserves atomically per user, so two simultaneous requests cannot both pass the
 * check against the same remaining budget.
 */
public class BudgetGuard {
    private static final class Pending {
        long tokens;
        double cost;
    }

    /** Result of {@link #reserve}. Call release() in a finally block after the usage has been recorded. */
    public static final class Reservation {
        private final BudgetDecision decision;
        private final Pending pending;
        private final long tokens;
        private final double cost;
        private boolean released;

        private Reservation(BudgetDecision decision, Pending pending, long tokens, double cost) {
            this.decision = decision;
            this.pending = pending;
            this.tokens = tokens;
            this.cost = cost;
        }

        public boolean allowed() { return decision.allowed(); }
        public BudgetDecision decision() { return decision; }

        /** Gives the reserved amount back without recording anything (request abandoned). Safe to call twice. */
        public void release() {
            if (pending == null) return;
            synchronized (pending) {
                releaseLocked();
            }
        }

        private void releaseLocked() {
            if (pending == null || released) return;
            released = true;
            pending.tokens = Math.max(0, pending.tokens - tokens);
            pending.cost = Math.max(0, pending.cost - cost);
        }
    }

    private final AiSettings.Budget budget;
    private final CostCalculator cost;
    private final UsageTracker tracker;
    private final Map<String, Pending> pending = new ConcurrentHashMap<>();

    public BudgetGuard(AiSettings.Budget budget, CostCalculator cost, UsageTracker tracker) {
        this.budget = budget;
        this.cost = cost;
        this.tracker = tracker;
    }

    /** Cheap check before any work: is the budget already used up (including requests in flight)? */
    public BudgetDecision check(String userId) {
        return check(userId, 0, 0);
    }

    /** Check only (nothing is reserved). */
    public BudgetDecision check(String userId, int projectedInputTokens, int embeddingTokens) {
        Pending p = pending.computeIfAbsent(userId, k -> new Pending());
        synchronized (p) {
            return evaluate(userId, p, projectedInputTokens, 0, embeddingTokens);
        }
    }

    /** Atomic check + reserve of input and embedding tokens (no output reservation). */
    public Reservation reserve(String userId, int projectedInputTokens, int embeddingTokens) {
        return reserve(userId, projectedInputTokens, 0, embeddingTokens);
    }

    /**
     * Atomic check + reserve for one model call: input tokens, the MAXIMUM output tokens the call may produce, and embedding
     * tokens - with the cost of all three. Release it through {@link #settle} (real usage) or {@link Reservation#release()}.
     */
    public Reservation reserve(String userId, int projectedInputTokens, int maxOutputTokens, int embeddingTokens) {
        Pending p = pending.computeIfAbsent(userId, k -> new Pending());
        synchronized (p) {
            BudgetDecision d = evaluate(userId, p, projectedInputTokens, maxOutputTokens, embeddingTokens);
            if (!d.allowed()) return new Reservation(d, null, 0, 0);
            long tokens = (long) projectedInputTokens + maxOutputTokens + embeddingTokens;
            double c = cost.cost(projectedInputTokens, maxOutputTokens, embeddingTokens);
            p.tokens += tokens;
            p.cost += c;
            return new Reservation(d, p, tokens, c);
        }
    }

    /**
     * Records the real usage and releases the reservations in ONE step (same lock the checks use), so another request
     * can never see the usage counted twice (real + still reserved) or not at all. Always releases, even if recording
     * throws. Null or denied reservations are ignored.
     */
    public void settle(String userId, Runnable recordUsage, Reservation... reservations) {
        Pending p = pending.computeIfAbsent(userId, k -> new Pending());
        synchronized (p) {
            try {
                recordUsage.run();
            } finally {
                for (Reservation r : reservations) if (r != null) r.releaseLocked();
            }
        }
    }

    private BudgetDecision evaluate(String userId, Pending p, int projectedInput, int projectedOutput, int embedding) {
        UsageSnapshot.Today today = tracker.today(userId);
        long maxTokens = budget.getMaxDailyTokensPerUser();
        double maxCost = budget.getMaxDailyCostPerUser();
        long usedTokens = today.tokens() + p.tokens;           // really spent today + reserved by requests still running
        double usedCost = today.estimatedCost() + p.cost;
        long needTokens = (long) projectedInput + projectedOutput + embedding;
        double needCost = cost.cost(projectedInput, projectedOutput, embedding);

        boolean tokensOver;
        boolean costOver;
        if (needTokens == 0) {                                  // "already reached?" check
            tokensOver = maxTokens > 0 && usedTokens >= maxTokens;
            costOver = maxCost > 0 && usedCost >= maxCost;
        } else {                                                // "would this request exceed it?" check
            tokensOver = maxTokens > 0 && usedTokens + needTokens > maxTokens;
            costOver = maxCost > 0 && usedCost + needCost > maxCost;
        }
        if (!tokensOver && !costOver) return BudgetDecision.ok();
        String reason = tokensOver ? "DAILY_TOKEN_BUDGET_REACHED" : "DAILY_COST_BUDGET_REACHED";
        String msg = "Your configured daily AI budget has been reached (" + usedTokens + " of "
                + (maxTokens > 0 ? maxTokens : "unlimited") + " tokens used or reserved today"
                + (needTokens > 0 ? "; this request needs up to " + needTokens + " more, including the maximum answer length" : "")
                + "). No question was sent to the AI model. Please try again tomorrow.";
        return new BudgetDecision(false, reason, msg);
    }
}
