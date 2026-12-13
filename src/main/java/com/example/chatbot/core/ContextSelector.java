package com.example.chatbot.core;

import java.util.*;

/**
 * "Context filtering" step. Turns raw vector-search hits into the smallest useful context:
 *  - drop chunks below the minimum score (unrelated),
 *  - optimized: drop chunks far weaker than the best hit (relative cut-off),
 *  - optimized: drop chunks whose text is already covered by better chunks, then merge overlapping chunks of
 *    the same file so shared lines are sent once,
 *  - optimized: enforce the context-token budget by dropping the weakest blocks.
 * The baseline skips everything except the minimum score and sends each hit as-is.
 */
public class ContextSelector {
    private final TokenCounter counter;
    private final double minScore;
    private final double relativeCutoff;

    public ContextSelector(TokenCounter counter, double minScore, double relativeCutoff) {
        this.counter = counter;
        this.minScore = minScore;
        this.relativeCutoff = relativeCutoff;
    }

    /** @param hits candidates sorted best-first */
    public Selection select(List<ScoredChunk> hits, PipelineOptions opt) {
        int lowScore = 0, duplicates = 0, budget = 0;
        List<ScoredChunk> kept = new ArrayList<>();
        double top = hits.isEmpty() ? 0 : hits.get(0).score();
        for (ScoredChunk h : hits) {
            if (h.score() < minScore) { lowScore++; continue; }
            if (opt.relativeCutoff() && h.score() < top * relativeCutoff) { lowScore++; continue; }
            kept.add(h);
        }

        List<ScoredChunk> chosen = new ArrayList<>();
        Set<String> covered = new HashSet<>();
        for (ScoredChunk h : kept) {
            if (chosen.size() >= opt.topK()) break;
            if (opt.dedupAndMerge() && covered.containsAll(h.chunk().unitKeys())) { duplicates++; continue; }
            chosen.add(h);
            covered.addAll(h.chunk().unitKeys());
        }

        List<ContextBlock> blocks = opt.dedupAndMerge() ? mergeBySource(chosen) : asIs(chosen);

        if (opt.enforceContextBudget()) {
            while (blocks.size() > 1 && totalTokens(blocks) > opt.maxContextTokens()) {
                blocks.remove(blocks.size() - 1);
                budget++;
            }
            if (blocks.size() == 1 && blocks.get(0).tokens() > opt.maxContextTokens()) {
                blocks.set(0, truncate(blocks.get(0), opt.maxContextTokens()));
            }
        }
        return new Selection(blocks, hits.size(), lowScore, duplicates, budget);
    }

    public int totalTokens(List<ContextBlock> blocks) {
        int t = 0;
        for (ContextBlock b : blocks) t += b.tokens();
        return t;
    }

    public ContextBlock truncate(ContextBlock b, int maxTokens) {
        String header = "[" + b.source() + "]\n";
        int chars = Math.max(0, maxTokens * 4 - header.length());
        String text = b.text().length() > chars ? b.text().substring(0, chars) : b.text();
        return new ContextBlock(b.source(), text, b.score(), counter.count(header + text));
    }

    private List<ContextBlock> asIs(List<ScoredChunk> chosen) {
        List<ContextBlock> out = new ArrayList<>();
        for (ScoredChunk sc : chosen) out.add(block(sc.chunk().source(), sc.chunk().text(), sc.score()));
        return out;
    }

    private List<ContextBlock> mergeBySource(List<ScoredChunk> chosen) {
        Map<String, TreeMap<String, String>> unitsBySource = new LinkedHashMap<>();
        Map<String, Double> bestScore = new HashMap<>();
        for (ScoredChunk sc : chosen) {
            TreeMap<String, String> units = unitsBySource.computeIfAbsent(sc.chunk().source(), k -> new TreeMap<>());
            for (Unit u : sc.chunk().units()) units.put(u.key(), u.text());
            bestScore.merge(sc.chunk().source(), sc.score(), Math::max);
        }
        List<ContextBlock> out = new ArrayList<>();
        for (Map.Entry<String, TreeMap<String, String>> e : unitsBySource.entrySet()) {
            out.add(block(e.getKey(), String.join("\n", e.getValue().values()), bestScore.get(e.getKey())));
        }
        out.sort(Comparator.comparingDouble(ContextBlock::score).reversed());
        return out;
    }

    private ContextBlock block(String source, String text, double score) {
        return new ContextBlock(source, text, score, counter.count("[" + source + "]\n" + text));
    }
}
