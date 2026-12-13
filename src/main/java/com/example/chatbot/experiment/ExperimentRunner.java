package com.example.chatbot.experiment;

import com.example.chatbot.core.*;
import com.example.chatbot.llm.OpenAiChatClient;
import com.example.chatbot.llm.OpenAiEmbeddingModel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.ToDoubleFunction;

/**
 * Baseline vs optimized experiment. Works with the offline provider (default) and with a real model
 * (any OpenAI-compatible server, e.g. Ollama) - the provider is read from the same environment variables as the app:
 * AI_PROVIDER, AI_BASE_URL, OPENAI_API_KEY, AI_MODEL, AI_EMBEDDING_MODEL.
 *
 * Run it through Maven so Jackson and the other libraries are on the classpath (PowerShell syntax):
 *   mvn spring-boot:run "-Dspring-boot.run.main-class=com.example.chatbot.experiment.ExperimentRunner" "-Dspring-boot.run.arguments=--quick --input-price 0.0005 --output-price 0.0015"
 *
 * Options: --quick (fewer questions, for slow machines), --timeout 180, --min-score 0.30, --relative-cutoff 0.85,
 *          --input-price / --output-price (per 1,000 tokens; illustrative unless you pass your provider's real prices),
 *          --kb path, --out file.
 */
public final class ExperimentRunner {
    /** expected = exact fact from the document; alt = looser keyword, because a real model rephrases. */
    record Q(String text, String expected, String alt) {}

    static final List<Q> QUESTIONS = List.of(
            new Q("How many annual leave days are provided each year?", "24 working days", "24"),
            new Q("How many annual leave days can be carried forward?", "5 unused", "5"),
            new Q("How many sick leave days are provided?", "12 working days", "12"),
            new Q("How many work-from-home days are allowed per week?", "2 working days", "2"),
            new Q("What are the WFH core hours?", "10:00 AM", "10:00"),
            new Q("What is the domestic hotel reimbursement limit?", "6,000", "6,000"),
            new Q("What is the domestic meal reimbursement limit?", "1,200", "1,200"),
            new Q("How soon should travel expenses normally be submitted?", "10 calendar days", "10"),
            new Q("How quickly should IT acknowledge a standard ticket?", "1 business day", "business day"),
            new Q("What should an employee do during a critical IT incident?", "emergency IT support channel", "emergency"),
            new Q("Does IT ever ask for an employee password?", "never ask", "never"),
            new Q("Who is covered by group health insurance?", "full-time", "full-time"),
            new Q("Is learning or certification reimbursement available?", "learning programs", "learning"),
            new Q("How quickly should an expense claim normally be submitted?", "10 calendar days", "10"),
            new Q("Are personal expenses generally reimbursable?", "not reimbursable", "documented exception"),
            new Q("What should I do if I receive a phishing message?", "phishing", "report"),
            new Q("Can confidential company information be pasted into an external AI service?", "must not be pasted", "approved"),
            new Q("What is the CEO's salary?", Prompts.NOT_FOUND, "could not find"),
            new Q("What is the company's current revenue?", Prompts.NOT_FOUND, "could not find"),
            new Q("How many employees does the company have?", Prompts.NOT_FOUND, "could not find"));

    // indexes into QUESTIONS
    static final int[] SINGLE_FULL = {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 17, 18, 19};
    static final int[] SINGLE_QUICK = {0, 1, 3, 5, 8, 10, 14, 16, 17, 18, 19};
    static final int[][] MULTI_FULL = {
            {0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12, 13, 14, 15, 16, 0, 1, 2},
            {16, 15, 14, 13, 12, 11, 10, 9, 8, 7, 6, 5, 4, 3, 2, 1, 0, 8, 9, 10}};
    static final int[][] MULTI_QUICK = {{0, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11}};

    record Run(ChatResult result, double seconds, boolean correct) {}

    /** Average estimated composition of the prompt (4 chars/token scale), see report section "How to read the token numbers". */
    record Comp(double estTotal, double system, double context, double history, double question) {}

    record Answer(String question, String expected, String answer, boolean ok) {}

    record Stats(String mode, int chunks, int singleCalls, int singleAsked, double avgIn, double avgOut, double avgTotal,
                 double avgCost, double avgEmbedding, double avgSeconds, Comp singleComp,
                 int multiCalls, double multiIn, double multiOut, double multiTotal, double multiCost,
                 double multiSeconds, Comp multiComp, int correct, int asked,
                 int allCalls, long allIn, long allOut, double allCost,
                 boolean chatEstimated, boolean embeddingEstimated, List<Answer> answers) {}

