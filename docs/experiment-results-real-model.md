# Baseline vs optimized - experiment results (real model)

Model: `llama3.2:latest`, embeddings: `nomic-embed-text:latest`. Full run.
Illustrative prices: 0.0005 per 1k input tokens, 0.0015 per 1k output tokens (not a provider quote).
Retrieval: min-score 0.30, relative cut-off 0.85 (optimized only).

## How to read the token numbers (two different scales)

- **Reported** tokens (Input, Output, Total, cost) are counted by the model server with the model's own tokenizer. Total = reported input + reported output.
- **Estimated** tokens (system prompt, retrieved context, history, question) are always counted by the application at about 4 characters per token. They show how the prompt is *composed*. Because this is a different scale from the reported input, the parts are **not** a subset of the reported input and may add up to more or less than it; the "reported / estimated" row shows that scale difference.

## Experiment setup

Identical in both pipelines: 7 knowledge-base documents (baseline 27 chunks, optimized 27 chunks), the same 20 validation questions in the same order, same chat model, same embedding model, same prompt template, temperature 0, one unmeasured warm-up question first so neither pipeline pays the model start-up time.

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

| Reported (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 503.9 | 184.4 | -63.4% |
| Output tokens | 20.0 | 21.5 | +7.5% |
| Total tokens (input + output) | 523.8 | 205.9 | -60.7% |
| Estimated cost / request | 0.000282 | 0.000125 | -55.8% |
| Embedding tokens / question (reported) | 12.0 | 12.0 | +0.0% |
| Seconds per question | 19.7 | 6.4 | -67.3% |
| LLM calls (of 20 questions) | 20 | 20 | |

**Prompt composition for A (ESTIMATED, 4 chars/token)**

| Estimated tokens (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| System prompt | 93.0 | 93.0 | +0.0% |
| Retrieved context | 521.7 | 103.9 | -80.1% |
| Conversation history | 0.0 | 0.0 | n/a |
| Question | 18.5 | 18.5 | +0.0% |
| **Estimated prompt total (sum of the four rows above)** | 633.1 | 215.3 | -66.0% |
| Reported input / estimated total (scale factor) | 0.80 | 0.86 | |

A factor below 1.00 means the model's tokenizer counted fewer tokens than the 4-characters-per-token estimate for the same text; that is why estimated context can look larger than the reported input. Compare rows with rows of the same scale only.

## B. Multi-turn conversations

| Reported (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| Input tokens | 878.7 | 437.0 | -50.3% |
| Output tokens | 20.8 | 18.0 | -13.1% |
| Total tokens (input + output) | 899.5 | 455.0 | -49.4% |
| Estimated cost / request | 0.000471 | 0.000246 | -47.8% |
| Seconds per turn | 21.3 | 14.3 | -33.0% |

**Prompt composition for B (ESTIMATED, 4 chars/token)**

| Estimated tokens (average per LLM call) | Baseline | Optimized | Change |
|---|---:|---:|---:|
| System prompt | 93.0 | 93.0 | +0.0% |
| Retrieved context | 525.3 | 81.7 | -84.5% |
| Conversation history | 457.9 | 325.3 | -29.0% |
| Question | 19.0 | 19.0 | +0.0% |
| **Estimated prompt total (sum of the four rows above)** | 1095.1 | 518.9 | -52.6% |
| Reported input / estimated total (scale factor) | 0.80 | 0.84 | |

A factor below 1.00 means the model's tokenizer counted fewer tokens than the 4-characters-per-token estimate for the same text; that is why estimated context can look larger than the reported input. Compare rows with rows of the same scale only.

## C. All 20 validation questions in one conversation (totals, reported)

| Metric | Baseline | Optimized | Change |
|---|---:|---:|---:|
| LLM calls | 20 | 20 | |
| Input tokens | 17361 | 9134 | -47.4% |
| Output tokens | 387 | 356 | -8.0% |
| **Total tokens** | **17748** | **9490** | **-46.5%** |
| Estimated cost (whole conversation) | 0.009265 | 0.005106 | -44.9% |

## D. Automated answer check (keyword match only)

| | Baseline | Optimized |
|---|---:|---:|
| Answers containing the expected fact | 80 / 80 | 80 / 80 |

**This is a keyword check, not a correctness proof.** It only looks for the expected fact (or a short keyword, matched as a whole word) in the answer. It cannot tell whether the rest of the answer is right, contradicts itself, or merely repeats the keyword (for example an answer that says "not 24 days" still contains "24"). A pass therefore means "the expected fact appears", not "the answer is semantically correct". The single-turn answers are listed below so a person can read and judge them.

### Single-turn answers for manual review

| # | Question | Expected fact | Baseline answer | Optimized answer |
|---:|---|---|---|---|
| 1 | How many annual leave days are provided each year? | 24 working days | [keyword found] Eligible employees receive 24 working days of annual leave per calendar year. | [keyword found] Eligible employees receive 24 working days of annual leave per calendar year. |
| 2 | How many annual leave days can be carried forward? | 5 unused | [keyword found] According to the Leave Policy, up to 5 unused annual leave days may be carried into the following calendar year. | [keyword found] Up to 5 unused annual leave days may be carried into the following calendar year. |
| 3 | How many sick leave days are provided? | 12 working days | [keyword found] Eligible employees receive 12 working days of sick leave per calendar year. | [keyword found] Eligible employees receive 12 working days of sick leave per calendar year. |
| 4 | How many work-from-home days are allowed per week? | 2 working days | [keyword found] Eligible employees may work from home up to 2 working days per week, subject to business and manager approval. | [keyword found] Eligible employees may work from home up to 2 working days per week. |
| 5 | What are the WFH core hours? | 10:00 AM | [keyword found] Employees working remotely should remain available during core hours from 10:00 AM to 5:00 PM local time. | [keyword found] The WFH core hours are from 10:00 AM to 5:00 PM local time. |
| 6 | What is the domestic hotel reimbursement limit? | 6,000 | [keyword found] The domestic hotel reimbursement limit is up to INR 6,000 per night, excluding applicable taxes, for eligible domestic business travel. | [keyword found] The domestic hotel reimbursement limit is up to INR 6,000 per night, excluding applicable taxes, for eligible domestic business travel. |
| 7 | What is the domestic meal reimbursement limit? | 1,200 | [keyword found] The domestic meal reimbursement limit is up to INR 1,200 per day for eligible domestic business travel. | [keyword found] The domestic meal reimbursement limit is up to INR 1,200 per day for eligible domestic business travel. |
| 8 | How soon should travel expenses normally be submitted? | 10 calendar days | [keyword found] Travel expenses should normally be submitted within 10 calendar days after completion of the trip. | [keyword found] Travel expenses should normally be submitted within 10 calendar days after completion of the trip. |
| 9 | How quickly should IT acknowledge a standard ticket? | 1 business day | [keyword found] IT support should acknowledge a standard support ticket within 1 business day. | [keyword found] IT should acknowledge a standard support ticket within 1 business day. |
| 10 | What should an employee do during a critical IT incident? | emergency IT support channel | [keyword found] An employee should report the critical incident immediately through the emergency IT support channel and create a support ticket. | [keyword found] An employee should report the critical incident immediately through the emergency IT support channel and create a support ticket. |
| 11 | Does IT ever ask for an employee password? | never ask | [keyword found] No, IT support will never ask an employee to disclose their password, as stated in the IT_Support_Policy.txt. | [keyword found] No, IT support will never ask an employee to disclose their password. According to the policy, IT support will never ask for an employee's password. This is exp... |
| 12 | Who is covered by group health insurance? | full-time | [keyword found] Full-time employees are eligible for the company group health insurance program. | [keyword found] Eligible full-time employees are covered under the company group health insurance program. |
| 13 | Is learning or certification reimbursement available? | learning programs | [keyword found] Yes, eligible employees may request reimbursement for approved learning programs or professional certifications, subject to the applicable approval process. | [keyword found] Yes, learning or certification reimbursement is available for eligible employees. Eligible employees may request reimbursement for approved learning programs or... |
| 14 | How quickly should an expense claim normally be submitted? | 10 calendar days | [keyword found] Expense claims should normally be submitted within 10 calendar days of the expense or business trip completion. | [keyword found] Expense claims should normally be submitted within 10 calendar days of the expense or business trip completion. |
| 15 | Are personal expenses generally reimbursable? | not reimbursable | [keyword found] No, personal expenses are generally not reimbursable unless a documented exception applies. | [keyword found] No, personal expenses are generally not reimbursable unless a documented exception applies. |
| 16 | What should I do if I receive a phishing message? | phishing | [keyword found] According to the Security Awareness Policy, you should report the phishing message immediately through the approved security reporting channel. | [keyword found] If you receive a phishing message, report it immediately through the approved security reporting channel. This will help our security team investigate and take ... |
| 17 | Can confidential company information be pasted into an external AI service? | must not be pasted | [keyword found] No, confidential company information must not be pasted into external AI services unless the service and use case have been approved. | [keyword found] No, confidential company information cannot be pasted into an external AI service unless the service and use case have been approved. |
| 18 | What is the CEO's salary? | I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. |
| 19 | What is the company's current revenue? | I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. |
| 20 | How many employees does the company have? | I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. | [keyword found] I could not find that information in the available knowledge base. |

Baseline = top-10 chunks, no de-duplication, no relevance cut-off, full conversation re-sent every turn, no input limit.
Optimized = top-5 chunks, overlap de-duplication + merge, relative cut-off, context cap 1500, 5-exchange window + summary, history cap 1200, input cap 4000.
