package com.example.chatbot.core;

import java.util.ArrayList;
import java.util.List;

public interface EmbeddingModel {
    /** Returns an L2-normalised vector. */
    float[] embed(String text);

    /** Embeds one text and, if the provider reports it, the tokens used. Default: no usage information available. */
    default EmbeddingResult embedWithUsage(String text) {
        return EmbeddingResult.unreported(embed(text));
    }

    default List<float[]> embedAll(List<String> texts) {
        List<float[]> out = new ArrayList<>();
        for (String t : texts) out.add(embed(t));
        return out;
    }

    /** Lets a model look at the whole corpus first (the offline model learns word weights here). */
    default void prepare(List<String> corpus) {}
}