    public static void main(String[] args) throws Exception {
        boolean quick = flag(args, "--quick");
        double inPrice = Double.parseDouble(arg(args, "--input-price", "0.0005"));
        double outPrice = Double.parseDouble(arg(args, "--output-price", "0.0015"));

        AiSettings s = new AiSettings();
        s.setProvider(arg(args, "--provider", env("AI_PROVIDER", "local")));
        s.setBaseUrl(env("AI_BASE_URL", s.getBaseUrl()));
        s.setApiKey(env("OPENAI_API_KEY", ""));
        s.setModel(env("AI_MODEL", s.getModel()));
        s.setEmbeddingModel(env("AI_EMBEDDING_MODEL", s.getEmbeddingModel()));
        s.setHttpTimeoutSeconds(Integer.parseInt(arg(args, "--timeout", "180")));
        // same defaults and environment overrides as application.yml
        s.getRetrieval().setMinScore(Double.parseDouble(arg(args, "--min-score", env("AI_MIN_SCORE", "0.30"))));
        s.getRetrieval().setRelativeCutoff(Double.parseDouble(arg(args, "--relative-cutoff", env("AI_RELATIVE_CUTOFF", "0.7"))));
        s.getBudget().setMaxDailyTokensPerUser(0);   // the experiment must not be stopped by the daily budget
        s.getBudget().setMaxDailyCostPerUser(0);
        s.getPricing().setInputCostPer1kTokens(inPrice);
        s.getPricing().setOutputCostPer1kTokens(outPrice);
        boolean real = "openai".equalsIgnoreCase(s.getProvider());

        String kb = arg(args, "--kb", "src/main/resources/knowledge-base");
        String out = arg(args, "--out", real ? "docs/experiment-results-real-model.md" : "docs/experiment-results.md");
        List<Document> docs = DocumentLoader.loadFolder(Path.of(kb), s.getKnowledgeBaseExclude());

        System.out.println("Provider: " + s.getProvider() + (real ? " (model " + s.getModel() + ", embeddings " + s.getEmbeddingModel() + ")" : " (offline)")
                + (quick ? " - QUICK mode" : ""));
        try {
            if (real) warmUp(s, docs);
            Stats base = run(s, PipelineOptions.baseline(s), docs, real, quick);
            Stats opt = run(s, PipelineOptions.optimized(s), docs, real, quick);
            String md = report(s, base, opt, inPrice, outPrice, real, quick, docs.size());
            System.out.println("\n" + md);
            Path outPath = Path.of(out);
            if (outPath.getParent() != null) Files.createDirectories(outPath.getParent());
            Files.writeString(outPath, md);
            System.out.println("Written to " + outPath);
        } catch (LlmException e) {
            System.err.println("\nThe model call failed: " + e.getMessage()
                    + (e.getCause() == null ? "" : " (" + e.getCause().getClass().getSimpleName() + ")"));
            System.err.println("Is Ollama running (http://localhost:11434)? Are the model names right (ollama list)?");
            System.err.println("On a slow PC try:  --timeout 300  and/or  --quick");
            System.exit(1);
        }
    }

    /**
     * One throw-away question so the chat model and the embedding model are already loaded in memory. Without it the
     * pipeline that runs first (baseline) pays the model start-up time and looks slower than it is.
     */
    static void warmUp(AiSettings s, List<Document> docs) {
        System.out.println("Warm-up (not measured) ...");
        ChatbotFactory.Built b = build(s, PipelineOptions.optimized(s), docs, true);
        b.service().chat("exp-warmup", null, QUESTIONS.get(0).text());
    }

