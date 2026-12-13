package com.example.chatbot.config;

import com.example.chatbot.core.AiSettings;
import com.example.chatbot.core.Document;
import com.example.chatbot.core.DocumentLoader;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Loads the policy files from a folder on disk (ai.knowledge-base-path) or from the jar's classpath. */
public class KnowledgeBaseLoader {
    public List<Document> load(AiSettings settings) throws IOException {
        if (settings.getKnowledgeBasePath() != null && !settings.getKnowledgeBasePath().isBlank()) {
            return DocumentLoader.loadFolder(Path.of(settings.getKnowledgeBasePath()), settings.getKnowledgeBaseExclude());
        }
        List<Document> docs = new ArrayList<>();
        Resource[] resources = new PathMatchingResourcePatternResolver().getResources("classpath*:knowledge-base/*.txt");
        java.util.Arrays.sort(resources, Comparator.comparing(r -> String.valueOf(r.getFilename())));
        for (Resource r : resources) {
            String name = r.getFilename();
            if (name == null || settings.getKnowledgeBaseExclude().contains(name)) continue;
            docs.add(new Document(name, new String(r.getInputStream().readAllBytes(), StandardCharsets.UTF_8)));
        }
        return docs;
    }
}
