package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * "Query cleanup" step: normalises the text, expands abbreviations, and - for very short follow-ups such as
 * "what about meals?" - borrows the previous question so retrieval still has something to search for.
 */
public class QueryProcessor {
    /** Words that point back at the previous turn ("what is THAT limit", "and meals?"). */
    private static final Pattern REFERS_BACK = Pattern.compile(
            "(?i)\\b(that|this|those|these|they|them|their|same|above|previous|earlier|former|latter)\\b"
            + "|(?-i:\\b(it|its)\\b)"          // lower-case only: "IT" is the IT department
            + "|^\\s*(and|also|then|so|what about|how about)\\b");
    /** "Summarize / explain / in one sentence": a request to transform an answer, not a topic to search for. */
    private static final Pattern FORMAT_PHRASE = Pattern.compile(
            "(?i)\\bin (one|a single|1|simple|plain|short|a few) (sentences?|lines?|words|terms)\\b");
    private static final Pattern FORMAT_WORD = Pattern.compile(
            "(?i)\\b(summari[sz]e[ds]?|summary|rephrase|reword|simplify|shorten|elaborate|explain|clarify"
            + "|repeat|expand|paraphrase|briefly|again|please)\\b");
    private static final int MAX_CONTEXT_QUESTIONS = 3;

    private final Map<String, String> expansions;
    private final Set<String> extraStopWords;

    public QueryProcessor(Set<String> extraStopWords) {
        this(extraStopWords, Map.of("wfh", "work from home", "pto", "annual leave", "wfh.", "work from home"));
    }

    public QueryProcessor(Set<String> extraStopWords, Map<String, String> expansions) {
        this.extraStopWords = extraStopWords;
        this.expansions = expansions;
    }

    /**
     * Builds the text used for vector search only (the prompt still carries the user's original wording).
     * A question is treated as a follow-up, and borrows the earlier question(s), when it is very short, points
     * back ("that", "and ...") or asks to reformat an earlier answer on the same topic ("summarize the hotel
     * limit in one sentence"). Formatting words are dropped from the search text because they say nothing
     * about the topic and drag the similarity score under the relevance threshold. Anything else is searched alone.
     */
    public String process(String question, Conversation conversation) {
        String q = clean(question);
        boolean reformat = FORMAT_PHRASE.matcher(q).find() || FORMAT_WORD.matcher(q).find();
        String topic = reformat ? stripFormatting(q) : q;
        if (topic.isBlank()) topic = q;
        if (conversation == null) return topic;

        String prev = conversation.lastUserMessage();
        if (prev == null) return topic;
        boolean followUp = isShort(topic) || REFERS_BACK.matcher(q).find()
                || (reformat && sharesTerms(topic, prev));
        return followUp ? earlierQuestions(conversation) + " " + topic : topic;
    }

    private boolean isShort(String text) { return TextUtil.terms(text, extraStopWords).size() < 2; }

    private boolean sharesTerms(String a, String b) {
        Set<String> t = new HashSet<>(TextUtil.terms(a, extraStopWords));
        t.retainAll(TextUtil.terms(b, extraStopWords));
        return !t.isEmpty();
    }

    private String stripFormatting(String q) {
        String t = FORMAT_WORD.matcher(FORMAT_PHRASE.matcher(q).replaceAll(" ")).replaceAll(" ");
        return t.replaceAll("\\s+", " ").replaceAll(" ([?.!,])", "$1").trim();
    }

    /**
     * The previous user question plus, while that question was itself a follow-up, the ones before it
     * (at most 3), oldest first. Without this a chain such as "limit?" -> "that hotel limit?" -> "summarize it"
     * would lose the original topic words.
     */
    private String earlierQuestions(Conversation c) {
        List<String> users = new ArrayList<>();
        for (Message m : c.messages()) if ("user".equals(m.role())) users.add(m.content());
        LinkedList<String> picked = new LinkedList<>();
        for (int i = users.size() - 1; i >= 0 && picked.size() < MAX_CONTEXT_QUESTIONS; i--) {
            String m = clean(users.get(i));
            String stripped = stripFormatting(m);
            picked.addFirst(stripped.isBlank() ? m : stripped);
            boolean followUp = isShort(m) || REFERS_BACK.matcher(m).find()
                    || FORMAT_PHRASE.matcher(m).find() || FORMAT_WORD.matcher(m).find();
            if (!followUp) break;
        }
        // A borrowed question whose words are all covered by an older one only repeats it and dilutes the search.
        List<String> kept = new ArrayList<>();
        Set<String> covered = new HashSet<>();
        for (String m : picked) {
            List<String> terms = TextUtil.terms(m, extraStopWords);
            if (kept.isEmpty() || !covered.containsAll(terms)) kept.add(m);
            covered.addAll(terms);
        }
        return String.join(" ", kept);
    }

    String clean(String text) {
        String t = text.replaceAll("\\p{Cntrl}", " ").replaceAll("\\s+", " ").trim();
        StringBuilder out = new StringBuilder();
        for (String word : t.split(" ")) {
            String key = word.toLowerCase().replaceAll("[^a-z0-9.]", "");
            out.append(word);
            String exp = expansions.get(key);
            if (exp != null) out.append(' ').append(exp);
            out.append(' ');
        }
        return out.toString().trim();
    }
}