package com.example.chatbot.experiment;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The experiment compares like with like, its numbers are internally consistent, and the report is honest about its limits. */
class ExperimentRunnerTest {
    private final AiSettings s = new AiSettings();

    ExperimentRunnerTest() {
        s.getBudget().setMaxDailyTokensPerUser(0);
        s.getBudget().setMaxDailyCostPerUser(0);
        s.getPricing().setInputCostPer1kTokens(0.0005);
        s.getPricing().setOutputCostPer1kTokens(0.0015);
    }

    private List<Document> docs() throws Exception {
        return DocumentLoader.loadFolder(Path.of("src/main/resources/knowledge-base"), s.getKnowledgeBaseExclude());
    }

    @Test
    void bothPipelinesSeeTheSameQuestionsDocumentsAndChunks() throws Exception {
        ExperimentRunner.Stats base = ExperimentRunner.run(s, PipelineOptions.baseline(s), docs(), false, true);
        ExperimentRunner.Stats opt = ExperimentRunner.run(s, PipelineOptions.optimized(s), docs(), false, true);
        assertEquals(base.asked(), opt.asked());
        assertEquals(base.singleAsked(), opt.singleAsked());
        assertEquals(base.chunks(), opt.chunks());
        assertEquals(base.answers().size(), opt.answers().size());
        for (int i = 0; i < base.answers().size(); i++) {
            assertEquals(base.answers().get(i).question(), opt.answers().get(i).question());
        }
        assertTrue(base.avgIn() > opt.avgIn(), "baseline sends more input than optimized");
    }

    @Test
    void totalsAreConsistentAndOfflineEstimatesShareOneScale() throws Exception {
        ExperimentRunner.Stats o = ExperimentRunner.run(s, PipelineOptions.optimized(s), docs(), false, true);
        assertEquals(o.avgIn() + o.avgOut(), o.avgTotal(), 1e-9);                       // total = input + output
        assertEquals(o.multiIn() + o.multiOut(), o.multiTotal(), 1e-9);
        assertEquals(o.avgIn(), o.singleComp().estTotal(), 1e-9);                       // offline: reported == estimated scale
        Comp c = new Comp(o.singleComp());
        assertEquals(o.singleComp().estTotal(), c.sum(), 1e-9);                         // estimated total = sum of its parts
        assertTrue(o.chatEstimated(), "the offline model must be flagged as estimating");
    }

    @Test
    void reportExplainsTheTwoScalesTheSetupAndThatKeywordsProveNothingSemantic() throws Exception {
        ExperimentRunner.Stats b = ExperimentRunner.run(s, PipelineOptions.baseline(s), docs(), false, true);
        ExperimentRunner.Stats o = ExperimentRunner.run(s, PipelineOptions.optimized(s), docs(), false, true);
        String md = ExperimentRunner.report(s, b, o, 0.0005, 0.0015, false, true, docs().size());
        assertTrue(md.contains("two different scales"));
        assertTrue(md.contains("Intended differences"));
        assertTrue(md.contains("Output token cap"));
        assertTrue(md.contains("Prompt composition for A (ESTIMATED"));
        assertTrue(md.contains("This is a keyword check, not a correctness proof"));
        assertTrue(md.contains("Single-turn answers for manual review"));
        assertFalse(md.toLowerCase().contains("all answers are correct"));
    }

    @Test
    void keywordMatchingUsesWholeWords() {
        assertTrue(ExperimentRunner.containsKey("You get 24 working days.", "24 working days"));
        assertTrue(ExperimentRunner.containsKey("Up to 2 working days per week", "2"));
        assertFalse(ExperimentRunner.containsKey("You get 12 working days", "2"), "2 must not match inside 12");
        assertFalse(ExperimentRunner.containsKey("In 2026 the limit is 6,000", "2"));
        assertTrue(ExperimentRunner.containsKey("Limit is INR 6,000 per night", "6,000"));
        // known limit of the method, documented in the report: a negated answer still contains the keyword
        assertTrue(ExperimentRunner.containsKey("It is not 24 days", "24"));
    }

    /** helper: sum of the four estimated parts */
    private static final class Comp {
        private final ExperimentRunner.Comp c;
        Comp(ExperimentRunner.Comp c) { this.c = c; }
        double sum() { return c.system() + c.context() + c.history() + c.question(); }
    }
}
