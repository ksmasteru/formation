package com.docuMind.backend.services;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;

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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.support.TransactionTemplate;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamImage;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.FileContent;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamImageRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.QcmFormat.KeyDraft;
import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

// Reads the questions of an exam's file in the background (docs/DESIGN.md §4.1, EXAM_PLAN.md slices 2
// and 6): a PDF (PDFBox text without headers and footers) or a Word file (DocxText, D-53), cut at the
// RÉPONSES section (the answers never reach the model), answer lines dropped. A file in the standard format (QcmFormat) is read by code,
// with no AI call (D-48); any other goes to gpt-4o-mini with a strict JSON schema (wording kept
// exactly, never an answer), validated with one retry (D-49). Marks stripped, warnings for the review.
// The draft key comes from the RÉPONSES section, else from the answer PDF already uploaded, else from
// highlights in this PDF (D-50). The exam goes EXTRACTING -> DRAFT, or EXTRACTION_FAILED with a reason
// in French. A result is saved only if the exam still waits for this run (a re-run or a deletion
// meanwhile wins). A test from photos (D-70) has no file: its images are read by a vision model
// (QcmImageReader) and its draft key is proposed by AiAnswerService, for the trainer to check.
@Service
public class QcmExtractionService {

    private static final Logger log = LoggerFactory.getLogger(QcmExtractionService.class);

    // fired by ExamService once the exam is committed with this run id
    public record Requested(String examId, String run, Engine engine) {
        public Requested(String examId, String run) {
            this(examId, run, Engine.OPENAI);
        }
    }

    // who reads a test from photos (D-73): OpenAI ("Terminer", "Relire les photos"), or Gemini with the
    // Google Drive documents ("Vérifier avec Google"), or Gemini's Neon model the same way ("Vérifier avec
    // Gemini Neon", D-75). Files are always read by the code or OpenAI.
    public enum Engine { OPENAI, GOOGLE, NEON }

    // who read the questions: the code (standard format) or the model
    public enum Reader { FORMAT, AI }

    // where the draft key comes from (the answer PDF uploaded apart wins over HIGHLIGHTS, see save)
    public enum KeySource { NONE, ANSWERS_SECTION, HIGHLIGHTS, AI }