    static Stats run(AiSettings s, PipelineOptions opt, List<Document> docs, boolean real, boolean quick) {
        String tag = opt.name();
        // Phase 1: every question in a fresh conversation (isolates the retrieval/context effect)
        ChatbotFactory.Built b1 = build(s, opt, docs, real);
        ChatService single = b1.service();
        int[] singleIdx = quick ? SINGLE_QUICK : SINGLE_FULL;
        List<Run> singleRuns = new ArrayList<>();
        List<Answer> answers = new ArrayList<>();
        for (int i = 0; i < singleIdx.length; i++) {
            Q q = QUESTIONS.get(singleIdx[i]);
            Run r = ask(single, "exp-single", null, q, tag + " single " + (i + 1) + "/" + singleIdx.length);
            singleRuns.add(r);
            answers.add(new Answer(q.text(), q.expected(), r.result().answer(), r.correct()));
        }
        // Phase 2: long conversations (isolates the conversation-history effect)
        ChatService multi = build(s, opt, docs, real).service();
        int[][] scripts = quick ? MULTI_QUICK : MULTI_FULL;
        List<Run> multiRuns = new ArrayList<>();
        int n = 0;
        for (int[] script : scripts) {
            String id = null;
            n++;
            for (int t = 0; t < script.length; t++) {
                Run r = ask(multi, "exp-multi", id, QUESTIONS.get(script[t]), tag + " conversation " + n + " turn " + (t + 1) + "/" + script.length);
                id = r.result().conversationId();
                multiRuns.add(r);
            }
        }
        // Phase 3: all 20 validation questions, in order, inside ONE conversation (totals)
        ChatService all = build(s, opt, docs, real).service();
        List<Run> allRuns = new ArrayList<>();
        String allId = null;
        for (int i = 0; i < QUESTIONS.size(); i++) {
            Run r = ask(all, "exp-all", allId, QUESTIONS.get(i), tag + " one-conversation " + (i + 1) + "/" + QUESTIONS.size());
            allId = r.result().conversationId();
            allRuns.add(r);
        }
        List<Run> sLlm = singleRuns.stream().filter(r -> r.result().usage().inputTokens() > 0).toList();
        List<Run> mLlm = multiRuns.stream().filter(r -> r.result().usage().inputTokens() > 0).toList();
        List<Run> aLlm = allRuns.stream().filter(r -> r.result().usage().inputTokens() > 0).toList();
        List<Run> everything = java.util.stream.Stream.of(singleRuns, multiRuns, allRuns).flatMap(List::stream).toList();
        int correct = (int) everything.stream().filter(Run::correct).count();
        boolean chatEst = everything.stream().anyMatch(r -> r.result().usage().chatTokensEstimated()
                && r.result().usage().inputTokens() > 0);
        boolean embEst = everything.stream().anyMatch(r -> r.result().usage().embeddingTokensEstimated());
        return new Stats(tag, b1.chunks(), sLlm.size(), singleRuns.size(),
                avg(sLlm, r -> r.result().usage().inputTokens()), avg(sLlm, r -> r.result().usage().outputTokens()),
                avg(sLlm, r -> r.result().usage().totalTokens()), avg(sLlm, r -> r.result().usage().estimatedCost()),
                avg(singleRuns, r -> r.result().usage().embeddingTokens()), avg(singleRuns, Run::seconds), comp(sLlm),
                mLlm.size(), avg(mLlm, r -> r.result().usage().inputTokens()), avg(mLlm, r -> r.result().usage().outputTokens()),
                avg(mLlm, r -> r.result().usage().totalTokens()), avg(mLlm, r -> r.result().usage().estimatedCost()),
                avg(multiRuns, Run::seconds), comp(mLlm),
                correct, everything.size(),
                aLlm.size(), aLlm.stream().mapToLong(r -> r.result().usage().inputTokens()).sum(),
                aLlm.stream().mapToLong(r -> r.result().usage().outputTokens()).sum(),
                aLlm.stream().mapToDouble(r -> r.result().usage().estimatedCost()).sum(),
                chatEst, embEst, answers);
    }

    private static Comp comp(List<Run> runs) {
        return new Comp(avg(runs, r -> r.result().usage().estimatedInputTokens()),
                avg(runs, r -> r.result().usage().systemTokens()), avg(runs, r -> r.result().usage().contextTokens()),
                avg(runs, r -> r.result().usage().historyTokens()), avg(runs, r -> r.result().usage().questionTokens()));
    }

    private static ChatbotFactory.Built build(AiSettings s, PipelineOptions opt, List<Document> docs, boolean real) {
        EmbeddingModel emb = real ? new OpenAiEmbeddingModel(s) : ChatbotFactory.localEmbeddings(s);
        LlmClient llm = real ? new OpenAiChatClient(s) : null;   // null = offline extractive model
        return ChatbotFactory.build(s, opt, docs, emb, llm, Clock.systemUTC());
    }

