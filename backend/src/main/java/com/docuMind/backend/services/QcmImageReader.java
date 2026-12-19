package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.content.Media;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeType;

import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// Reads the questions of a test from photos of its pages (docs/DESIGN.md D-70): every page in one call
// to a vision model (a question may run onto the next page), with a strict JSON schema like the text
// reading (QcmExtractionService). Handwritten ticks and circled answers are left out: the answers come
// apart (AiAnswerService), and the trainer checks both. A part the model could not read is reported
// per question, so the review screen flags its card.
@Service
public class QcmImageReader {

    // a photo as sent: its bytes and type (image/jpeg, image/png or image/webp)
    public record Image(byte[] data, String mimeType) {}

    // the questions read (null on failure), what to check on each card, or why it failed
    public record Result(List<Extracted> questions, List<String> warnings, String error, boolean truncated) {}

    static final String SYSTEM = """
        You read PHOTOS of the pages of a French multiple-choice exam (QCM), given in page order, and turn
        them into JSON. Rules:
        - Copy the wording EXACTLY as printed: no rephrasing, no spelling or grammar fixes, no translation.
        - One item per question, in the order they appear across the pages. A question or its options may
          continue on the next photo: join them into one item. "sourceNo" is the number printed before the
          question (null if none). Section titles are not questions.
        - "stem": the question text, without its number.
        - "options": the answer choices in their order, WITHOUT their label (A), a., 1-, etc.).
        - "context": a case or text shared by several questions (e.g. "Cas clinique ..."), copied exactly
          into each question it applies to; null otherwise.
        - "topic": the nursing subject the question tests, 1 to 3 words in French (e.g. "Pharmacologie",
          "Soins d'urgence"). Reuse one of the KNOWN TOPICS when it fits; otherwise make a short new one.
        - NEVER output answers: ignore ticks, crosses, circles, highlights or handwriting that mark an option,
          and any line giving the answers.
        - "unreadable": if a word or a part of this question is blurred, cut off or hard to read, a short
          note in French saying which part (e.g. "fin de l'option C coupée"), and write your best reading;
          null when everything is clear.
        - Ignore page headers and footers, instructions, page numbers and anything that is not a question.""";

    static final String SCHEMA = """
        {"type": "object", "additionalProperties": false, "required": ["questions"], "properties": {
          "questions": {"type": "array", "items": {"type": "object", "additionalProperties": false,
            "required": ["sourceNo", "context", "stem", "options", "topic", "unreadable"], "properties": {
              "sourceNo": {"type": ["integer", "null"]}, "context": {"type": ["string", "null"]},
              "stem": {"type": "string"}, "options": {"type": "array", "items": {"type": "string"}},
              "topic": {"type": ["string", "null"]}, "unreadable": {"type": ["string", "null"]}}}}}}""";

    private final ChatModel chatModel;
    private final ObjectMapper json;
    private final String model;

    public QcmImageReader(ChatModel chatModel, ObjectMapper json,
                          @Value("${app.exam-images.vision-model:gpt-4o}") String model) {
        this.chatModel = chatModel;
        this.json = json;
        this.model = model;
    }

    public Result read(List<Image> images, List<String> topics) {
        List<Media> media = images.stream()
            .map(i -> new Media(MimeType.valueOf(i.mimeType()), new ByteArrayResource(i.data()))).toList();
        String known = topics.isEmpty() ? "(none yet)" : String.join(", ", topics);
        OpenAiChatOptions options = OpenAiChatOptions.builder()
            .model(model)
            .temperature(0.0)
            .maxTokens(16000)
            .responseFormat(ResponseFormat.builder().type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(ResponseFormat.JsonSchema.builder().name("qcm_photos").schema(SCHEMA).strict(true).build()).build())
            .build();
        ChatResponse response = chatModel.call(new Prompt(List.of(new SystemMessage(SYSTEM),
            UserMessage.builder().text("KNOWN TOPICS: " + known + "\n\nThe " + images.size() + " photos follow, in page order.")
                .media(media).build()),
            options));
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null)
            return new Result(null, List.of(), "Réponse vide du modèle.", false);
        String finish = response.getResult().getMetadata() == null ? null : response.getResult().getMetadata().getFinishReason();
        if (finish != null && finish.equalsIgnoreCase("length"))
            return new Result(null, List.of(), null, true);
        try {
            JsonNode root = json.readTree(response.getResult().getOutput().getText());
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
            return new Result(out, warnings, null, false);
        } catch (IOException | RuntimeException e) {
            return new Result(null, List.of(), "Réponse illisible du modèle.", false);
        }
    }
}
