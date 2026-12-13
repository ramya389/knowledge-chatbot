package com.example.chatbot.core;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/** Loads *.txt files from a folder on disk (the Spring layer can also load them from the classpath). */
public final class DocumentLoader {
    private DocumentLoader() {}

    public static List<Document> loadFolder(Path folder, List<String> excludeNames) throws IOException {
        List<Document> docs = new ArrayList<>();
        try (Stream<Path> files = Files.list(folder)) {
            for (Path p : (Iterable<Path>) files.filter(f -> f.toString().endsWith(".txt"))
                    .sorted(Comparator.comparing(Path::toString))::iterator) {
                String name = p.getFileName().toString();
                if (excludeNames.contains(name)) continue;
                docs.add(new Document(name, Files.readString(p, StandardCharsets.UTF_8)));
            }
        }
        return docs;
    }
}
