package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.ResponseFormat;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.FileContent;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// Reads the questions of an exam's test PDF in the background (docs/DESIGN.md §4.1, EXAM_PLAN.md
// slice 2): PDFBox text, answer lines dropped, gpt-4o-mini with a strict JSON schema (wording kept
// exactly, never an answer), marks stripped, validated (one retry), warnings for the review. The
// exam goes EXTRACTING -> DRAFT, or EXTRACTION_FAILED with a reason in French. A result is saved only
// if the exam still waits for this run (a re-run or a deletion meanwhile wins). If the answer PDF is
// already there, its highlights fill the draft key.
@Service
public class QcmExtractionService {

    private static final Logger log = LoggerFactory.getLogger(QcmExtractionService.class);

    // fired by ExamService once the exam is committed with this run id
    public record Requested(String examId, String run) {}

    // what a run gives: questions and warnings, or the reason it failed
    public record Outcome(List<Extracted> questions, List<String> warnings, String error) {
        static Outcome failed(String error) { return new Outcome(List.of(), List.of(), error); }
    }

    static final String SYSTEM = """
        You turn the text of a French multiple-choice exam (QCM) into JSON. Rules:
        - Copy the wording EXACTLY as in the source: no rephrasing, no spelling or grammar fixes, no translation.
        - One item per question, in the order they appear. "sourceNo" is the number printed before the question (null if none). Section titles are not questions.
        - "stem": the question text, without its number.
        - "options": the answer choices in their order, WITHOUT their label (A), a., 1-, etc.).
        - "context": a case or text shared by several questions (e.g. "Cas clinique ..."), copied exactly into
          each question it applies to; null otherwise.
        - "topic": the nursing subject the question tests, 1 to 3 words in French (e.g. "Pharmacologie",
          "Soins d'urgence"). Reuse one of the KNOWN TOPICS when it fits; otherwise make a short new one.
        - NEVER output answers: leave out any line giving the answer and remove any mark that shows a correct
          option (for example "(bonne réponse)", "✓", "*", "(vrai)").
        - Ignore page headers and footers, instructions and page numbers.""";

    static final String SCHEMA = """
        {"type": "object", "additionalProperties": false, "required": ["questions"], "properties": {
          "questions": {"type": "array", "items": {"type": "object", "additionalProperties": false,
            "required": ["sourceNo", "context", "stem", "options", "topic"], "properties": {
              "sourceNo": {"type": ["integer", "null"]}, "context": {"type": ["string", "null"]},
              "stem": {"type": "string"}, "options": {"type": "array", "items": {"type": "string"}},
              "topic": {"type": ["string", "null"]}}}}}}""";

    static final String TOO_LONG = "Sujet trop long : découpez-le en plusieurs tests.";
    static final String UNREADABLE = "Le fichier n'est pas un PDF lisible.";
    static final String CRASHED = "La lecture du sujet a échoué. Relancez-la, ou saisissez les questions à la main.";

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final FileContentRepository fileContentRepository;
    private final AnswerPdfKeyReader keyReader;
    private final ChatModel chatModel;
    private final ObjectMapper json;
    private final TransactionTemplate tx;

