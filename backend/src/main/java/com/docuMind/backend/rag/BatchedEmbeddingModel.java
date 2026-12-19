package com.docuMind.backend.rag;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.embedding.EmbeddingOptions;
import org.springframework.ai.embedding.EmbeddingRequest;
import org.springframework.ai.embedding.EmbeddingResponse;
import org.springframework.ai.embedding.TokenCountBatchingStrategy;

// The Drive store's embedding model (docs/DESIGN.md D-73): Gemini, with one difference. SimpleVectorStore
// embeds what it adds one call per chunk, and each search's query in a call of its own, which is slow and
// runs into Gemini's rate limits; here the vectors are computed beforehand in a few batched calls (a
// sync's chunks, by document id; a batch of questions' queries, by their text) and picked up from there.
// Anything not prepared goes straight to Gemini.
public class BatchedEmbeddingModel implements EmbeddingModel {

    private final EmbeddingModel delegate;
    private final Map<String, float[]> prepared = new ConcurrentHashMap<>();
    private final Map<String, float[]> preparedTexts = new ConcurrentHashMap<>();

    public BatchedEmbeddingModel(EmbeddingModel delegate) {
        this.delegate = delegate;
    }

    // the vectors of these chunks, computed now, for the add that follows
    public void prepare(List<Document> documents) {
        List<float[]> vectors = delegate.embed(documents, EmbeddingOptions.builder().build(), new TokenCountBatchingStrategy());
        for (int i = 0; i < documents.size(); i++)
            prepared.put(documents.get(i).getId(), vectors.get(i));
    }

    // what an add didn't use (it failed half way)
    public void forget(List<Document> documents) {
        documents.forEach(d -> prepared.remove(d.getId()));
    }

    // the vectors of these search queries, in one call, for the searches that follow
    public void prepareTexts(List<String> texts) {
        List<float[]> vectors = delegate.embed(texts);
        for (int i = 0; i < texts.size(); i++)
            preparedTexts.put(texts.get(i), vectors.get(i));
    }

    public void forgetTexts(List<String> texts) {
        texts.forEach(preparedTexts::remove);
    }

    @Override
    public float[] embed(String text) {
        float[] vector = preparedTexts.get(text);
        return vector != null ? vector : delegate.embed(text);
    }

    @Override
    public float[] embed(Document document) {
        float[] vector = prepared.remove(document.getId());
        return vector != null ? vector : delegate.embed(document);
    }

    @Override
    public EmbeddingResponse call(EmbeddingRequest request) {
        return delegate.call(request);
    }

    @Override
    public int dimensions() {
        return delegate.dimensions();
    }
}