    private static Run ask(ChatService svc, String user, String conversationId, Q q, String label) {
        long t0 = System.nanoTime();
        ChatResult r = svc.chat(user, conversationId, q.text());
        double sec = (System.nanoTime() - t0) / 1e9;
        boolean ok = containsKey(r.answer(), q.expected()) || containsKey(r.answer(), q.alt());
        System.out.printf(Locale.ROOT, "[%s] %.1fs  in=%d out=%d  %s%n", label, sec,
                r.usage().inputTokens(), r.usage().outputTokens(), ok ? "ok" : "CHECK ANSWER: " + shorten(r.answer()));
        return new Run(r, sec, ok);
    }

    /** Case-insensitive match of a whole phrase/number ("2" must not match inside "12" or "2026"). */
    static boolean containsKey(String answer, String key) {
        return java.util.regex.Pattern
                .compile("(?<![0-9A-Za-z])" + java.util.regex.Pattern.quote(key) + "(?![0-9A-Za-z])",
                        java.util.regex.Pattern.CASE_INSENSITIVE)
                .matcher(answer).find();
    }

    private static String shorten(String s) { return s.length() > 90 ? s.substring(0, 90) + "..." : s; }

    private static double avg(List<Run> runs, ToDoubleFunction<Run> f) {
        return runs.isEmpty() ? 0 : runs.stream().mapToDouble(f).sum() / runs.size();
    }

