package com.example.chatbot.core;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/** A retrievable piece of a document. Neighbouring chunks overlap by design, so de-duplication matters. */
public record Chunk(String id, String source, String title, List<Unit> units) {
    public String text() {
        return units.stream().map(Unit::text).collect(Collectors.joining("\n"));
    }

    /** Text used for embedding: title gives the chunk its topic ("Employee Leave Policy"). */
    public String embedText() {
        return title + "\n" + text();
    }

    public Set<String> unitKeys() {
        return units.stream().map(Unit::key).collect(Collectors.toCollection(java.util.LinkedHashSet::new));
    }
}
