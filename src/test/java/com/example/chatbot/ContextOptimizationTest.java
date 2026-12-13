package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Chunk de-duplication / merging and the baseline-vs-optimized difference. */
class ContextOptimizationTest {
    private final AiSettings s = new AiSettings();

    @Test
    void overlappingChunksAreMergedSoSharedLinesAreSentOnce() {
        Document doc = new Document("Demo.txt", "Demo Policy\nA: first rule line here.\nB: second rule line here.\nC: third rule line here.\nD: fourth rule line here.");
        List<Chunk> chunks = new Chunker(new CharTokenCounter(), 20, 1).chunk(doc);
        assertTrue(chunks.size() >= 3);
        List<ScoredChunk> hits = List.of(new ScoredChunk(chunks.get(0), 0.9), new ScoredChunk(chunks.get(1), 0.8),
                new ScoredChunk(chunks.get(2), 0.7));
        ContextSelector sel = new ContextSelector(new CharTokenCounter(), 0.1, 0.1);

        Selection optimized = sel.select(hits, PipelineOptions.optimized(s));
        Selection baseline = sel.select(hits, PipelineOptions.baseline(s));

        String merged = optimized.blocks().get(0).text();
        assertEquals(merged.split("\n").length, new java.util.HashSet<>(List.of(merged.split("\n"))).size(), "no repeated line");
        assertTrue(sel.totalTokens(optimized.blocks()) < sel.totalTokens(baseline.blocks()));
    }

    @Test
    void chunkWhoseTextIsAlreadyCoveredIsDropped() {
        Document doc = new Document("Demo.txt", "Demo Policy\nA: first rule line here.\nB: second rule line here.\nC: third rule line here.");
        List<Chunk> chunks = new Chunker(new CharTokenCounter(), 60, 1).chunk(doc);
        Chunk whole = chunks.get(0);
        Chunk subset = new Chunk("x", "Demo.txt", "Demo Policy", List.of(whole.units().get(0)));
        ContextSelector sel = new ContextSelector(new CharTokenCounter(), 0.1, 0.1);
        Selection r = sel.select(List.of(new ScoredChunk(whole, 0.9), new ScoredChunk(subset, 0.8)), PipelineOptions.optimized(s));
        assertEquals(1, r.droppedDuplicates());
    }

    @Test
    void lowScoringChunksAreFiltered() {
        Document doc = new Document("Demo.txt", "Demo Policy\nA: first rule line here.");
        Chunk c = new Chunker(new CharTokenCounter(), 60, 1).chunk(doc).get(0);
        ContextSelector sel = new ContextSelector(new CharTokenCounter(), 0.3, 0.7);
        Selection r = sel.select(List.of(new ScoredChunk(c, 0.1)), PipelineOptions.optimized(s));
        assertTrue(r.blocks().isEmpty());
        assertEquals(1, r.droppedLowScore());
    }

    @Test
    void optimizedPromptIsSmallerThanBaselinePromptForTheSameQuestion() {
        TestSupport.SpyLlm opt = TestSupport.spy(s), base = TestSupport.spy(s);
        String q = "How many annual leave days are provided each year?";
        TestSupport.build(s, PipelineOptions.optimized(s), opt, new TestSupport.MutableClock()).service().chat("u", null, q);
        TestSupport.build(s, PipelineOptions.baseline(s), base, new TestSupport.MutableClock()).service().chat("u", null, q);
        assertTrue(opt.lastPrompt.inputTokens() < base.lastPrompt.inputTokens(),
                opt.lastPrompt.inputTokens() + " vs " + base.lastPrompt.inputTokens());
    }
}