    static String report(AiSettings s, Stats b, Stats o, double inPrice, double outPrice, boolean real, boolean quick,
                         int documents) {
        PipelineOptions bo = PipelineOptions.baseline(s), oo = PipelineOptions.optimized(s);
        StringBuilder sb = new StringBuilder();
        sb.append("# Baseline vs optimized - experiment results").append(real ? " (real model)" : " (offline model)").append("\n\n");
        if (real) {
            sb.append("Model: `").append(s.getModel()).append("`, embeddings: `").append(s.getEmbeddingModel()).append("`. ");
        } else {
            sb.append("Offline provider (no real model): every token number below is an estimate. ");
        }
        sb.append(quick ? "Quick run (reduced question set).\n" : "Full run.\n");
        sb.append(String.format(Locale.ROOT, "Illustrative prices: %.4f per 1k input tokens, %.4f per 1k output tokens (not a provider quote).%n", inPrice, outPrice));
        sb.append(String.format(Locale.ROOT, "Retrieval: min-score %.2f, relative cut-off %.2f (optimized only).%n%n", s.getRetrieval().getMinScore(), s.getRetrieval().getRelativeCutoff()));

        sb.append("## How to read the token numbers (two different scales)\n\n");
        if (real) {
            sb.append("- **Reported** tokens (Input, Output, Total, cost) are counted by the model server with the model's own tokenizer. ")
              .append("Total = reported input + reported output.")
              .append(b.chatEstimated || o.chatEstimated ? " **Some chat calls had no usage from the server, so part of these numbers are estimates.**" : "")
              .append("\n");
        } else {
            sb.append("- **Input / Output / Total** are the application's own estimates (about 4 characters per token), because the offline model has no tokenizer.\n");
        }
        sb.append("- **Estimated** tokens (system prompt, retrieved context, history, question) are always counted by the application at about 4 characters per token. ")
          .append("They show how the prompt is *composed*. Because this is a different scale from the reported input, ")
          .append("the parts are **not** a subset of the reported input and may add up to more or less than it; the \"reported / estimated\" row shows that scale difference.\n\n");

        sb.append("## Experiment setup\n\n");
        sb.append(String.format(Locale.ROOT, "Identical in both pipelines: %d knowledge-base documents (baseline %d chunks, optimized %d chunks), the same %d validation questions in the same order, ", documents, b.chunks, o.chunks, QUESTIONS.size()))
          .append("same chat model, same embedding model, same prompt template, temperature 0")
          .append(real ? ", one unmeasured warm-up question first so neither pipeline pays the model start-up time" : "").append(".\n\n");
        sb.append("Intended differences (everything not listed is the same):\n\n");
        sb.append("| Setting | Baseline | Optimized |\n|---|---|---|\n");
        sb.append("| Chunks retrieved (top-K) | ").append(bo.topK()).append(" | ").append(oo.topK()).append(" |\n");
        sb.append("| De-duplicate + merge overlapping chunks | ").append(bo.dedupAndMerge()).append(" | ").append(oo.dedupAndMerge()).append(" |\n");
        sb.append("| Relative relevance cut-off | ").append(bo.relativeCutoff()).append(" | ").append(oo.relativeCutoff()).append(" |\n");
        sb.append("| Context token cap | ").append(limit(bo.maxContextTokens())).append(" | ").append(limit(oo.maxContextTokens())).append(" |\n");
        sb.append("| History | whole conversation | ").append(s.getMemory().getWindowExchanges()).append("-exchange window + summary |\n");
        sb.append("| History token cap | ").append(limit(bo.maxHistoryTokens())).append(" | ").append(limit(oo.maxHistoryTokens())).append(" |\n");
        sb.append("| Input token cap | ").append(limit(bo.maxInputTokens())).append(" | ").append(limit(oo.maxInputTokens())).append(" |\n");
        sb.append("| Output token cap | ").append(bo.maxOutputTokens()).append(" | ").append(oo.maxOutputTokens()).append(" |\n\n");
        sb.append("Reproducibility: question order and settings are fixed and the temperature is 0, but a model server can still give slightly different words ")
          .append("between runs, and seconds depend on the machine and what else is running; re-running gives close, not identical, numbers.\n\n");

        // ---------------- A
        sb.append("## A. Single-turn: ").append(b.singleAsked).append(" questions, each in a new conversation\n\n");
        sb.append("| ").append(real ? "Reported" : "Estimated").append(" (average per LLM call) | Baseline | Optimized | Change |\n|---|---:|---:|---:|\n");
        row(sb, "Input tokens", b.avgIn, o.avgIn);
        row(sb, "Output tokens", b.avgOut, o.avgOut);
        row(sb, "Total tokens (input + output)", b.avgTotal, o.avgTotal);
        sb.append(String.format(Locale.ROOT, "| Estimated cost / request | %.6f | %.6f | %s |%n", b.avgCost, o.avgCost, pct(b.avgCost, o.avgCost)));
        row(sb, "Embedding tokens / question (" + (b.embeddingEstimated || o.embeddingEstimated ? "ESTIMATED" : "reported") + ")", b.avgEmbedding, o.avgEmbedding);
        if (real) row(sb, "Seconds per question", b.avgSeconds, o.avgSeconds);
        sb.append(String.format(Locale.ROOT, "| LLM calls (of %d questions) | %d | %d | |%n%n", b.singleAsked, b.singleCalls, o.singleCalls));
        composition(sb, "Prompt composition for A (ESTIMATED, 4 chars/token)", b.singleComp, o.singleComp, b.avgIn, o.avgIn, real);

        // ---------------- B
        sb.append("## B. Multi-turn conversations\n\n");
        sb.append("| ").append(real ? "Reported" : "Estimated").append(" (average per LLM call) | Baseline | Optimized | Change |\n|---|---:|---:|---:|\n");
        row(sb, "Input tokens", b.multiIn, o.multiIn);
        row(sb, "Output tokens", b.multiOut, o.multiOut);
        row(sb, "Total tokens (input + output)", b.multiTotal, o.multiTotal);
        sb.append(String.format(Locale.ROOT, "| Estimated cost / request | %.6f | %.6f | %s |%n", b.multiCost, o.multiCost, pct(b.multiCost, o.multiCost)));
        if (real) row(sb, "Seconds per turn", b.multiSeconds, o.multiSeconds);
        sb.append("\n");
        composition(sb, "Prompt composition for B (ESTIMATED, 4 chars/token)", b.multiComp, o.multiComp, b.multiIn, o.multiIn, real);

        // ---------------- C
        sb.append("## C. All 20 validation questions in one conversation (totals, ").append(real ? "reported" : "estimated").append(")\n\n");
        sb.append("| Metric | Baseline | Optimized | Change |\n|---|---:|---:|---:|\n");
        sb.append(String.format(Locale.ROOT, "| LLM calls | %d | %d | |%n", b.allCalls, o.allCalls));
        sb.append(String.format(Locale.ROOT, "| Input tokens | %d | %d | %s |%n", b.allIn, o.allIn, pct(b.allIn, o.allIn)));
        sb.append(String.format(Locale.ROOT, "| Output tokens | %d | %d | %s |%n", b.allOut, o.allOut, pct(b.allOut, o.allOut)));
        sb.append(String.format(Locale.ROOT, "| **Total tokens** | **%d** | **%d** | **%s** |%n", b.allIn + b.allOut, o.allIn + o.allOut, pct(b.allIn + b.allOut, o.allIn + o.allOut)));
        sb.append(String.format(Locale.ROOT, "| Estimated cost (whole conversation) | %.6f | %.6f | %s |%n", b.allCost, o.allCost, pct(b.allCost, o.allCost)));

        // ---------------- D
        sb.append("\n## D. Automated answer check (keyword match only)\n\n");
        sb.append("| | Baseline | Optimized |\n|---|---:|---:|\n");
        sb.append(String.format(Locale.ROOT, "| Answers containing the expected fact | %d / %d | %d / %d |%n%n", b.correct, b.asked, o.correct, o.asked));
        sb.append("**This is a keyword check, not a correctness proof.** It only looks for the expected fact (or a short keyword, matched as a whole word) in the answer. ")
          .append("It cannot tell whether the rest of the answer is right, contradicts itself, or merely repeats the keyword (for example an answer that says \"not 24 days\" still contains \"24\"). ")
          .append("A pass therefore means \"the expected fact appears\", not \"the answer is semantically correct\". ")
          .append("The single-turn answers are listed below so a person can read and judge them.\n\n");

        sb.append("### Single-turn answers for manual review\n\n");
        sb.append("| # | Question | Expected fact | Baseline answer | Optimized answer |\n|---:|---|---|---|---|\n");
        for (int i = 0; i < Math.min(b.answers.size(), o.answers.size()); i++) {
            Answer ba = b.answers.get(i), oa = o.answers.get(i);
            sb.append(String.format(Locale.ROOT, "| %d | %s | %s | %s %s | %s %s |%n", i + 1, cell(ba.question()), cell(ba.expected()),
                    ba.ok() ? "[keyword found]" : "[keyword NOT found]", cell(ba.answer()),
                    oa.ok() ? "[keyword found]" : "[keyword NOT found]", cell(oa.answer())));
        }
        sb.append("\nBaseline = top-").append(bo.topK()).append(" chunks, no de-duplication, no relevance cut-off, ")
          .append("full conversation re-sent every turn, no input limit.\n");
        sb.append("Optimized = top-").append(oo.topK()).append(" chunks, overlap de-duplication + merge, relative cut-off, ")
          .append("context cap ").append(s.getMaxContextTokens()).append(", ").append(s.getMemory().getWindowExchanges())
          .append("-exchange window + summary, history cap ").append(s.getMaxHistoryTokens()).append(", input cap ")
          .append(s.getMaxInputTokens()).append(".\n");
        return sb.toString();
    }

