# API examples

All examples assume `http://localhost:8080`.

## Ask a question
```bash
curl -s -X POST localhost:8080/api/chat -H 'Content-Type: application/json' \
  -d '{"conversationId":"abc123","message":"How many annual leave days do I get?"}'
```
```json
{
  "conversationId": "abc123",
  "answer": "Eligible employees receive 24 working days of annual leave per calendar year.",
  "sources": ["Leave_Policy.txt"],
  "usage": {"inputTokens": 186, "outputTokens": 20, "totalTokens": 206, "estimatedCost": 0.0,
            "systemTokens": 93, "contextTokens": 77, "historyTokens": 0, "questionTokens": 16,
            "embeddingTokens": 9, "chatTokensEstimated": true, "embeddingTokensEstimated": true},
  "blocked": false,
  "blockReason": null
}
```
`conversationId` is optional - omit it to start a new conversation; the response contains the new id.
(Real output of the offline provider; `estimatedCost` is 0.0 until you configure prices.)

How to read `usage`: `inputTokens`, `outputTokens`, `totalTokens` and `embeddingTokens` are the numbers the model/embedding server **reported**,
unless `chatTokensEstimated` / `embeddingTokensEstimated` is `true` - then they are the application's own estimate (4 characters per token). The offline provider always estimates;
with Ollama or another server that sends `usage` they are `false`. `systemTokens`, `contextTokens`, `historyTokens`, `questionTokens` are **always estimates** of the prompt parts
(a different scale from the reported `inputTokens`, so they need not add up to it).

## Unsupported question (model is not called, zero tokens)
```bash
curl -s -X POST localhost:8080/api/chat -H 'Content-Type: application/json' -d '{"message":"What is the CEO salary?"}'
```
```json
{"conversationId":"7f3c...","answer":"I could not find that information in the available knowledge base.",
 "sources":[],"usage":{"inputTokens":0,"outputTokens":0,"totalTokens":0,"estimatedCost":0.0,
 "systemTokens":0,"contextTokens":0,"historyTokens":0,"questionTokens":0},"blocked":false,"blockReason":null}
```

## Conversations
```bash
curl -s -X POST   localhost:8080/api/conversations            # 201 {"conversationId":"..."}
curl -s            localhost:8080/api/conversations/abc123    # transcript + summary of older messages
curl -s -X DELETE  localhost:8080/api/conversations/abc123    # 204, conversation cleared
```

## Usage
```bash
curl -s localhost:8080/api/usage
```
```json
{
  "requests": 2, "llmCalls": 1, "noContextAnswers": 1, "blockedRequests": 0, "failedRequests": 0,
  "inputTokens": 186, "outputTokens": 20, "totalTokens": 206, "estimatedCost": 0.0,
  "inputBreakdown": {"systemTokens": 93, "contextTokens": 77, "historyTokens": 0, "questionTokens": 16, "embeddingTokens": 15},
  "tokenAccuracy": {"chatCallsReported": 0, "chatCallsEstimated": 1, "embeddingTokensReported": 0, "embeddingTokensEstimated": 15},
  "averagesPerLlmCall": {"inputTokens": 186.0, "outputTokens": 20.0, "totalTokens": 206.0, "estimatedCost": 0.0},
  "today": {"tokens": 221, "estimatedCost": 0.0, "requests": 2, "blockedRequests": 0},
  "recent": [ {"time": "...", "conversationId": "...", "status": "NO_CONTEXT", "...": "..."}, {"status": "ANSWERED", "...": "..."} ]
}
```
(Real output of the offline provider after one answered and one unsupported question.) `recent` lists the last 20 requests, newest first; `status` is `ANSWERED`, `NO_CONTEXT`,
`BLOCKED_BUDGET` or `FAILED` (the question was embedded but the chat call failed).
`today.tokens` is what counts against the daily budget: chat input + chat output + **embedding** tokens (221 = 186 + 20 + 15).
`inputBreakdown` prompt parts are estimates; `tokenAccuracy` says how many chat calls / embedding tokens were server-reported vs estimated.

## Error / limit responses
| Situation | HTTP | Body |
|---|---|---|
| More than 10 requests/minute from one client | 429 + `Retry-After` | `{"error":"RATE_LIMITED",...}` |
| Daily token/cost budget reached | 402 | normal chat body with `"blocked":true`, `"blockReason":"DAILY_TOKEN_BUDGET_REACHED"` and an explanatory `answer` |
| Blank/too long message, bad conversationId | 400 | `{"error":"INVALID_REQUEST",...}` |
| Unknown (or someone else's) conversation | 404 | `{"error":"NOT_FOUND",...}` |
| LLM provider failure | 502 | `{"error":"AI_UNAVAILABLE",...}` |
