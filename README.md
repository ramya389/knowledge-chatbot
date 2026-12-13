# AI Knowledge Chatbot - RAG, Memory, Rate Limiting, Token & Cost Controls

Spring Boot 3 / Java 17 chatbot that answers questions from the supplied (fictional) company policy files,
cites its sources, refuses to invent answers, and keeps token use, request rate and cost under configurable limits.

## Status: what is verified and what is not
- **Tests: 95 tests in 18 classes, all passing in Maven.** `mvn clean test` on the author's Windows machine: `Tests run: 95, Failures: 0, Errors: 0, Skipped: 0`
  (per-class counts in the Maven surefire reports and in the "Tests" table below). Two kinds of test use no real model server: the offline pipeline tests, and the HTTP-client tests, which talk to a tiny fake
  server started inside the test.
- **Offline provider (`local`, default):** all 20 validation questions give the expected result (17 answered with the right source, 3 unsupported ones refused without calling the chat model). Unsupported questions still generate embeddings, which are counted separately.
- **Real model path:** run by the author against a local **Ollama** server (`llama3.2:latest` chat, `nomic-embed-text:latest` embeddings): answers, sources, token usage reported by the server, and the
  full baseline-vs-optimized experiment worked (results below and in `docs/experiment-results-real-model.md`, generated with the current runner). Not tried against api.openai.com or any paid API.

## Quick start
```bash
cd chatbot
mvn test                      # all tests
mvn spring-boot:run           # http://localhost:8080  (offline mode, no API key needed)
```
Use a real model (any OpenAI-compatible server). Example with **Ollama** (free, runs on your PC; `ollama pull llama3.2` and
`ollama pull nomic-embed-text` first), PowerShell:
```powershell
$env:AI_PROVIDER="openai"
$env:AI_BASE_URL="http://localhost:11434/v1"
$env:OPENAI_API_KEY="ollama"            # Ollama ignores the key, but it must not be empty
$env:AI_MODEL="llama3.2"
$env:AI_EMBEDDING_MODEL="nomic-embed-text"
$env:AI_RELATIVE_CUTOFF="0.85"          # tuned for these embeddings: keeps unrelated files out of "Sources"
mvn spring-boot:run
```
For a paid API: set `OPENAI_API_KEY` (never write the key in a file), `AI_PROVIDER=openai`, `AI_MODEL`, and your provider's prices in `ai.pricing.*`.
Retrieval thresholds depend on the embedding model: re-tune `AI_MIN_SCORE` / `AI_RELATIVE_CUTOFF` when you switch (see Design decisions).
A local model needs time to load on the first question, so `ai.http-timeout-seconds` defaults to 120.
Open http://localhost:8080 for the UI. API examples: `docs/API_EXAMPLES.md`. Config template: `docs/application-example.yml`.

## Providers
| `ai.provider` | Chat model | Embeddings | Use for |
|---|---|---|---|
| `local` (default) | extractive: quotes the best-matching context line, says "not found" otherwise | TF-IDF hashing (lexical) | demo, tests, experiment - no key, deterministic |
| `openai` | any OpenAI-compatible `/chat/completions` | `/embeddings` | real use |

## Features -> where they are
| Requirement | Implementation |
|---|---|
| Chat, multi-turn, history, clear | `ChatService`, `ConversationStore`, `ChatController` (`POST /api/chat`, `GET/DELETE /api/conversations/{id}`) |
| RAG pipeline | `Chunker` -> `EmbeddingModel` -> `InMemoryVectorStore` -> `ContextSelector` -> `PromptBuilder` -> `LlmClient` |
| Sources | file names of the context blocks actually sent (empty when the answer is "not found") |
| No answers from model knowledge | min-score gate (LLM not called when nothing relevant), strict system prompt, exact "not found" sentence |
| Duplicate/overlap removal | chunks overlap by design; chunks already covered are dropped, overlapping ones merged per file |
| Memory | last 5 exchanges verbatim + capped rolling summary + hard `max-history-tokens` |
| Token limits | `max-input-tokens`, `max-output-tokens`, `max-context-chunks`, `max-context-tokens`, `max-history-tokens` |
| Cost | `CostCalculator` - prices only from config; per-request `estimatedCost` |
| Daily budget | `BudgetGuard` - all AI tokens (chat + embeddings) and cost per user per day, reserved before each call; blocked requests are recorded (HTTP 402) |
| Rate limit | `TokenBucketRateLimiter` + `RateLimitFilter` - 10/min per client on every POST request (`/api/chat`, `/api/conversations`), HTTP 429 + `Retry-After` |
| Usage API | `GET /api/usage` - totals, averages, breakdown by system/context/history/question/embedding tokens, `tokenAccuracy` (reported vs estimated), failed/blocked counts, last 20 requests |
| Security | key from env var, input validation, CORS closed by default, security headers, no prompts/keys in logs, owner-only conversations |

