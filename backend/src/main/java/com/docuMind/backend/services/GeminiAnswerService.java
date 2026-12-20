package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.document.Document;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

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

    // questions per call (fewer than AiAnswerService's 30: the excerpts make the prompt longer; the calls
    // run side by side, so smaller batches also come back sooner)
    static final int BATCH = 10;
    // excerpts: per question, closeness needed, and in all per call (each question's best one first)
    static final int PER_QUESTION = 3;
    static final double MIN_SCORE = 0.55;
    static final int PER_CALL = 20;
    // calls to Gemini at the same time, all tests together (6 batches = 90 questions in one round); idle
    // threads end, and none keeps the server from stopping
    static final int PARALLEL = 6;
    private static final ExecutorService CALLS = calls();

    private static ExecutorService calls() {
        AtomicInteger n = new AtomicInteger();
        ThreadPoolExecutor pool = new ThreadPoolExecutor(PARALLEL, PARALLEL, 60, TimeUnit.SECONDS, new LinkedBlockingQueue<>(), r -> {
            Thread t = new Thread(r, "gemini-answers-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        });
        pool.allowCoreThreadTimeOut(true);
        return pool;
    }

    static final String REFERENCES = """
        REFERENCE DOCUMENTS follow the questions: excerpts of the trainer's course documents, each with its
        file name. When an excerpt covers a question, base your answer on it (it wins over your own memory)
        and end the explanation with "(source : <file name>)". When none covers it, answer from your own
        knowledge, with no source.""";

    private final ChatClient gemini;
    private final DriveVectorStore store;
    private final ObjectMapper json;
    // the model that answers (GEMINI_ANSWER_MODEL); blank: the one that read the photos (GEMINI_CHAT_MODEL)
    private final String model;

    public GeminiAnswerService(ChatClient gemini, DriveVectorStore store, ObjectMapper json) {
        this(gemini, store, json, null);
    }

    @Autowired
    public GeminiAnswerService(@Qualifier("geminiChatClient") ChatClient gemini, DriveVectorStore store, ObjectMapper json,
                               @Value("${app.gemini.answer-model:}") String model) {
        this.gemini = gemini;
        this.store = store;
        this.json = json;
        this.model = StringUtils.hasText(model) ? model.strip() : null;
    }

    // whether any Drive document is indexed (else the answers come without references: a warning says so)
    public boolean hasReferences() {
        return !store.isEmpty();
    }

    // question number (1..n, the list's order) -> its suggestion; a question left out, or answered with
    // letters it doesn't have, gets none (the trainer ticks it). The batches are asked at the same time
    // (a 60-question test waits for one call, not four in a row); a batch that fails leaves only its own
    // questions without a suggestion, and when all fail there is none (the key is then ticked by hand)
    public Map<Integer, Suggestion> suggest(List<Extracted> questions) {
        return suggest(questions, null);
    }

    // the same with this model (null: GEMINI_ANSWER_MODEL): "Vérifier avec Gemini Neon" (D-75)
    public Map<Integer, Suggestion> suggest(List<Extracted> questions, String model) {
        String answering = model != null ? model : this.model;
        List<CompletableFuture<Map<Integer, Suggestion>>> calls = new ArrayList<>();
        for (int from = 0; from < questions.size(); from += BATCH) {
            int first = from, end = Math.min(questions.size(), from + BATCH);
            calls.add(CompletableFuture.supplyAsync(() -> batch(questions, first, end, answering), CALLS).exceptionally(e -> {
                log.warn("Gemini's answers to questions {} to {} failed", first + 1, end, e);
                return Map.of();
            }));
        }
        Map<Integer, Suggestion> out = new HashMap<>();
        calls.forEach(c -> out.putAll(c.join()));
        return out;
    }

    private Map<Integer, Suggestion> batch(List<Extracted> questions, int from, int to, String model) {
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
            .model(model)   // null: the client's model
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

    // the excerpts for these questions, at most PER_CALL: every question's closest one first, then every
    // question's second, and so on (so no question's excerpts are crowded out by another's); one passage
    // once, even when two copies of a file hold it; none when nothing is indexed or the search fails (the
    // answers then come without)
    List<Document> excerpts(List<String> queries) {
        if (store.isEmpty())
            return List.of();
        List<List<Document>> found;
        try {
            found = store.search(queries, PER_QUESTION, MIN_SCORE).stream()
                .map(l -> l.stream().sorted(Comparator.comparingDouble(GeminiAnswerService::score).reversed()).toList())
                .toList();
        } catch (RuntimeException e) {
            log.warn("Drive search failed: answering without references", e);
            return List.of();
        }
        Map<String, Document> kept = new LinkedHashMap<>();   // the passage's text -> it
        for (int rank = 0; rank < PER_QUESTION && kept.size() < PER_CALL; rank++)
            for (List<Document> forOne : found)
                if (rank < forOne.size() && kept.size() < PER_CALL)
                    kept.putIfAbsent(passage(forOne.get(rank)), forOne.get(rank));
        return List.copyOf(kept.values());
    }

    private static double score(Document d) {
        return d.getScore() == null ? 0 : d.getScore();
    }

    // a passage's text, spaces aside: the same in a file and in its copy
    private static String passage(Document d) {
        return d.getText() == null ? d.getId() : d.getText().replaceAll("\\s+", " ").strip();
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
