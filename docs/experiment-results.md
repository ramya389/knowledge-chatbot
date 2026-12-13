# Baseline vs optimized - experiment results (offline model)

Offline provider (no real model): every token number below is an estimate. Full run.
Illustrative prices: 0.0005 per 1k input tokens, 0.0015 per 1k output tokens (not a provider quote).
Retrieval: min-score 0.30, relative cut-off 0.70 (optimized only).

## How to read the token numbers (two different scales)

- **Input / Output / Total** are the application's own estimates (about 4 characters per token), because the offline model has no tokenizer.
- **Estimated** tokens (system prompt, retrieved context, history, question) are always counted by the application at about 4 characters per token. They show how the prompt is *composed*. Because this is a different scale from the reported input, the parts are **not** a subset of the reported input and may add up to more or less than it; the "reported / estimated" row shows that scale difference.

## Experiment setup

Identical in both pipelines: 7 knowledge-base documents (baseline 27 chunks, optimized 27 chunks), the same 20 validation questions in the same order, same chat model, same embedding model, same prompt template, temperature 0.

Intended differences (everything not listed is the same):

| Setting | Baseline | Optimized |
|---|---|---|
| Chunks retrieved (top-K) | 10 | 5 |
| De-duplicate + merge overlapping chunks | false | true |
| Relative relevance cut-off | false | true |
| Context token cap | unlimited | 1500 |
| History | whole conversation | 5-exchange window + summary |
| History token cap | unlimited | 1200 |
| Input token cap | unlimited | 4000 |
| Output token cap | 1000 | 500 |

Reproducibility: question order and settings are fixed and the temperature is 0, but a model server can still give slightly different words between runs, and seconds depend on the machine and what else is running; re-running gives close, not identical, numbers.

## A. Single-turn: 20 questions, each in a new conversation