## Optimization experiment
Both modes use the same documents, questions, embeddings and (offline) model; only the pipeline differs.
- **Baseline** (`ai.optimization-enabled: false`): top-10 chunks, no de-duplication, no relevance cut-off, the whole conversation re-sent every turn, no input limit.
- **Optimized** (default): top-5 chunks, overlap de-duplication + merge, relative cut-off, context cap 1500, 5-exchange window + summary, history cap 1200, input cap 4000.

**Two token scales (read this before comparing numbers).** *Reported* tokens (input, output, total, cost) are counted by the model server with the model's tokenizer. *Estimated* tokens
(system prompt, retrieved context, history, question) are counted by the application at about 4 characters per token. The estimated parts show how a prompt is *composed*; they are not a subset
of the reported input and need not add up to it. Compare Baseline with Optimized within the same row. The generated report keeps the two apart and prints a scale-factor row.
Fairness details: both pipelines get the same documents/chunks/questions/models; the only differences are listed in the report's "Intended differences" table (including the output cap, 1000 vs 500);
with a real model one unmeasured warm-up question runs first so the pipeline that runs first does not pay the model start-up time.

The tables below come from the **offline model** (every token number is an estimate), so treat the **percentages** as meaningful and the absolute numbers as indicative.
Everything is reproducible with `ExperimentRunner` (scenarios A, B, C and the answer check D; writes `docs/experiment-results.md`, created when you run it):
```powershell
mvn spring-boot:run "-Dspring-boot.run.main-class=com.example.chatbot.experiment.ExperimentRunner" "-Dspring-boot.run.arguments=--input-price 0.0005 --output-price 0.0015"
```
**Real-model run:** set the same environment variables as in Quick start (Ollama or a paid API) in the same window, then run the command above
(add `--quick` for a smaller set on a slow PC, `--timeout 300` if a model is slow). It then uses the model's own token counts, also measures seconds per answer, and writes
`docs/experiment-results-real-model.md`. Prices are illustrative unless you pass your provider's real ones.

### A. Single-turn: 17 answerable questions, each in a new conversation (average per LLM call)
| Metric | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 198.6 | 176.8 | -11.0% |
| Retrieved context (estimated part of the prompt) | 86.6 | 64.8 | -25.2% |
| Output tokens | 25.2 | 25.2 | 0.0% |
| Total tokens | 223.8 | 202.0 | -9.8% |
| Estimated cost / request (illustrative prices*) | 0.000137 | 0.000126 | -8.0% |

### B. Multi-turn: two 20-turn conversations (average per LLM call)
| Metric | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 635.2 | 510.0 | -19.7% |
| Conversation history (estimated part of the prompt) | 436.7 | 333.6 | -23.6% |

### C. All 20 validation questions in one conversation (totals; 17 chat-model calls, 3 refused without a chat-model call)
| Metric | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 9,301 | 8,147 | -12.4% |
| Output tokens | 429 | 429 | 0.0% |
| **Total tokens** | **9,730** | **8,576** | **-11.9%** |
| Average total per LLM call | 572.4 | 504.5 | -11.9% |
| Estimated cost / request (illustrative prices*) | 0.000311 | 0.000277 | -10.9% |

