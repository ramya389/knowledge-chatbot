package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.List;

/**
 * Splits a document into overlapping chunks:
 * 1. first line = title, boilerplate lines ("Purpose:", "Important:") are dropped,
 * 2. every remaining line is a unit (long lines are split at sentence ends),
 * 3. consecutive units are packed into chunks of at most maxTokens, repeating the last overlapUnits units.
 */
public class Chunker {
    private final TokenCounter counter;
    private final int maxTokens;
    private final int overlapUnits;

    public Chunker(TokenCounter counter, int maxTokens, int overlapUnits) {
        if (maxTokens < 10) throw new IllegalArgumentException("chunk size too small");
        this.counter = counter;
        this.maxTokens = maxTokens;
        this.overlapUnits = Math.max(0, overlapUnits);
    }

    public List<Chunk> chunk(Document doc) {
        String[] lines = doc.content().split("\\R");
        String title = doc.source();
        List<Unit> units = new ArrayList<>();
        boolean first = true;
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (first) { title = line; first = false; continue; }
            if (line.startsWith("Purpose:") || line.startsWith("Important:")) continue;
            for (String part : splitLong(line)) {
                units.add(new Unit(doc.source() + "#" + String.format("%03d", units.size()), part));
            }
        }
        List<Chunk> chunks = new ArrayList<>();
        int start = 0;
        while (start < units.size()) {
            int end = start;
            int tokens = 0;
            while (end < units.size()) {
                int t = counter.count(units.get(end).text()) + 1;
                if (end > start && tokens + t > maxTokens) break;
                tokens += t;
                end++;
            }
            chunks.add(new Chunk(doc.source() + "::" + chunks.size(), doc.source(), title,
                    List.copyOf(units.subList(start, end))));
            if (end >= units.size()) break;
            int next = end - overlapUnits;
            start = Math.max(next, start + 1);   // always make progress
        }
        return chunks;
    }

    public List<Chunk> chunkAll(List<Document> docs) {
        List<Chunk> all = new ArrayList<>();
        for (Document d : docs) all.addAll(chunk(d));
        return all;
    }

    private List<String> splitLong(String line) {
        List<String> out = new ArrayList<>();
        if (counter.count(line) <= maxTokens) { out.add(line); return out; }
        StringBuilder cur = new StringBuilder();
        for (String sentence : line.split("(?<=[.!?])\\s+")) {
            if (cur.length() > 0 && counter.count(cur + " " + sentence) > maxTokens) {
                out.add(cur.toString());
                cur.setLength(0);
            }
            if (cur.length() > 0) cur.append(' ');
            cur.append(sentence);
        }
        if (cur.length() > 0) out.add(cur.toString());
        return out;
    }
}
