package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// Proposes the correct options of questions that came without a key (a test from photos, DESIGN D-70),
// each with a short reason, for the trainer to check on the review screen: they fill the draft key,
// never a published one. For now a plain model call on the questions alone; later it answers from the
// formation's course documents (RAG, like AskService), behind this same method.
@Service
public class AiAnswerService {

    private static final Logger log = LoggerFactory.getLogger(AiAnswerService.class);

    // sorted letters ("AC") and the reason, in French
    public record Suggestion(String letters, String explanation) {}

    // questions per call: the reply stays well under the token limit
    static final int BATCH = 30;

    static final String SYSTEM = """
        You are an experienced teacher preparing Moroccan nursing students (ISPITS entrance and
        professional exams) for French multiple-choice questions (QCM). For each question, choose the
        correct option or options (a question may have several correct options), by their letter: A for
        the first option, B for the second, and so on. "explanation": one or two short sentences in French
        saying why, so a trainer can check your answer quickly. Answer every question.""";

    static final String SCHEMA = """
        {"type": "object", "additionalProperties": false, "required": ["answers"], "properties": {
          "answers": {"type": "array", "items": {"type": "object", "additionalProperties": false,
            "required": ["no", "letters", "explanation"], "properties": {
              "no": {"type": "integer"}, "letters": {"type": "array", "items": {"type": "string"}},
              "explanation": {"type": "string"}}}}}}""";

    private final ChatModel chatModel;
    private final ObjectMapper json;
    private final String model;

    public AiAnswerService(ChatModel chatModel, ObjectMapper json,
                           @Value("${app.exam-images.answer-model:gpt-4o}") String model) {
        this.chatModel = chatModel;
        this.json = json;
        this.model = model;
    }

    // question number (1..n, the list's order) -> its suggestion; a question the model left out, or
    // answered with letters it doesn't have, gets none (the trainer ticks it)
    public Map<Integer, Suggestion> suggest(List<Extracted> questions) {
        Map<Integer, Suggestion> out = new HashMap<>();
        for (int from = 0; from < questions.size(); from += BATCH)
            out.putAll(batch(questions, from, Math.min(questions.size(), from + BATCH)));
        return out;
    }

    private Map<Integer, Suggestion> batch(List<Extracted> questions, int from, int to) {
        StringBuilder text = new StringBuilder();
        for (int i = from; i < to; i++) {
            Extracted q = questions.get(i);
            text.append("Question ").append(i + 1).append('\n');
            if (q.context() != null)
                text.append("Contexte : ").append(q.context()).append('\n');
            text.append(q.stem()).append('\n');
            for (int o = 0; o < q.options().size(); o++)
                text.append((char) ('A' + o)).append(") ").append(q.options().get(o)).append('\n');
            text.append('\n');
        }
        OpenAiChatOptions options = OpenAiChatOptions.builder()
            .model(model)
            .temperature(0.0)
            .maxTokens(8000)
            .responseFormat(ResponseFormat.builder().type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(ResponseFormat.JsonSchema.builder().name("answers").schema(SCHEMA).strict(true).build()).build())
            .build();
        ChatResponse response = chatModel.call(new Prompt(List.of(new SystemMessage(SYSTEM), new UserMessage(text.toString())), options));
        Map<Integer, Suggestion> out = new HashMap<>();
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null)
            return out;
        try {
            JsonNode root = json.readTree(response.getResult().getOutput().getText());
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
            log.warn("the model's answers were unreadable", e);
        }
        return out;
    }

    // the numbers of the questions left without a suggestion, for the review's warning
    static List<Integer> missing(int count, Map<Integer, Suggestion> suggestions) {
        List<Integer> out = new ArrayList<>();
        for (int no = 1; no <= count; no++)
            if (!suggestions.containsKey(no))
                out.add(no);
        return out;
    }
}
