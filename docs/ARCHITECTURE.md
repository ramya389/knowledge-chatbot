# Architecture

```
 Browser UI / curl
        |
        v
 [SecurityHeadersFilter] -> [RateLimitFilter]  (POST /api/chat, token bucket per client, HTTP 429)
        |
        v
 [ChatController]  --validates input-->  [ChatService]  (one chat turn, locked per conversation)
        |
        |  1. BudgetGuard.check (daily tokens incl. embeddings / cost per user)  --exhausted--> blocked answer (HTTP 402), recorded
        |  2. QueryProcessor      cleanup, abbreviations (WFH), short follow-ups borrow the previous question
        |  2b. BudgetGuard.reserve  reserve the question's embedding tokens/cost BEFORE embedding (atomic per user)
        |  3. EmbeddingModel      query -> vector + reported token usage (else a labelled estimate)                (local hashing  |  OpenAI embeddings)
        |  4. VectorStore         cosine top-K candidates        (in-memory; swappable)
        |  5. ContextSelector     min-score -> relative cut-off -> drop covered chunks -> merge overlaps -> context token cap
        |        nothing left? -> "not found" answer, LLM NOT called
        |  6. HistoryManager      recent window + rolling summary, capped at max-history-tokens
        |  7. PromptBuilder       system + context + history + question, trimmed to max-input-tokens
        |  8. BudgetGuard.reserve  again: prompt input tokens + the MAXIMUM output tokens (atomic reservation; the real usage replaces it in settle())
        |  9. LlmClient           (offline extractive | OpenAI-compatible), max-output-tokens enforced
        | 10. BudgetGuard.settle   records the real usage AND releases the reservations in one locked step (also on failure)
        | 10b. CostCalculator + UsageTracker   per-request tokens (system/context/history/question/output) and cost
        | 11. ConversationStore   transcript + summary updated
        v
 ChatResult { answer, sources, usage{input,output,total,estimatedCost,+breakdown} }

 Start-up ingestion:  knowledge-base/*.txt -> Chunker (overlapping) -> EmbeddingModel -> VectorStore
 Reporting:           GET /api/usage  <-  UsageTracker
```

Packages: `core` (framework-free pipeline, unit-testable), `llm` (HTTP clients), `config` (Spring wiring),
`web` (controller, filters, error handling), `experiment` (baseline vs optimized runner).
