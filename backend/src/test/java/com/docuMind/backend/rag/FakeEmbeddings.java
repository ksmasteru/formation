package com.docuMind.backend.rag;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.Embedding;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;

// Gemini's embeddings in the tests: every request (one API call) is recorded, and a text's vector counts
// its words (each word in one of 64 slots), so texts sharing words come out close. A text matching
// "failing" makes its call throw "failure" (by default a quota error).
class FakeEmbeddings implements EmbeddingModel {

    static final int SLOTS = 64;

    final List<List<String>> calls = new ArrayList<>();
    Predicate<String> failing = t -> false;
    String failure = "429 quota exceeded";

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        calls.add(List.copyOf(request.getInstructions()));
        List<Embedding> out = new ArrayList<>();
        for (int i = 0; i < request.getInstructions().size(); i++) {
            String text = request.getInstructions().get(i);
            if (failing.test(text))
                throw new RuntimeException(failure);
            out.add(new Embedding(vector(text), i));
        }
        return new EmbeddingResponse(out);
    }

    @Override
    public float[] embed(Document document) {
        return embed(document.getText());
    }

    @Override
    public int dimensions() {
        return SLOTS;
    }

    int textsEmbedded() {
        return calls.stream().mapToInt(List::size).sum();
    }

    static float[] vector(String text) {
        float[] v = new float[SLOTS];
        java.util.Arrays.fill(v, 0.001f);   // never all zeros (no cosine of a zero vector)
        for (String word : text.toLowerCase(Locale.ROOT).split("[^\\p{L}0-9]+"))
            if (word.length() > 2)
                v[Math.floorMod(word.hashCode(), SLOTS)] += 1;
        return v;
    }
}
