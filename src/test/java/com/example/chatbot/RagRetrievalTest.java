package com.example.chatbot;

import com.example.chatbot.core.*;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** RAG retrieval test: the right file is found for each question, and chunks/embeddings are really stored. */
class RagRetrievalTest {
    private final AiSettings s = new AiSettings();
    private final EmbeddingModel emb = ChatbotFactory.localEmbeddings(s);
    private final InMemoryVectorStore store = new InMemoryVectorStore();

    RagRetrievalTest() {
        Chunker chunker = new Chunker(new CharTokenCounter(), s.getChunking().getMaxTokens(), s.getChunking().getOverlapUnits());
        new KnowledgeBaseIndexer(chunker, emb, store).index(TestSupport.docs(s));
    }

    private String topSource(String q) {
        return store.search(emb.embed(q), 1).get(0).chunk().source();
    }

    @Test
    void knowledgeBaseIsChunkedAndStored() {
        assertTrue(store.size() >= 20, "expected many chunks, got " + store.size());
    }

    @Test
    void validationQuestionsRetrieveTheRightFile() {
        assertEquals("Leave_Policy.txt", topSource("How many annual leave days are provided each year?"));
        assertEquals("Leave_Policy.txt", topSource("How many sick leave days are provided?"));
        assertEquals("Work_From_Home_Policy.txt", topSource("What are the WFH core hours?"));
        assertEquals("Travel_Policy.txt", topSource("What is the domestic hotel reimbursement limit?"));
        assertEquals("Travel_Policy.txt", topSource("What is the domestic meal reimbursement limit?"));
        assertEquals("IT_Support_Policy.txt", topSource("How quickly should IT acknowledge a standard ticket?"));
        assertEquals("Employee_Benefits.txt", topSource("Who is covered by group health insurance?"));
        assertEquals("Expense_Policy.txt", topSource("Are personal expenses generally reimbursable?"));
        assertEquals("Security_Awareness_Policy.txt", topSource("What should I do if I receive a phishing message?"));
    }

    @Test
    void chunksOverlapSoDeduplicationHasSomethingToDo() {
        List<Chunk> chunks = new Chunker(new CharTokenCounter(), 60, 1).chunk(
                TestSupport.docs(s).stream().filter(d -> d.source().equals("Leave_Policy.txt")).findFirst().orElseThrow());
        assertTrue(chunks.size() >= 2);
        assertFalse(java.util.Collections.disjoint(chunks.get(0).unitKeys(), chunks.get(1).unitKeys()),
                "neighbouring chunks should share a unit");
    }
}
