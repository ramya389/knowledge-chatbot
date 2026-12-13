package com.example.chatbot.core;

import java.util.*;

/** Tokenizing + light stemming shared by the embedder, the query processor and the offline LLM. */
public final class TextUtil {
    private TextUtil() {}

    private static final Set<String> STOP = new HashSet<>(Arrays.asList(
            "a", "an", "the", "of", "to", "in", "on", "for", "and", "or", "is", "are", "was", "were", "be", "been",
            "do", "does", "did", "i", "my", "me", "we", "our", "you", "your", "it", "its", "this", "that", "these",
            "can", "could", "should", "would", "will", "may", "might", "must", "how", "what", "when", "where", "who",
            "which", "why", "many", "much", "have", "has", "had", "with", "at", "by", "from", "as", "if", "any",
            "there", "their", "they", "them", "than", "then", "so", "not", "no", "about", "up", "get", "per", "s",
            "tell", "please", "also", "about", "after", "before", "within", "into", "out", "all", "each", "every",
            "other", "unless", "subject", "generally", "normally", "ever", "am", "us"));

    /** Words -> lower-case stems, stop-words removed. */
    public static List<String> terms(String text, Set<String> extraStopWords) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (raw.isEmpty() || STOP.contains(raw) || extraStopWords.contains(raw)) continue;
            out.add(stem(raw));
        }
        return out;
    }

    public static List<String> terms(String text) {
        return terms(text, Set.of());
    }

    /** Crude stemmer: drop a plural "s", then keep the first 6 letters (reimbursement/reimbursable -> reimbu). */
    static String stem(String w) {
        if (w.length() > 3 && w.endsWith("s") && !w.endsWith("ss")) w = w.substring(0, w.length() - 1);
        return w.length() > 6 ? w.substring(0, 6) : w;
    }

    public static String truncateWords(String text, int maxWords) {
        String[] parts = text.trim().split("\\s+");
        if (parts.length <= maxWords) return text.trim();
        return String.join(" ", Arrays.copyOfRange(parts, 0, maxWords)) + " ...";
    }
}