    // what a run gives: questions, warnings and a draft key, or the reason it failed. keyWarnings go
    // with the key: shown only if that key is the one used
    // suggestions: the AI's answer and reason per question number (KeySource.AI only)
    public record Outcome(List<Extracted> questions, List<String> warnings, String error, Reader reader,
                          List<KeyDraft> key, KeySource keySource, List<String> keyWarnings,
                          Map<Integer, AiAnswerService.Suggestion> suggestions) {
        public Outcome(List<Extracted> questions, List<String> warnings, String error, Reader reader,
                       List<KeyDraft> key, KeySource keySource, List<String> keyWarnings) {
            this(questions, warnings, error, reader, key, keySource, keyWarnings, Map.of());
        }

        static Outcome failed(String error) {
            return new Outcome(List.of(), List.of(), error, null, List.of(), KeySource.NONE, List.of());
        }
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
    static final String UNREADABLE_WORD = "Le fichier Word n'a pas pu être lu : enregistrez-le de nouveau en .docx depuis Word.";
    static final String EMPTY_WORD = "Le fichier Word ne contient pas de texte.";
    static final String CRASHED = "La lecture du sujet a échoué. Relancez-la, ou saisissez les questions à la main.";
    static final String NO_KEY = "Ce PDF n'a pas de section RÉPONSES : cochez les bonnes réponses à la main, "
        + "ou déposez le PDF corrigé surligné.";
    static final String NO_IMAGES = "Aucune photo n'a été envoyée pour ce test.";
    static final String TOO_LONG_IMAGES = "Trop de questions pour une seule lecture : faites un test par groupe de pages.";
    static final String FROM_AI = "Réponses proposées par l'IA : vérifiez chaque réponse (et son explication) avant de publier.";
    static final String NO_AI_ANSWERS = "Les réponses n'ont pas pu être proposées par l'IA : cochez-les à la main.";
    static final String FROM_HIGHLIGHTS = "Corrigé rempli depuis les surlignages du PDF : vérifiez chaque réponse.";
    // "Vérifier avec Google" (D-73)
    static final String READ_BY_AI = "Questions lues sur les photos par l'IA : comparez chaque carte avec sa photo.";
    static final String READ_BY_GOOGLE = "Questions lues sur les photos par Gemini (Google) : comparez chaque carte avec sa photo.";
    static final String FROM_GOOGLE = "Réponses proposées par Gemini (Google), à partir de vos documents Google Drive quand ils "
        + "couvrent la question (la source est alors citée) : vérifiez chaque réponse (et son explication) avant de publier.";
    static final String NO_DRIVE_DOCUMENTS = "Aucun document Google Drive n'est encore indexé : Gemini a répondu sans vos documents "
        + "de référence (synchronisez le dossier : POST /api/rag/sync-drive).";
    static final String NO_GOOGLE = "Gemini n'est pas disponible sur ce serveur : utilisez « Terminer et lire le sujet ».";
    // "Vérifier avec Gemini Neon" (D-75)
    static final String READ_BY_NEON = "Questions lues sur les photos par Gemini Neon (Google) : comparez chaque carte avec sa photo.";
    static final String FROM_NEON = "Réponses proposées par Gemini Neon (Google), à partir de vos documents Google Drive quand ils "
        + "couvrent la question (la source est alors citée) : vérifiez chaque réponse (et son explication) avant de publier.";

    // the model "Vérifier avec Gemini Neon" reads and answers with (GEMINI_NEON_MODEL)
    @Value("${app.gemini.neon-model:gemini-4-neon}")
    String neonModel = "gemini-4-neon";

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final FileContentRepository fileContentRepository;
    private final AnswerPdfKeyReader keyReader;
    private final ChatModel chatModel;
    private final ObjectMapper json;
    private final TransactionTemplate tx;
    private final NotificationService notificationService;
    private final ThemeService themeService;
    private final ExamImageRepository imageRepository;
    private final QcmImageReader imageReader;
    private final AiAnswerService answerService;
    // "Vérifier avec Google" (D-73); null where it isn't wired (the unit tests' constructor)
    private final GeminiPhotoReader geminiReader;
    private final GeminiAnswerService geminiAnswers;

    public QcmExtractionService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                                AnswerKeyRepository answerKeyRepository, FileContentRepository fileContentRepository,
                                AnswerPdfKeyReader keyReader, ChatModel chatModel, ObjectMapper json, TransactionTemplate tx,
                                NotificationService notificationService, ThemeService themeService,
                                ExamImageRepository imageRepository, QcmImageReader imageReader, AiAnswerService answerService) {
        this(examRepository, questionRepository, answerKeyRepository, fileContentRepository, keyReader, chatModel, json, tx,
            notificationService, themeService, imageRepository, imageReader, answerService, null, null);
    }