    public QcmExtractionService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                                AnswerKeyRepository answerKeyRepository, FileContentRepository fileContentRepository,
                                AnswerPdfKeyReader keyReader, ChatModel chatModel, ObjectMapper json, TransactionTemplate tx) {
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.fileContentRepository = fileContentRepository;
        this.keyReader = keyReader;
        this.chatModel = chatModel;
        this.json = json;
        this.tx = tx;
    }

    @Async("extractionExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onRequested(Requested event) {
        run(event.examId(), event.run());
    }

    void run(String examId, String run) {
        Exam exam = examRepository.findById(examId).orElse(null);
        if (exam == null || !run.equals(exam.getExtractionRun()))
            return;
        Outcome outcome;
        try {
            byte[] pdf = fileContentRepository.findById(exam.getQcmFileId()).map(FileContent::getData).orElse(null);
            outcome = pdf == null ? Outcome.failed(UNREADABLE)
                : extract(pdf, questionRepository.findTopicsOfTenant(exam.getTenantId()));
        } catch (RuntimeException e) {
            log.warn("extraction of exam {} failed", examId, e);
            outcome = Outcome.failed(CRASHED);
        }
        save(exam.getId(), exam.getTenantId(), run, outcome);
    }

    // the questions of a test PDF; topics: the formation's existing ones, for the model to reuse
    public Outcome extract(byte[] pdf, List<String> topics) {
        String text;
        int pages;
        try (PDDocument doc = PDDocument.load(pdf)) {
            pages = doc.getNumberOfPages();
            text = new PDFTextStripper().getText(doc);
        } catch (IOException e) {
            return Outcome.failed(UNREADABLE);
        }
        if (QcmText.looksScanned(text, pages))
            return Outcome.failed(QcmText.SCANNED);
        QcmText.Filtered filtered = QcmText.dropAnswerLines(text);

        List<Extracted> questions = List.of();
        List<String> errors = List.of();
        List<String> removed = new ArrayList<>();
        for (int attempt = 1; attempt <= 2; attempt++) {
            Reply reply = ask(filtered.text(), topics);
            if (reply.truncated())
                return Outcome.failed(TOO_LONG);
            removed = new ArrayList<>();
            questions = reply.questions() == null ? List.of() : QcmText.clean(reply.questions(), removed);
            errors = reply.questions() == null ? List.of("Réponse illisible du modèle.") : QcmText.errors(questions);
            if (errors.isEmpty())
                break;
            log.info("extraction attempt {} invalid: {}", attempt, errors);
        }
        if (!errors.isEmpty())
            return Outcome.failed("Les questions n'ont pas pu être lues correctement : "
                + String.join(" ", errors.subList(0, Math.min(errors.size(), 5))));

        List<String> warnings = QcmText.warnings(filtered.text(), questions, filtered.dropped(), removed);
        try {
            if (keyReader.read(pdf, asEntities("check", questions)).highlightedOptions() > 0)
                warnings.add(0, "Des options sont surlignées dans ce PDF : il ressemble à un corrigé, et les étudiants "
                    + "pourront l'ouvrir. Déposez plutôt la version sans réponses, et le corrigé à part.");
        } catch (IOException | RuntimeException e) {
            log.debug("highlight check skipped", e);
        }
        return new Outcome(questions, warnings, null);
    }

    record Reply(List<Extracted> questions, boolean truncated) {}

    private Reply ask(String source, List<String> topics) {
        String known = topics.isEmpty() ? "(none yet)" : String.join(", ", topics);
        OpenAiChatOptions options = OpenAiChatOptions.builder()
            .model("gpt-4o-mini")
            .temperature(0.0)
            .maxTokens(16000)
            .responseFormat(ResponseFormat.builder().type(ResponseFormat.Type.JSON_SCHEMA)
                .jsonSchema(ResponseFormat.JsonSchema.builder().name("qcm").schema(SCHEMA).strict(true).build()).build())
            .build();
        ChatResponse response = chatModel.call(new Prompt(List.of(new SystemMessage(SYSTEM),
            new UserMessage("KNOWN TOPICS: " + known + "\n\nQCM TEXT:\n" + source)), options));
        if (response == null || response.getResult() == null || response.getResult().getOutput() == null)
            return new Reply(null, false);
        String finish = response.getResult().getMetadata() == null ? null : response.getResult().getMetadata().getFinishReason();
        if (finish != null && finish.equalsIgnoreCase("length"))
            return new Reply(null, true);
        try {
            JsonNode root = json.readTree(response.getResult().getOutput().getText());
            List<Extracted> out = new ArrayList<>();
            for (JsonNode q : root.path("questions")) {
                List<String> opts = new ArrayList<>();
                q.path("options").forEach(o -> opts.add(o.asText()));
                out.add(new Extracted(q.path("sourceNo").isInt() ? q.get("sourceNo").asInt() : null,
                    q.path("context").isTextual() ? q.get("context").asText() : null,
                    q.path("stem").asText(""), opts,
                    q.path("topic").isTextual() ? q.get("topic").asText() : null));
            }
            return new Reply(out, false);
        } catch (IOException | RuntimeException e) {
            return new Reply(null, false);
        }
    }

    private void save(String examId, String tenantId, String run, Outcome outcome) {
        tx.executeWithoutResult(status -> {
            Exam exam = examRepository.lockForWrite(examId, tenantId).orElse(null);
            if (exam == null || !run.equals(exam.getExtractionRun()) || exam.getStatus() != ExamStatus.EXTRACTING)
                return;
            if (outcome.error() != null) {
                exam.setStatus(ExamStatus.EXTRACTION_FAILED);
                exam.setExtractionError(outcome.error());
                exam.setExtractionWarnings(null);
                examRepository.save(exam);
                return;
            }
            List<ExamQuestion> questions = asEntities(examId, outcome.questions());
            questionRepository.deleteAllOfExam(examId);
            answerKeyRepository.deleteAllOfExam(examId);
            questionRepository.saveAll(questions);
            List<String> warnings = new ArrayList<>(outcome.warnings());
            if (exam.getCorrectionFileId() != null)
                warnings.addAll(draftKeyFromAnswerPdf(examId, exam.getCorrectionFileId(), questions));
            exam.setStatus(ExamStatus.DRAFT);
            exam.setExtractionError(null);
            exam.setExtractionWarnings(warnings);
            examRepository.save(exam);
        });
    }

    // the answer PDF was uploaded before the questions were read: its highlights fill the draft key
    private List<String> draftKeyFromAnswerPdf(String examId, String fileId, List<ExamQuestion> questions) {
        try {
            byte[] pdf = fileContentRepository.findById(fileId).map(FileContent::getData).orElse(null);
            if (pdf == null)
                return List.of();
            AnswerPdfKeyReader.Result result = keyReader.read(pdf, questions);
            List<AnswerKey> rows = new ArrayList<>();
            for (Map.Entry<Integer, String> e : result.letters().entrySet())
                rows.add(new AnswerKey(examId, e.getKey(), e.getValue(), false));
            answerKeyRepository.saveAll(rows);
            return result.warnings();
        } catch (IOException | RuntimeException e) {
            log.warn("answer PDF of exam {} unreadable", examId, e);
            return List.of("Le PDF du corrigé n'a pas pu être lu : saisissez le corrigé à la main.");
        }
    }

    static List<ExamQuestion> asEntities(String examId, List<Extracted> questions) {
        List<ExamQuestion> out = new ArrayList<>();
        for (int i = 0; i < questions.size(); i++) {
            Extracted q = questions.get(i);
            out.add(new ExamQuestion(examId, i + 1, q.sourceNo(), q.context(), q.stem(), q.options(), q.topic()));
        }
        return out;
    }
}