### D. Answer check (keyword match - not a proof of correctness)
Both modes answer the 17 answerable questions with the expected fact and refuse the 3 unsupported ones. The automated check in `ExperimentRunner`
(20 single-turn + 40 multi-turn + 20 one-conversation = 80 answers) found the expected keyword in 80/80 answers in both modes. **A keyword match only shows that the expected
fact appears in the answer**; it cannot show the whole answer is semantically right (an answer saying "not 24 days" still contains "24"). Keywords are matched as whole words, and the report lists the
single-turn answers so a person can read them.

### Real-model run with Ollama (`llama3.2:latest` + `nomic-embed-text:latest`; full report with setup, composition tables and every single-turn answer: `docs/experiment-results-real-model.md`)
Generated by the current runner: one unmeasured warm-up question first, whole-word keyword check, reported and estimated tokens kept apart.

| Reported by the Ollama server (average per LLM call unless stated) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Single-turn average input tokens (20 questions) | 503.9 | 184.4 | -63.4% |
| Single-turn total tokens (input + output) | 523.8 | 205.9 | -60.7% |
| Single-turn estimated cost / request (illustrative prices*) | 0.000282 | 0.000125 | -55.8% |
| Multi-turn input tokens (two 20-turn conversations) | 878.7 | 437.0 | -50.3% |
| Multi-turn total tokens | 899.5 | 455.0 | -49.4% |
| One 20-question conversation, total tokens | 17,748 | 9,490 | -46.5% |
| Seconds per question (single-turn) | 19.7 | 6.4 | -67.3% |
| Seconds per turn (multi-turn) | 21.3 | 14.3 | -33.0% |