    @Autowired
    public QcmExtractionService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                                AnswerKeyRepository answerKeyRepository, FileContentRepository fileContentRepository,
                                AnswerPdfKeyReader keyReader, ChatModel chatModel, ObjectMapper json, TransactionTemplate tx,
                                NotificationService notificationService, ThemeService themeService,
                                ExamImageRepository imageRepository, QcmImageReader imageReader, AiAnswerService answerService,
                                GeminiPhotoReader geminiReader, GeminiAnswerService geminiAnswers) {
        this.geminiReader = geminiReader;
        this.geminiAnswers = geminiAnswers;
        this.imageRepository = imageRepository;
        this.imageReader = imageReader;
        this.answerService = answerService;
        this.themeService = themeService;
        this.notificationService = notificationService;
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
        run(event.examId(), event.run(), event.engine());
    }

    void run(String examId, String run) {
        run(examId, run, Engine.OPENAI);
    }

    void run(String examId, String run, Engine engine) {
        Exam exam = examRepository.findById(examId).orElse(null);
        if (exam == null || !run.equals(exam.getExtractionRun()))
            return;
        Outcome outcome;
        try {
            List<String> topics = exam.getBranch() != null ? themeService.namesIn(exam.getTenantId(), exam.getBranch())
                : questionRepository.findTopicsOfTenant(exam.getTenantId());
            if (exam.getQcmFileId() == null)   // a test from photos (D-70), read by OpenAI or by Gemini (D-73)
                outcome = switch (engine) {
                    case GOOGLE -> extractImagesWithGoogle(images(examId), topics);
                    case NEON -> extractImagesWithNeon(images(examId), topics);
                    case OPENAI -> extractImages(images(examId), topics);
                };
            else {
                byte[] file = fileContentRepository.findById(exam.getQcmFileId()).map(FileContent::getData).orElse(null);
                outcome = file == null ? Outcome.failed(UNREADABLE) : extract(file, topics);
            }
        } catch (RuntimeException e) {
            log.warn("extraction of exam {} failed", examId, e);
            outcome = Outcome.failed(CRASHED);
        }
        save(exam.getId(), exam.getTenantId(), run, outcome);
    }

    // the questions of a test file (a PDF, or a Word file: D-53) and its draft key; topics: the
    // formation's existing ones, for the model
    public Outcome extract(byte[] file, List<String> topics) {
        boolean word = DocxText.isDocx(file);
        List<String> pages;
        if (word) {
            // one "page": Word keeps its headers and footers out of the text
            try {
                pages = List.of(DocxText.text(file));
            } catch (IOException e) {
                return Outcome.failed(UNREADABLE_WORD);
            }
            if (pages.get(0).chars().noneMatch(Character::isLetter))
                return Outcome.failed(EMPTY_WORD);
        }
        else {
            int pageCount;
            try (PDDocument doc = PDDocument.load(file)) {
                pageCount = doc.getNumberOfPages();
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setPageEnd("\f");
                pages = List.of(stripper.getText(doc).split("\f"));
            } catch (IOException e) {
                return Outcome.failed(UNREADABLE);
            }
            if (QcmText.looksScanned(String.join("\n", pages), pageCount))
                return Outcome.failed(QcmText.SCANNED);
        }
        QcmFormat.Split split = QcmFormat.split(QcmFormat.withoutHeadersAndFooters(pages));
        QcmText.Filtered filtered = QcmText.dropAnswerLines(split.questions());

        // the standard format, read by code
        QcmFormat.Parsed parsed = QcmFormat.questions(filtered.text());
        List<String> removed = new ArrayList<>();
        List<Extracted> questions = QcmText.clean(parsed.questions(), removed);
        List<String> formatErrors = new ArrayList<>(parsed.errors());
        formatErrors.addAll(QcmText.errors(questions));
        List<String> warnings;
        Reader reader;
        if (formatErrors.isEmpty()) {
            reader = Reader.FORMAT;
            warnings = new ArrayList<>(parsed.warnings());
            warnings.addAll(QcmText.warnings(filtered.text(), questions, filtered.dropped(), removed));
        } else {
            // any other layout: the model reads the questions (never the RÉPONSES section)
            log.info("not in the standard format, read by the model: {}", formatErrors.subList(0, Math.min(3, formatErrors.size())));
            String why = String.join(" ", formatErrors.subList(0, Math.min(2, formatErrors.size())));
            Outcome ai = readWithModel(filtered, topics);
            if (ai.error() != null)   // after the model's minute: the uploader is told (D-60)
                return new Outcome(List.of(), List.of(), ai.error() + " (Format standard non reconnu : " + why + ")",
                    Reader.AI, List.of(), KeySource.NONE, List.of());
            reader = Reader.AI;
            questions = ai.questions();
            warnings = new ArrayList<>(ai.warnings());
            warnings.add(0, "Ce PDF ne suit pas le format standard (" + why + ") : ses questions ont été lues par l'IA. "
                + "Vérifiez-les avec soin.");
        }

        // the draft key
        if (split.answers() != null) {
            QcmFormat.Answers answers = QcmFormat.answers(split.answers());
            QcmFormat.Key key = QcmFormat.key(answers.lines(), questions);
            List<String> keyWarnings = new ArrayList<>(answers.warnings());
            keyWarnings.addAll(key.warnings());
            return new Outcome(questions, warnings, null, reader, key.rows(), KeySource.ANSWERS_SECTION, keyWarnings);
        }
        if (word)
            return new Outcome(questions, warnings, null, reader, List.of(), KeySource.NONE, List.of());
        try {
            AnswerPdfKeyReader.Result read = keyReader.read(file, asEntities("check", questions));
            if (read.highlightedOptions() > 0) {
                List<KeyDraft> rows = read.letters().entrySet().stream()
                    .map(e -> new KeyDraft(e.getKey(), e.getValue(), false)).toList();
                List<String> keyWarnings = new ArrayList<>(List.of(FROM_HIGHLIGHTS));
                keyWarnings.addAll(read.warnings());
                return new Outcome(questions, warnings, null, reader, rows, KeySource.HIGHLIGHTS, keyWarnings);
            }
        } catch (IOException | RuntimeException e) {
            log.debug("highlight check skipped", e);
        }
        return new Outcome(questions, warnings, null, reader, List.of(), KeySource.NONE, List.of());
    }

    private List<QcmImageReader.Image> images(String examId) {
        List<QcmImageReader.Image> out = new ArrayList<>();
        for (ExamImage image : imageRepository.findByExamIdOrderByPageNo(examId)) {
            byte[] data = fileContentRepository.findById(image.getFileId()).map(FileContent::getData).orElse(null);
            String type = data == null ? null : ImageFiles.typeOf(data);
            if (type != null)
                out.add(new QcmImageReader.Image(data, type));
        }
        return out;
    }

    // A test from photos (D-70): the vision model reads the questions (validated with one retry, like
    // the text), then AiAnswerService proposes the answers, which become the draft key. Its failure
    // leaves the questions read and the key to tick by hand
    public Outcome extractImages(List<QcmImageReader.Image> images, List<String> topics) {
        return extractImages(images, topics, imageReader::read, answerService::suggest, READ_BY_AI, FROM_AI);
    }

    // "Vérifier avec Google" (D-73): the same steps, Gemini reading the photos, then proposing the answers
    // from the Google Drive documents; the same outcome, saved and reviewed the same way
    public Outcome extractImagesWithGoogle(List<QcmImageReader.Image> images, List<String> topics) {
        return extractImagesWithGemini(images, topics, null, READ_BY_GOOGLE, FROM_GOOGLE);
    }

    // "Vérifier avec Gemini Neon" (D-75): the same, gemini-4-neon reading the photos and proposing the answers
    public Outcome extractImagesWithNeon(List<QcmImageReader.Image> images, List<String> topics) {
        return extractImagesWithGemini(images, topics, neonModel, READ_BY_NEON, FROM_NEON);
    }

    // Gemini's steps with this model (null: GEMINI_CHAT_MODEL reads, GEMINI_ANSWER_MODEL answers)
    private Outcome extractImagesWithGemini(List<QcmImageReader.Image> images, List<String> topics, String model,
                                            String readBy, String answeredBy) {
        if (geminiReader == null || geminiAnswers == null)
            return Outcome.failed(NO_GOOGLE);
        Outcome o = extractImages(images, topics, (i, t) -> geminiReader.read(i, t, model), q -> geminiAnswers.suggest(q, model),
            readBy, answeredBy);
        if (o.error() != null || geminiAnswers.hasReferences())
            return o;
        List<String> keyWarnings = new ArrayList<>(o.keyWarnings());
        keyWarnings.add(0, NO_DRIVE_DOCUMENTS);
        return new Outcome(o.questions(), o.warnings(), o.error(), o.reader(), o.key(), o.keySource(), keyWarnings, o.suggestions());
    }

    // a test from photos, read (with one retry) then answered by the given engine
    private Outcome extractImages(List<QcmImageReader.Image> images, List<String> topics,
                                  BiFunction<List<QcmImageReader.Image>, List<String>, QcmImageReader.Result> reader,
                                  Function<List<Extracted>, Map<Integer, AiAnswerService.Suggestion>> answers,
                                  String readBy, String answeredBy) {
        if (images.isEmpty())
            return Outcome.failed(NO_IMAGES);
        List<Extracted> questions = List.of();
        List<String> errors = List.of();
        List<String> warnings = new ArrayList<>();
        for (int attempt = 1; attempt <= 2; attempt++) {
            QcmImageReader.Result read = reader.apply(images, topics);
            if (read.truncated())
                return new Outcome(List.of(), List.of(), TOO_LONG_IMAGES, Reader.AI, List.of(), KeySource.NONE, List.of());
            List<String> removed = new ArrayList<>();
            questions = read.questions() == null ? List.of() : QcmText.clean(read.questions(), removed);
            errors = read.questions() == null ? List.of(read.error()) : QcmText.errors(questions);
            warnings = new ArrayList<>(read.warnings());
            warnings.addAll(removed);
            if (errors.isEmpty())
                break;
            log.info("photo reading attempt {} invalid: {}", attempt, errors);
        }
        if (!errors.isEmpty())
            return new Outcome(List.of(), List.of(), "Les questions n'ont pas pu être lues sur les photos : "
                + String.join(" ", errors.subList(0, Math.min(errors.size(), 5))) + " Reprenez les photos plus nettes, bien à plat.",
                Reader.AI, List.of(), KeySource.NONE, List.of());
        warnings.add(0, readBy);

        Map<Integer, AiAnswerService.Suggestion> suggestions;
        try {
            suggestions = answers.apply(questions);
        } catch (RuntimeException e) {
            log.warn("answer suggestion failed", e);
            return new Outcome(questions, warnings, null, Reader.AI, List.of(), KeySource.NONE, List.of(NO_AI_ANSWERS));
        }
        if (suggestions.isEmpty())
            return new Outcome(questions, warnings, null, Reader.AI, List.of(), KeySource.NONE, List.of(NO_AI_ANSWERS));
        List<KeyDraft> key = suggestions.entrySet().stream()
            .map(e -> new KeyDraft(e.getKey(), e.getValue().letters(), false)).toList();
        List<String> keyWarnings = new ArrayList<>(List.of(answeredBy));
        for (int no : AiAnswerService.missing(questions.size(), suggestions))
            keyWarnings.add("Question " + no + " : pas de réponse proposée par l'IA, cochez-la à la main.");
        return new Outcome(questions, warnings, null, Reader.AI, key, KeySource.AI, keyWarnings, suggestions);
    }

    // the model's reading, validated with one retry
    private Outcome readWithModel(QcmText.Filtered filtered, List<String> topics) {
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
        return new Outcome(questions, QcmText.warnings(filtered.text(), questions, filtered.dropped(), removed), null,
            Reader.AI, List.of(), KeySource.NONE, List.of());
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
                // an instant failure (a scan, a broken file) is seen on the page; the model's, a minute later, is told
                if (outcome.reader() == Reader.AI)
                    notificationService.readingFailed(exam, outcome.error());
                return;
            }
            List<ExamQuestion> questions = asEntities(examId, outcome.questions());
            outcome.suggestions().forEach((no, s) -> questions.get(no - 1).setAiSuggestion(s.letters(), s.explanation()));
            classify(exam, questions);
            questionRepository.deleteAllOfExam(examId);
            answerKeyRepository.deleteAllOfExam(examId);
            questionRepository.saveAll(questions);
            List<String> warnings = new ArrayList<>(outcome.warnings());
            // the RÉPONSES section, else the answer PDF uploaded apart, else this PDF's highlights
            if (outcome.keySource() == KeySource.ANSWERS_SECTION || outcome.keySource() == KeySource.AI || (outcome.keySource() == KeySource.HIGHLIGHTS
                    && exam.getCorrectionFileId() == null)) {
                answerKeyRepository.saveAll(outcome.key().stream()
                    .map(k -> new AnswerKey(examId, k.questionNo(), k.letters(), k.cancelled())).toList());
                warnings.addAll(outcome.keyWarnings());
            }
            else if (exam.getCorrectionFileId() != null)
                warnings.addAll(draftKeyFromAnswerPdf(examId, exam.getCorrectionFileId(), questions));
            else if (exam.getQcmFileId() == null)
                warnings.addAll(outcome.keyWarnings());   // photos: why the AI proposed nothing
            else
                warnings.add(NO_KEY);
            exam.setStatus(ExamStatus.DRAFT);
            exam.setExtractionError(null);
            exam.setExtractionWarnings(warnings);
            examRepository.save(exam);
            // the AI takes a minute or so: the uploader is told it is ready (the format is read at once)
            if (outcome.reader() == Reader.AI)
                notificationService.readingDone(exam, questions.size(), warnings.size());
        });
    }

    // Each question in its branch and theme (D-65): its own label ("Thème :", "Bloc …", or the AI's
    // topic) becomes a theme of the test's branch, the others take the test's default theme. A test
    // uploaded without a branch keeps its questions unclassified (the trainer sets them on the cards)
    private void classify(Exam exam, List<ExamQuestion> questions) {
        java.util.Set<String> ids = new java.util.LinkedHashSet<>(exam.getThemeIds());
        for (ExamQuestion q : questions) {
            String themeId = exam.getBranch() != null && q.getTopic() != null
                ? themeService.findOrCreateIn(exam.getTenantId(), exam.getBranch(), q.getTopic()).getId()
                : exam.getDefaultThemeId();
            q.setThemeId(themeId);
            if (themeId != null)
                ids.add(themeId);
        }
        exam.setThemeIds(ids);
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