| Estimated (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 198.6 | 176.8 | -11.0% |
| Output tokens | 25.2 | 25.2 | +0.0% |
| Total tokens (input + output) | 223.8 | 202.0 | -9.8% |
| Estimated cost / request | 0.000137 | 0.000126 | -8.0% |
| Embedding tokens / question (ESTIMATED) | 12.5 | 12.5 | +0.0% |
| LLM calls (of 20 questions) | 17 | 17 | |

**Prompt composition for A (ESTIMATED, 4 chars/token)**

| Estimated tokens (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| System prompt | 93.0 | 93.0 | +0.0% |
| Retrieved context | 86.6 | 64.8 | -25.2% |
| Conversation history | 0.0 | 0.0 | n/a |
| Question | 19.0 | 19.0 | +0.0% |
| **Estimated prompt total (sum of the four rows above)** | 198.6 | 176.8 | -11.0% |
| Reported input / estimated total (scale factor) | 1.00 | 1.00 | |

## B. Multi-turn conversations

| Estimated (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 635.2 | 510.0 | -19.7% |
| Output tokens | 24.7 | 24.7 | +0.0% |
| Total tokens (input + output) | 659.9 | 534.7 | -19.0% |
| Estimated cost / request | 0.000355 | 0.000292 | -17.6% |

**Prompt composition for B (ESTIMATED, 4 chars/token)**

| Estimated tokens (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| System prompt | 93.0 | 93.0 | +0.0% |
| Retrieved context | 86.6 | 64.5 | -25.5% |
| Conversation history | 436.7 | 333.6 | -23.6% |
| Question | 19.0 | 19.0 | +0.0% |
| **Estimated prompt total (sum of the four rows above)** | 635.2 | 510.0 | -19.7% |
| Reported input / estimated total (scale factor) | 1.00 | 1.00 | |

## C. All 20 validation questions in one conversation (totals, estimated)

| Metric | Baseline | Optimized | Change |
|---|---:|---:|---:|
| LLM calls | 17 | 17 | |
| Input tokens | 9301 | 8147 | -12.4% |
| Output tokens | 429 | 429 | +0.0% |
| **Total tokens** | **9730** | **8576** | **-11.9%** |
| Estimated cost (whole conversation) | 0.005299 | 0.004724 | -10.9% |

## D. Automated answer check (keyword match only)

| | Baseline | Optimized |
|---|---:|---:|
| Answers containing the expected fact | 80 / 80 | 80 / 80 |

**This is a keyword check, not a correctness proof.** It only looks for the expected fact (or a short keyword, matched as a whole word) in the answer. It cannot tell whether the rest of the answer is right, contradicts itself, or merely repeats the keyword (for example an answer that says "not 24 days" still contains "24"). A pass therefore means "the expected fact appears", not "the answer is semantically correct". The single-turn answers are listed below so a person can read and judge them.

### Single-turn answers for manual review

| # | Question | Expected fact | Baseline answer | Optimized answer |
|---:|---|---|---|---|
| 1 | How many annual leave days are provided each year? | 24 working days | [keyword found] Eligible employees receive 24 working days of annual leave per calendar year. | [keyword found] Eligible employees receive 24 working days of annual leave per calendar year. |
| 2 | How many annual leave days can be carried forward? | 5 unused | [keyword found] Up to 5 unused annual leave days may be carried into the following calendar year. | [keyword found] Up to 5 unused annual leave days may be carried into the following calendar year. |
| 3 | How many sick leave days are provided? | 12 working days | [keyword found] Eligible employees receive 12 working days of sick leave per calendar year. | [keyword found] Eligible employees receive 12 working days of sick leave per calendar year. |
| 4 | How many work-from-home days are allowed per week? | 2 working days | [keyword found] Eligible employees may work from home up to 2 working days per week, subject to business and manager approval. | [keyword found] Eligible employees may work from home up to 2 working days per week, subject to business and manager approval. |
| 5 | What are the WFH core hours? | 10:00 AM | [keyword found] Employees working remotely should remain available during core hours from 10:00 AM to 5:00 PM local time. | [keyword found] Employees working remotely should remain available during core hours from 10:00 AM to 5:00 PM local time. |
| 6 | What is the domestic hotel reimbursement limit? | 6,000 | [keyword found] Up to INR 6,000 per night, excluding applicable taxes, for eligible domestic business travel. | [keyword found] Up to INR 6,000 per night, excluding applicable taxes, for eligible domestic business travel. |
| 7 | What is the domestic meal reimbursement limit? | 1,200 | [keyword found] Up to INR 1,200 per day for eligible domestic business travel. | [keyword found] Up to INR 1,200 per day for eligible domestic business travel. |
| 8 | How soon should travel expenses normally be submitted? | 10 calendar days | [keyword found] Travel expenses should normally be submitted within 10 calendar days after completion of the trip. | [keyword found] Travel expenses should normally be submitted within 10 calendar days after completion of the trip. |
| 9 | How quickly should IT acknowledge a standard ticket? | 1 business day | [keyword found] IT support should acknowledge a standard support ticket within 1 business day. | [keyword found] IT support should acknowledge a standard support ticket within 1 business day. |
| 10 | What should an employee do during a critical IT incident? | emergency IT support channel | [keyword found] Critical incidents should be reported immediately through the emergency IT support channel and a support ticket should also be created. | [keyword found] Critical incidents should be reported immediately through the emergency IT support channel and a support ticket should also be created. |
| 11 | Does IT ever ask for an employee password? | never ask | [keyword found] IT support will never ask an employee to disclose their password. | [keyword found] IT support will never ask an employee to disclose their password. |
| 12 | Who is covered by group health insurance? | full-time | [keyword found] Eligible full-time employees are covered under the company group health insurance program, subject to the plan terms. | [keyword found] Eligible full-time employees are covered under the company group health insurance program, subject to the plan terms. |
| 13 | Is learning or certification reimbursement available? | learning programs | [keyword found] Eligible employees may request reimbursement for approved learning programs or professional certifications, subject to the applicable approval process. | [keyword found] Eligible employees may request reimbursement for approved learning programs or professional certifications, subject to the applicable approval process. |
| 14 | How quickly should an expense claim normally be submitted? | 10 calendar days | [keyword found] Expense claims should normally be submitted within 10 calendar days of the expense or business trip completion. | [keyword found] Expense claims should normally be submitted within 10 calendar days of the expense or business trip completion. |
| 15 | Are personal expenses generally reimbursable? | not reimbursable | [keyword found] Personal expenses are generally not reimbursable unless a documented exception applies. | [keyword found] Personal expenses are generally not reimbursable unless a documented exception applies. |
| 16 | What should I do if I receive a phishing message? | phishing | [keyword found] Suspected phishing messages should be reported immediately through the approved security reporting channel. | [keyword found] Suspected phishing messages should be reported immediately through the approved security reporting channel. |
| 17 | Can confidential company information be pasted into an external AI service? | must not be pasted | [keyword found] Confidential company information must not be pasted into external AI services unless the service and use case have been approved. | [keyword found] Confidential company information must not be pasted into external AI services unless the service and use case have been approved. |
| 18 | What is the CEO's salary? | I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. |
| 19 | What is the company's current revenue? | I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. |
| 20 | How many employees does the company have? | I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. |

Baseline = top-10 chunks, no de-duplication, no relevance cut-off, full conversation re-sent every turn, no input limit.
Optimized = top-5 chunks, overlap de-duplication + merge, relative cut-off, context cap 1500, 5-exchange window + summary, history cap 1200, input cap 4000.