Prompt composition (a different scale: the application's 4-characters-per-token **estimates**, so do not compare these rows with the reported rows above): retrieved context 521.7 -> 103.9 (-80.1%), whole
estimated prompt 633.1 -> 215.3 (-66.0%) for single questions; conversation history 457.9 -> 325.3 (-29.0%) in the multi-turn runs. The scale factor (reported / estimated) is 0.80-0.86, i.e. the model's
tokenizer counts about 80-86% of the 4-characters estimate for the same text - this is why the estimated context (521.7) can be larger than the reported total input (503.9).

What this run shows:
- **The savings are real and large with a real model:** about 63% fewer input tokens for single questions, about 50% in long conversations, about 47% over one 20-question conversation.
- **Output tokens barely change** (20.0 vs 21.5 single-turn, 20.8 vs 18.0 multi-turn): the answers are short either way, so `max-output-tokens` acts as a safety limit here, not as a saving. The savings come from the input side.
- **Ollama's embedding endpoint reports token usage:** the report's embedding tokens (12.0 per question) are labelled *reported*, so the daily budget uses real embedding numbers with this setup.
- **The three unsupported questions reached the model** (20 of 20 questions made an LLM call, in both pipelines): with `nomic-embed-text` they pass the `min-score` gate, and the model then refused them correctly
  ("I could not find that information...") in both modes. The offline provider refuses them without calling the chat model. The strict system prompt is the safety net with real embeddings; raising `AI_MIN_SCORE`
  might refuse them earlier, but that was not tested.
- **Quality:** the keyword check found the expected fact in 80/80 answers in both pipelines. That is a keyword check only; reading the single-turn answers in the report shows the optimized answers are sometimes shorter
  (for example the work-from-home answer drops "subject to business and manager approval"), which is the trade-off of sending less context.
- **Timings** depend on the machine (a local model on a laptop) and on what else is running, so use them as a rough indication; they were measured after a warm-up question.

\*Illustrative prices 0.0005 / 0.0015 per 1k input/output tokens - an example, not a provider quote. The app's own default prices are 0.0, so its real estimated cost is 0.

**Reading the offline result honestly**
- Savings are modest for single questions: the knowledge base is tiny (7 documents, 27 chunks), and the ~93-token system prompt is a fixed cost
  that neither mode can shrink. Context drops ~25% because overlapping chunks are merged and weak chunks are cut.
- Savings grow with conversation length: the baseline re-sends everything, so its history grows each turn, while the optimized
  history stays bounded (window + capped summary). The baseline has no ceiling; the optimized history never exceeds `max-history-tokens`.
- Output tokens are identical because the offline model quotes one sentence either way - the `max-output-tokens` cap is tested
  (`TokenLimitTest`) but cannot show a saving here. In the Ollama run below the output tokens also barely changed, so the cap is a safety limit here rather than a saving.
- Trade-offs: the summary is extractive (first words of each old exchange), so details from early turns are only partly remembered after the
  window moves on; aggressive thresholds (`min-score`, `relative-cutoff`) can drop a weakly-matching but needed chunk. Quality did not drop on these
  questions, but that set is small and was also used to tune the thresholds.

## Design decisions (short)
1. **Framework-free core.** The core business logic lives in plain Java classes, while Spring Boot handles dependency injection and exposes the REST API. This separation makes the core logic easier to test independently of the web layer.
2. **Own token-bucket rate limiter instead of Bucket4j.** Same algorithm, ~40 lines, testable with a fake clock, no dependency. (Bucket4j or
   Redis is the right swap for multi-instance deployments.)
3. **In-memory vector store.** Exact cosine search over a few dozen chunks is instant. The `VectorStore` interface is the seam for pgvector/Chroma.
4. **Offline provider as default.** The project runs and is testable with no key and no cost. Its embeddings are lexical (word matching),
   so retrieval for paraphrased questions is weaker than with real embeddings; `min-score` (0.30) and `relative-cutoff` (0.7) are tuned for it and must be re-tuned for other embeddings (with Ollama's `nomic-embed-text` a cut-off of 0.85 kept unrelated files out of the sources; the same 0.85 would make the offline mode lose correct answers - measured: 57/60 instead of 60/60 - so it is set per provider through `AI_RELATIVE_CUTOFF`).
5. **"Not found" without calling the LLM.** If no chunk passes the score gate, answer immediately: zero chat-model tokens (the question's embedding is still counted), no hallucination risk.
   The system prompt is a second line of defence, not the only one. (With Ollama's real embeddings the three unsupported test questions did pass the score gate and were refused by the model instead; see the real-model results.)
6. **Extractive summary, not an LLM summary.** A summarizing call costs tokens, the opposite of the goal. The `Summarizer` interface allows an LLM version.
7. **The daily budget counts all AI consumption and reserves before it spends - strictly.** Tokens = chat input + chat output + **embedding** tokens, and cost includes the embedding price
   (`UsageRecord.billableTokens()`). For every request the embedding is reserved against the budget **before** the embedding call is made. Before the chat call the app reserves the prompt's
   input tokens **plus the configured maximum output tokens** (`max-output-tokens`, with their cost), because the answer length is unknown until the model replies. A request is refused when
   used-so-far + reserved-by-other-running-requests + this reservation would exceed the budget; `BudgetGuard.reserve` is atomic per user, so simultaneous requests cannot spend the same remaining budget.
   When the call ends, `BudgetGuard.settle` records the **real** usage and releases the whole reservation in one locked step (reconciliation): the unused part of the output reservation goes straight back to
   the user, nothing is counted twice, and if anything fails the reservations are released (an embedding that was already spent is recorded as a `FAILED` request). Unsupported questions still cost their embedding.
   *Trade-off:* a user needs head-room for the worst case (input + max output) to ask a question, so with little budget left a request can be refused although the real answer would have been short;
   lower `max-output-tokens` to reduce that. *Honest limits:* the input count is an estimate made before the call (the model's tokenizer can differ slightly), and a server that ignores `max-output-tokens` could still overshoot.
   The budget is enforced per application instance (in memory).
8. **HTTP 402 for budget, 429 for rate.** They are separate controls, so a client can tell them apart.
9. **Identity = client IP by default.** The `X-User-Id` header is ignored unless `app.trust-user-id-header=true`, because a client could rotate ids to evade limits.
   Real deployments need authentication; behind a proxy configure forwarded headers so the IP is the real client.
10. **Reported vs estimated tokens are never mixed silently.** The embedding and chat clients read the `usage` the server returns (`usage.prompt_tokens`, else `usage.total_tokens`
    for embeddings; `prompt_tokens`/`completion_tokens` for chat). If the server sends none (or the offline provider is used) the application falls back to its own estimate and
    marks it (`embeddingTokensEstimated`, `chatTokensEstimated`; `tokenAccuracy` in `/api/usage`). The reservation made before an embedding call is always an estimate, because the real count does not exist yet. Ollama's `/v1/embeddings` does return `usage`, so with Ollama these numbers are reported, not estimated.
11. **Token counting is an estimate** (`CharTokenCounter`). Limits are enforced on the estimate; billing numbers use provider-reported usage when available.
    Put a real tokenizer behind `TokenCounter` for tighter limits.

## Known limitations
- Usage, budgets and reservations are in memory, so the budget is exact per application instance only (several instances need a shared store such as Redis) and resets on restart.
- Conversations, usage and vectors are in memory: lost on restart, single instance only. Conversations and rate-limit buckets are never expired.
- `UsageTracker` keeps daily and lifetime totals as running aggregates (exact, never trimmed within the day; whole days older than 7 days are dropped) plus only the 20 newest requests for display.
- `max-question-chars` / `@Size` both 1000; the UI is intentionally minimal.
- Knowledge base is loaded once at start-up; restart to re-index.
- Chunking assumes the supplied "title line + one rule per line" layout (it also splits long lines at sentence ends).

## Project layout
```
chatbot/
  pom.xml, application.yml (src/main/resources)
  docs/ (architecture, API examples, experiment results, config example)
  src/main/java/com/example/chatbot/{core,llm,config,web,experiment}
  src/main/resources/knowledge-base/   <- the supplied files (README + validation questions are excluded from indexing)
  src/test/java/...                    <- 18 test classes (95 tests)
```

## Tests (95)
| Class | Tests | Covers |
|---|---:|---|
| `RagRetrievalTest` | 3 | chunking, stored embeddings, right file retrieved |
| `KnownAnswerTest` | 6 | the 4 success-criteria questions + carry-forward/meal limit + usage in response |
| `UnsupportedQuestionTest` | 3 | no invented answers, LLM not called, no sources |
| `RateLimiterTest` | 3 | token bucket: 10 allowed then rejected, separate users, refill over time |
| `TokenLimitTest` | 5 | input, history, context, output limits; invalid messages |
| `CostBudgetTest` | 5 | configurable prices, token and cost budgets block the LLM call and are recorded, daily reset, usage totals |
| `BudgetAccountingTest` | 5 | embedding tokens count towards the daily budget, projected cost includes embedding cost, 20 concurrent requests cannot overspend, reservations are released |
| `UsageTrackerTest` | 7 | daily totals exact after thousands of requests, budget still blocks after >2,000 requests, only 20 recent requests kept for display, day rollover, old-day pruning, every status counted |
| `BudgetOutputReservationTest` | 7 | maximum output reserved before the call, reservation replaced by real usage, worst-case answers never exceed the day, 20 concurrent requests, output cost reserved, failed call releases everything |
| `EmbeddingBudgetTest` | 8 | embedding reserved before it is made; supported, unsupported, repeated-unsupported, nearly-exhausted and exhausted budgets; failed embedding / failed chat call leave no reservation; no double counting |
| `EmbeddingUsageTest` | 3 | reported embedding usage kept and labelled, missing usage -> labelled estimate, reported vs estimated chat usage |
| `OpenAiEmbeddingModelTest` | 7 | against a fake local server: actual usage parsed, `total_tokens` fallback, missing usage, HTTP error (no body leak), malformed/short response, unreachable server |
| `OpenAiChatClientTest` | 5 | usage parsed, missing usage flagged, configurable max-tokens parameter, HTTP error, unreachable server |
| `ExperimentRunnerTest` | 4 | same questions/docs/chunks in both pipelines, consistent totals, report explains scales and keyword limits, whole-word keyword matching |
| `ConversationMemoryTest` | 12 | window + summary, bounded history, follow-up question resolution, owner-only access |
| `ContextOptimizationTest` | 4 | duplicate removal, overlap merge, low-score filtering, optimized < baseline |
| `ChatControllerTest` | 6 | HTTP status codes, JSON shape, validation, 402 budget response, usage endpoint |
| `RateLimitFilterTest` | 2 | HTTP 429 + `Retry-After`, other clients/endpoints unaffected |

Run them with `mvn clean test`.
