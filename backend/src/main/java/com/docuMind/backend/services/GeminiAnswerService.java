package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import com.docuMind.backend.rag.DriveVectorStore;
import com.docuMind.backend.services.AiAnswerService.Suggestion;
import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// "Vérifier avec Google" (docs/DESIGN.md D-73), its second step: Gemini proposes the correct options of
// the questions it read, as AiAnswerService does with OpenAI (same instructions, same JSON, same
// Suggestion), with RAG: for each question, the closest excerpts of the Google Drive documents (the
// question and its options as the query, all of a batch's queries embedded in one call) go into the
// prompt, and an answer based on one cites its file. Without indexed documents it answers alone.
@Service
public class GeminiAnswerService {

    private static final Logger log = LoggerFactory.getLogger(GeminiAnswerService.class);

    // questions per call (fewer than AiAnswerService's 30: the excerpts make the prompt longer)
    static final int BATCH = 15;
    // excerpts: per question, closeness needed, and in all per call
    static final int PER_QUESTION = 3;
    static final double MIN_SCORE = 0.55;
    static final int PER_CALL = 12;

    static final String REFERENCES = """
        REFERENCE DOCUMENTS follow the questions: excerpts of the trainer's course documents, each with its
        file name. When an excerpt covers a question, base your answer on it (it wins over your own memory)
        and end the explanation with "(source : <file name>)". When none covers it, answer from your own
        knowledge, with no source.""";

    private final ChatClient gemini;
    private final DriveVectorStore store;
    private final ObjectMapper json;

    public GeminiAnswerService(@Qualifier("geminiChatClient") ChatClient gemini, DriveVectorStore store, ObjectMapper json) {
        this.gemini = gemini;
        this.store = store;
        this.json = json;
    }

    // whether any Drive document is indexed (else the answers come without references: a warning says so)
    public boolean hasReferences() {
        return !store.isEmpty();
    }

    // question number (1..n, the list's order) -> its suggestion; a question left out, or answered with
    // letters it doesn't have, gets none (the trainer ticks it)
    public Map<Integer, Suggestion> suggest(List<Extracted> questions) {
        Map<Integer, Suggestion> out = new HashMap<>();
        for (int from = 0; from < questions.size(); from += BATCH)
            out.putAll(batch(questions, from, Math.min(questions.size(), from + BATCH)));
        return out;
    }

    private Map<Integer, Suggestion> batch(List<Extracted> questions, int from, int to) {
        StringBuilder text = new StringBuilder();
        List<String> queries = new ArrayList<>();
        for (int i = from; i < to; i++) {
            Extracted q = questions.get(i);
            text.append("Question ").append(i + 1).append('\n');
            if (q.context() != null)
                text.append("Contexte : ").append(q.context()).append('\n');
            text.append(q.stem()).append('\n');
            for (int o = 0; o < q.options().size(); o++)
                text.append((char) ('A' + o)).append(") ").append(q.options().get(o)).append('\n');
            text.append('\n');
            queries.add(q.stem() + "\n" + String.join("\n", q.options()));
        }
        List<Document> excerpts = excerpts(queries);
        boolean withReferences = !excerpts.isEmpty();
        if (withReferences) {
            text.append("REFERENCE DOCUMENTS\n\n");
            for (Document d : excerpts)
                text.append("[").append(d.getMetadata().getOrDefault(DriveVectorStore.FILE_NAME, "document")).append("]\n")
                    .append(d.getText()).append("\n\n");
        }
        GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
            .maxOutputTokens(24000)
            .responseMimeType("application/json")
            .responseSchema(AiAnswerService.SCHEMA)
            .build();
        ChatResponse response = gemini.prompt()
            .options(options)
            .system(withReferences ? AiAnswerService.SYSTEM + "\n" + REFERENCES : AiAnswerService.SYSTEM)
            .user(text.toString())
            .call()
            .chatResponse();
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null)
            return Map.of();
        return parse(response.getResult().getOutput().getText(), questions, from, to);
    }

    // the best excerpts for these questions: each question's closest ones, then the best of all, at most
    // PER_CALL; none when nothing is indexed or the search fails (the answers then come without)
    List<Document> excerpts(List<String> queries) {
        if (store.isEmpty())
            return List.of();
        Map<String, Document> best = new LinkedHashMap<>();
        try {
            for (List<Document> found : store.search(queries, PER_QUESTION, MIN_SCORE))
                for (Document d : found)
                    best.merge(d.getId(), d, (a, b) -> score(a) >= score(b) ? a : b);
        } catch (RuntimeException e) {
            log.warn("Drive search failed: answering without references", e);
            return List.of();
        }
        return best.values().stream().sorted(Comparator.comparingDouble(GeminiAnswerService::score).reversed())
            .limit(PER_CALL).toList();
    }

    private static double score(Document d) {
        return d.getScore() == null ? 0 : d.getScore();
    }

    // Gemini's answers to questions from..to-1, checked as AiAnswerService checks OpenAI's
    Map<Integer, Suggestion> parse(String text, List<Extracted> questions, int from, int to) {
        Map<Integer, Suggestion> out = new HashMap<>();
        try {
            JsonNode root = json.readTree(text);
            for (JsonNode a : root.path("answers")) {
                int no = a.path("no").asInt(-1);
                if (no < from + 1 || no > to)
                    continue;
                int optionCount = questions.get(no - 1).options().size();
                TreeSet<Character> letters = new TreeSet<>();
                boolean valid = true;
                for (JsonNode l : a.path("letters")) {
                    String s = l.asText().strip().toUpperCase();
                    if (s.length() != 1 || s.charAt(0) < 'A' || s.charAt(0) - 'A' >= optionCount)
                        valid = false;
                    else
                        letters.add(s.charAt(0));
                }
                if (!valid || letters.isEmpty())
                    continue;
                StringBuilder sorted = new StringBuilder();
                letters.forEach(sorted::append);
                String why = a.path("explanation").asText("").strip();
                out.put(no, new Suggestion(sorted.toString(), why.isEmpty() ? null : why));
            }
        } catch (IOException | RuntimeException e) {
            log.warn("Gemini's answers were unreadable", e);
        }
        return out;
    }
}