    private static void composition(StringBuilder sb, String title, Comp b, Comp o, double repBase, double repOpt, boolean real) {
        sb.append("**").append(title).append("**\n\n");
        sb.append("| Estimated tokens (average per LLM call) | Baseline | Optimized | Change |\n|---|---:|---:|---:|\n");
        row(sb, "System prompt", b.system, o.system);
        row(sb, "Retrieved context", b.context, o.context);
        row(sb, "Conversation history", b.history, o.history);
        row(sb, "Question", b.question, o.question);
        row(sb, "**Estimated prompt total (sum of the four rows above)**", b.estTotal, o.estTotal);
        sb.append(String.format(Locale.ROOT, "| Reported input / estimated total (scale factor) | %.2f | %.2f | |%n", b.estTotal == 0 ? 0 : repBase / b.estTotal, o.estTotal == 0 ? 0 : repOpt / o.estTotal));
        sb.append("\n");
        if (real) {
            sb.append("A factor below 1.00 means the model's tokenizer counted fewer tokens than the 4-characters-per-token estimate for the same text; ")
              .append("that is why estimated context can look larger than the reported input. Compare rows with rows of the same scale only.\n\n");
        }
    }

    private static String limit(int v) { return v == Integer.MAX_VALUE ? "unlimited" : String.valueOf(v); }

    private static String cell(String s) {
        String x = s.replace("|", "/").replace("\n", " ").replace("\r", " ").trim();
        return x.length() > 160 ? x.substring(0, 160) + "..." : x;
    }

    private static void row(StringBuilder sb, String name, double b, double o) {
        sb.append(String.format(Locale.ROOT, "| %s | %.1f | %.1f | %s |%n", name, b, o, pct(b, o)));
    }

    private static String pct(double base, double opt) {
        if (base == 0) return "n/a";
        return String.format(Locale.ROOT, "%+.1f%%", (opt - base) / base * 100.0);
    }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? def : v;
    }

    private static boolean flag(String[] a, String key) {
        for (String x : a) if (x.equals(key)) return true;
        return false;
    }

    private static String arg(String[] a, String key, String def) {
        for (int i = 0; i < a.length - 1; i++) if (a[i].equals(key)) return a[i + 1];
        return def;
    }
}
