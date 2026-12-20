package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.common.GoogleGenAiThinkingLevel;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;

import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// "Vérifier avec Google" (docs/DESIGN.md D-73), its first step: Gemini reads the questions from the
// photos of a test's pages, as QcmImageReader does with OpenAI, with the same instructions and the same
// JSON (so the same result, checked and saved the same way; only the schema's form differs): every page in one multimodal call, the
// wording copied exactly, no answers, a part hard to read flagged on its question's card.
@Service
public class GeminiPhotoReader {

    // QcmImageReader's JSON, written for Gemini: Spring AI turns the schema into the Gemini SDK's Schema,
    // which takes no "type": [..., "null"]; a field that would be null is left out instead (the four not
    // in "required"), and parse() reads a missing field as null
    static final String SCHEMA = """
        {"type": "object", "required": ["questions"], "properties": {
          "questions": {"type": "array", "items": {"type": "object", "required": ["stem", "options"], "properties": {
            "sourceNo": {"type": "integer"}, "context": {"type": "string"},
            "stem": {"type": "string"}, "options": {"type": "array", "items": {"type": "string"}},
            "topic": {"type": "string"}, "unreadable": {"type": "string"}}}}}}""";

    // what "null" means here
    static final String LEAVE_OUT = "\n- A field that would be null (sourceNo, context, topic, unreadable) is left out.";

    private final ChatClient gemini;
    private final ObjectMapper json;

    public GeminiPhotoReader(@Qualifier("geminiChatClient") ChatClient gemini, ObjectMapper json) {
        this.gemini = gemini;
        this.json = json;
    }

    public QcmImageReader.Result read(List<QcmImageReader.Image> images, List<String> topics) {
        return read(images, topics, null);
    }

    // the same with this model (null: the client's own, GEMINI_CHAT_MODEL): "Vérifier avec Gemini Neon" (D-75)
    public QcmImageReader.Result read(List<QcmImageReader.Image> images, List<String> topics, String model) {
        String known = topics.isEmpty() ? "(none yet)" : String.join(", ", topics);
        // a transcription: little thinking (LOW: Gemini 3 has thinking levels, and Pro models refuse MINIMAL),
        // room for a long test (the default is 2048 tokens), and Gemini 3's own temperature (below 1.0 it
        // can loop until the output limit)
        GoogleGenAiChatOptions options = GoogleGenAiChatOptions.builder()
            .model(model)
            .maxOutputTokens(32000)
            .thinkingLevel(GoogleGenAiThinkingLevel.LOW)
            .responseMimeType("application/json")
            .responseSchema(SCHEMA)
            .build();
        ChatResponse response = gemini.prompt()
            .options(options)
            .system(QcmImageReader.SYSTEM + LEAVE_OUT)
            .user(u -> {
                u.text("KNOWN TOPICS: " + known + "\n\nThe " + images.size() + " photos follow, in page order.");
                images.forEach(i -> u.media(MimeType.valueOf(i.mimeType()), new ByteArrayResource(i.data())));
            })
            .call()
            .chatResponse();
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null)
            return new QcmImageReader.Result(null, List.of(), "Réponse vide de Gemini.", false);
        String finish = response.getResult().getMetadata() == null ? null : response.getResult().getMetadata().getFinishReason();
        if (finish != null && finish.toUpperCase().contains("MAX_TOKENS"))
            return new QcmImageReader.Result(null, List.of(), null, true);
        return parse(response.getResult().getOutput().getText());
    }

    // the questions of Gemini's JSON, as QcmImageReader reads OpenAI's
    QcmImageReader.Result parse(String text) {
        try {
            JsonNode root = json.readTree(text);
            List<Extracted> out = new ArrayList<>();
            List<String> warnings = new ArrayList<>();
            for (JsonNode q : root.path("questions")) {
                List<String> opts = new ArrayList<>();
                q.path("options").forEach(o -> opts.add(o.asText()));
                out.add(new Extracted(q.path("sourceNo").isInt() ? q.get("sourceNo").asInt() : null,
                    q.path("context").isTextual() ? q.get("context").asText() : null,
                    q.path("stem").asText(""), opts,
                    q.path("topic").isTextual() ? q.get("topic").asText() : null));
                String unreadable = q.path("unreadable").isTextual() ? q.get("unreadable").asText().strip() : "";
                if (!unreadable.isEmpty())   // "Question N :" puts it on its card
                    warnings.add("Question " + out.size() + " : difficile à lire sur la photo (" + unreadable + ").");
            }
            return new QcmImageReader.Result(out, warnings, null, false);
        } catch (IOException | RuntimeException e) {
            return new QcmImageReader.Result(null, List.of(), "Réponse illisible de Gemini.", false);
        }
    }
}
