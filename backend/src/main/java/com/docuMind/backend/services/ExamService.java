package com.docuMind.backend.services;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.AnswerPdfResult;
import com.docuMind.backend.model.ExamForms.AttemptView;
import com.docuMind.backend.model.ExamForms.ExamDetail;
import com.docuMind.backend.model.ExamForms.ExamSummary;
import com.docuMind.backend.model.ExamForms.Question;
import com.docuMind.backend.model.ExamForms.QuestionInput;
import com.docuMind.backend.model.ExamForms.SourceText;
import com.docuMind.backend.model.CourseForms.ThemeInput;
import com.docuMind.backend.model.CourseForms.ThemeView;
import com.docuMind.backend.model.Theme;
import com.docuMind.backend.model.enums.Branch;
import com.docuMind.backend.model.ExamImage;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamImageRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.security.CurrentUser;

// The exams of the caller's formation (docs/DESIGN.md §3–4). Staff (OWNER, ASSISTANT) see every exam
// and change them; a STUDENT sees PUBLISHED exams only (another one is a 404, like another formation's).
// The questions are locked once a submission exists (rule 10).
@Service
public class ExamService {

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final DocumentService documentService;
    private final AnswerPdfKeyReader keyReader;
    private final ApplicationEventPublisher events;
    private final CurrentUser currentUser;
    private final NotificationService notificationService;
    private final ThemeService themeService;
    private final ExamImageRepository imageRepository;

    public ExamService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                       AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                       DocumentService documentService, AnswerPdfKeyReader keyReader,
                       ApplicationEventPublisher events, CurrentUser currentUser, NotificationService notificationService,
                       ThemeService themeService, ExamImageRepository imageRepository) {
        this.imageRepository = imageRepository;
        this.themeService = themeService;
        this.notificationService = notificationService;
        this.keyReader = keyReader;
        this.events = events;
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.submissionRepository = submissionRepository;
        this.documentService = documentService;
        this.currentUser = currentUser;
    }

    // ---- staff ----

    // a new exam from its test file, a PDF or a Word file (D-53): EXTRACTING, its questions are read
    // in the background (slice 2)
    @Transactional
    public ExamDetail create(String title, MultipartFile testFile) throws IOException {
        return create(title, testFile, null, null);
    }

    // with the branch its questions are in, and the theme of those the file doesn't label (D-65). No title:
    // the file's name stands in until "Publier le test" asks for the real one (D-72)
    @Transactional
    public ExamDetail create(String title, MultipartFile testFile, Branch branch, String themeName) throws IOException {
        String name = title == null || title.isBlank() ? provisionalTitle(testFile.getOriginalFilename()) : checkedTitle(title);
        if (themeName != null && !themeName.isBlank() && branch == null)
            throw new IllegalArgumentException("Choisissez la branche du thème : Commun ou Spécialité.");
        FileEntity file = storeTestFile(testFile);
        Exam exam = new Exam(currentUser.tenantId(), name, file.getId(), ExamStatus.EXTRACTING, currentUser.userId());
        exam.setBranch(branch);
        if (themeName != null && !themeName.isBlank()) {
            Theme theme = themeService.findOrCreate(branch, themeName);
            exam.setDefaultThemeId(theme.getId());
            exam.setThemeIds(List.of(theme.getId()));
        }
        startExtraction(exam);
        return detail(examRepository.save(exam), true);
    }

    // reads the questions again (DRAFT or EXTRACTION_FAILED): they and the key are replaced when it ends
    @Transactional
    public ExamDetail rerunExtraction(String examId) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.isPublished())
            throw new ConflictException("Le test est publié : ses questions ne se relisent plus.");
        if (exam.getStatus() == ExamStatus.COLLECTING)
            throw new ConflictException("Terminez d'abord l'envoi des photos.");
        if (exam.getStatus() != ExamStatus.EXTRACTING)
            startExtraction(exam);
        return detail(examRepository.save(exam), true);
    }

    // a new run id: a result of an older run is ignored. The run starts once this transaction commits
    void startExtraction(Exam exam) {
        startExtraction(exam, QcmExtractionService.Engine.OPENAI);
    }

    // the same, a test from photos read by the given engine (D-73: Gemini for "Vérifier avec Google")
    void startExtraction(Exam exam, QcmExtractionService.Engine engine) {
        exam.setStatus(ExamStatus.EXTRACTING);
        exam.setExtractionError(null);
        exam.setExtractionWarnings(null);
        exam.setExtractionRun(UUID.randomUUID().toString());
        events.publishEvent(new QcmExtractionService.Requested(exam.getId(), exam.getExtractionRun(), engine));
    }

    // The whole list of questions, in their new order. from: a question's number before this change,
    // so its key row follows it (rows of deleted questions go). Refused once a submission exists; once
    // the key is published, only text changes are allowed (same questions, same number of options).
    @Transactional
    public ExamDetail replaceQuestions(String examId, List<QuestionInput> input) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.getStatus() == ExamStatus.EXTRACTING)
            throw new ConflictException("Lecture du sujet en cours : attendez la fin pour modifier les questions.");
        if (exam.getStatus() == ExamStatus.COLLECTING)
            throw new ConflictException("Terminez d'abord l'envoi des photos : les questions seront lues ensuite.");
        if (submissionRepository.existsByExamId(examId))
            throw new ConflictException("Des étudiants ont déjà commencé ce test : les questions ne peuvent plus changer. "
                + "Une question fausse s'annule dans le corrigé.");
        if (input.isEmpty())
            throw new IllegalArgumentException("Un test a au moins une question.");
        List<ExamQuestion> before = questionRepository.findByExamIdOrderByQuestionNo(examId);
        if (exam.isResultsSet() && !sameStructure(before, input))
            throw new ConflictException((exam.isKeyPublished() ? "Le corrigé est publié" : "La publication des résultats est programmée")
                + " : on peut corriger le texte des questions, pas en ajouter, en supprimer, les déplacer ni changer leur nombre d'options.");

        Set<Integer> moved = new HashSet<>();
        Map<Integer, Integer> newNumber = new HashMap<>();   // old number -> new number
        Map<Integer, String> platformOf = new HashMap<>();    // old number -> its question of the platform's bank (D-66)
        before.stream().filter(q -> q.getPlatformQuestionId() != null).forEach(q -> platformOf.put(q.getQuestionNo(), q.getPlatformQuestionId()));
        Map<Integer, ExamQuestion> beforeByNo = new HashMap<>();   // its AI suggestion follows it too (D-70)
        before.forEach(q -> beforeByNo.put(q.getQuestionNo(), q));
        List<ExamQuestion> questions = new ArrayList<>();
        for (int i = 0; i < input.size(); i++) {
            QuestionInput q = input.get(i);
            int no = i + 1;
            if (q.from() != null) {
                if (!moved.add(q.from()))
                    throw new IllegalArgumentException("La question n° " + q.from() + " apparaît deux fois.");
                newNumber.put(q.from(), no);
            }
            List<String> options = q.options().stream().map(String::strip).toList();
            // its theme (D-65): the topic follows it, for the dashboard's per-topic view
            Theme theme = q.theme() == null ? null : themeService.findOrCreate(q.theme().branch(), q.theme().name());
            ExamQuestion question = new ExamQuestion(examId, no, q.sourceNo(), blankToNull(q.context()), q.stem().strip(), options,
                theme != null ? theme.getName() : QcmText.topic(q.topic()));
            question.setThemeId(theme == null ? null : theme.getId());
            // still the platform's question, even corrected: it stays out of the formation's bank
            question.setPlatformQuestionId(q.from() == null ? null : platformOf.get(q.from()));
            ExamQuestion old = q.from() == null ? null : beforeByNo.get(q.from());
            if (old != null && old.getAiLetters() != null && keepLetters(old.getAiLetters(), options.size()).equals(old.getAiLetters()))
                question.setAiSuggestion(old.getAiLetters(), old.getAiExplanation());
            questions.add(question);
        }
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);

        questionRepository.deleteAllOfExam(examId);
        questionRepository.saveAll(questions);
        answerKeyRepository.deleteAllOfExam(examId);
        List<AnswerKey> movedKey = new ArrayList<>();
        for (AnswerKey row : key) {
            Integer no = newNumber.get(row.getQuestionNo());
            if (no == null)
                continue;   // its question was deleted
            int optionCount = questions.get(no - 1).getOptions().size();
            String letters = keepLetters(row.getCorrectOptions(), optionCount);
            if (!row.isCancelled() && letters.isEmpty())
                continue;   // its correct options were removed: to enter again
            movedKey.add(new AnswerKey(examId, no, letters, row.isCancelled()));
        }
        answerKeyRepository.saveAll(movedKey);
        addQuestionThemes(exam, questions);
        if (exam.getStatus() == ExamStatus.EXTRACTION_FAILED) {   // entered by hand after a failed reading
            exam.setStatus(ExamStatus.DRAFT);
            exam.setExtractionError(null);
            exam = examRepository.save(exam);
        }
        return detail(exam, true, questions);
    }

    // The branches and themes the test is about (D-62), any mix, replaced as a whole; a new theme name
    // is created in its branch. Metadata: allowed at any time, even once students have sent copies
    @Transactional
    public ExamDetail setThemes(String examId, List<ThemeInput> themes) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        exam.setThemeIds(themeService.findOrCreateAll(themes));
        return detail(examRepository.save(exam), true);
    }

    // A whole test classified at once (D-65), even once students have started it (only the classification
    // changes): its questions in this branch, each under its own label from the file (its topic), else
    // this theme; overwrite: the questions already classified too. Answers how many were classified
    @Transactional
    public ExamDetail classify(String examId, Branch branch, String themeName, boolean overwrite) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.getStatus() == ExamStatus.EXTRACTING || exam.getStatus() == ExamStatus.COLLECTING)
            throw new ConflictException("Lecture du sujet en cours : attendez la fin pour classer les questions.");
        Theme fallback = themeName == null || themeName.isBlank() ? null : themeService.findOrCreate(branch, themeName);
        List<ExamQuestion> questions = questionRepository.findByExamIdOrderByQuestionNo(examId);
        for (ExamQuestion q : questions) {
            if (q.getThemeId() != null && !overwrite || q.getPlatformQuestionId() != null)
                continue;   // a question of the platform's bank is classified by its branch only (D-66)
            Theme theme = q.getTopic() != null && !q.getTopic().isBlank() ? themeService.findOrCreate(branch, q.getTopic()) : fallback;
            if (theme != null)
                q.setThemeId(theme.getId());
        }
        questionRepository.saveAll(questions);
        exam.setBranch(branch);
        if (fallback != null)
            exam.setDefaultThemeId(fallback.getId());
        examRepository.save(exam);
        addQuestionThemes(exam, questions);
        return detail(exam, true, questions);
    }

    // the questions' themes join the test's own (never removed here: the trainer may untag one)
    void addQuestionThemes(Exam exam, List<ExamQuestion> questions) {
        Set<String> ids = new java.util.LinkedHashSet<>(exam.getThemeIds());
        questions.stream().map(ExamQuestion::getThemeId).filter(java.util.Objects::nonNull).forEach(ids::add);
        if (!ids.equals(exam.getThemeIds())) {
            exam.setThemeIds(ids);
            examRepository.save(exam);
        }
    }

    static final int TITLE_MAX = 200;

    // a title typed by the trainer: required, at most TITLE_MAX characters
    static String checkedTitle(String title) {
        if (title == null || title.isBlank())
            throw new IllegalArgumentException("Donnez un titre au test.");
        String t = title.strip();
        if (t.length() > TITLE_MAX)
            throw new IllegalArgumentException("Le titre du test dépasse " + TITLE_MAX + " caractères.");
        return t;
    }

    // the title of a test uploaded without one (D-72): its file's name, without the folder or the
    // extension, "_" read as spaces; "Nouveau test" when nothing is left
    static String provisionalTitle(String fileName) {
        String name = fileName == null ? "" : fileName.replaceAll(".*[/\\\\]", "");
        int dot = name.lastIndexOf('.');
        if (dot > 0)
            name = name.substring(0, dot);
        name = name.replace('_', ' ').replaceAll("\\s+", " ").strip();
        if (name.isEmpty())
            return "Nouveau test";
        return name.length() > TITLE_MAX ? name.substring(0, TITLE_MAX).strip() : name;
    }

    // the title of a test from photos created without one (D-72): when it was created, in Moroccan time
    static String photosTitle(Instant created) {
        return "Photos du " + PHOTOS_TITLE.format(created);
    }

    private static final DateTimeFormatter PHOTOS_TITLE =
        DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("Africa/Casablanca"));

    // DRAFT → PUBLISHED: students see it from now on (one-way)
    @Transactional
    public ExamDetail publish(String examId) {
        return publish(examId, null);
    }

    // the same, under the title given last (D-72); null keeps the current one
    @Transactional
    public ExamDetail publish(String examId, String title) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.isPublished())
            return detail(exam, true);
        if (exam.getStatus() != ExamStatus.DRAFT)
            throw new ConflictException("Le test n'est pas prêt : ses questions sont en cours de lecture ou la lecture a échoué.");
        if (questionRepository.findByExamIdOrderByQuestionNo(examId).isEmpty())
            throw new ConflictException("Le test n'a aucune question.");
        if (title != null)
            exam.setTitle(checkedTitle(title));
        exam.setStatus(ExamStatus.PUBLISHED);
        exam.setPublishedAt(Instant.now());
        exam = examRepository.save(exam);
        notificationService.examPublished(exam, questionRepository.findByExamIdOrderByQuestionNo(examId).size());
        return detail(exam, true);
    }

    // an exam not published yet, with its questions, key and files (deleting a published one is
    // decided later, EXAM_PLAN.md E-1)
    @Transactional
    public void delete(String examId) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.isPublished())
            throw new ConflictException("Un test publié ne peut pas être supprimé pour l'instant.");
        questionRepository.deleteAllOfExam(examId);
        answerKeyRepository.deleteAllOfExam(examId);
        List<String> photos = imageRepository.findByExamIdOrderByPageNo(examId).stream().map(ExamImage::getFileId).toList();
        imageRepository.deleteAllOfExam(examId);
        examRepository.delete(exam);
        examRepository.flush();
        if (exam.getQcmFileId() != null)
            documentService.deleteExamFile(exam.getQcmFileId());
        photos.forEach(documentService::deleteExamFile);
        if (exam.getCorrectionFileId() != null)
            documentService.deleteExamFile(exam.getCorrectionFileId());
    }

    // another test file (PDF or Word), before publishing only (slice 2 reads its questions again)
    @Transactional
    public ExamDetail replaceTestPdf(String examId, MultipartFile testFile) throws IOException {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.isPublished())
            throw new ConflictException("Le test est publié : son PDF ne peut plus changer.");
        if (exam.getQcmFileId() == null)
            throw new ConflictException("Ce test vient de photos : ajoutez-en dans un nouveau test, ou relisez les photos.");
        String old = exam.getQcmFileId();
        exam.setQcmFileId(storeTestFile(testFile).getId());
        startExtraction(exam);
        exam = examRepository.saveAndFlush(exam);
        documentService.deleteExamFile(old);
        return detail(exam, true);
    }

    // The answer PDF (the correct options highlighted in yellow): the correction document of rule 9,
    // and the source of the draft key (D-40): each question whose options are highlighted gets its row;
    // the others keep theirs. A published key is left alone. Replaces the previous answer PDF
    @Transactional
    public AnswerPdfResult setAnswerPdf(String examId, MultipartFile answerPdf) throws IOException {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        String old = exam.getCorrectionFileId();
        exam.setCorrectionFileId(storePdf(answerPdf, FileKind.CORRECTION).getId());
        exam = examRepository.saveAndFlush(exam);
        if (old != null)
            documentService.deleteExamFile(old);

        List<ExamQuestion> questions = questionRepository.findByExamIdOrderByQuestionNo(examId);
        List<String> warnings = new ArrayList<>();
        int filled = 0;
        if (exam.isKeyPublished())
            warnings.add("Le corrigé est déjà publié : il n'a pas été modifié. Corrigez-le à la main si besoin.");
        else if (exam.getStatus() == ExamStatus.EXTRACTING)
            warnings.add("Lecture du sujet en cours : le corrigé sera rempli depuis ce PDF à la fin de la lecture.");
        else if (questions.isEmpty())
            warnings.add("Le test n'a pas encore de questions : le corrigé n'a pas été rempli.");
        else {
            AnswerPdfKeyReader.Result read;
            try {
                read = keyReader.read(answerPdf.getBytes(), questions);
            } catch (IOException e) {
                throw new IllegalArgumentException("Le PDF du corrigé est illisible.");
            }
            Map<Integer, AnswerKey> rows = new HashMap<>();
            answerKeyRepository.findByExamIdOrderByQuestionNo(examId).forEach(k -> rows.put(k.getQuestionNo(), k));
            for (Map.Entry<Integer, String> e : read.letters().entrySet())
                rows.put(e.getKey(), new AnswerKey(examId, e.getKey(), e.getValue(), false));
            answerKeyRepository.deleteAllOfExam(examId);
            answerKeyRepository.saveAll(rows.values());
            filled = read.letters().size();
            warnings.addAll(read.warnings());
        }
        return new AnswerPdfResult(detail(exam, true, questions), filled, warnings);
    }

    // ---- everyone in the formation ----

    // staff: every exam, newest first; a student: the published ones, with their own submission
    @Transactional(readOnly = true)
    public List<ExamSummary> list() {
        String tenantId = currentUser.tenantId();
        if (isStaff())
            return examRepository.findByTenantIdOrderByCreatedAtDesc(tenantId).stream()
                .map(e -> summary(e, null, themeService.views(e.getThemeIds()))).toList();
        String studentId = currentUser.userId();
        return examRepository.findByTenantIdAndStatusOrderByPublishedAtDesc(tenantId, ExamStatus.PUBLISHED).stream()
            .map(e -> summary(e, submissionRepository.findByExamIdAndStudentId(e.getId(), studentId)
                .map(AttemptView::of).orElse(null), themeService.views(e.getThemeIds())))
            .toList();
    }

    @Transactional(readOnly = true)
    public ExamDetail get(String examId) {
        return detail(visibleExam(examId), isStaff());
    }

    // The test PDF and the answer PDF: staff only, the controller's role check (DESIGN D-51). Students
    // answer in the app; once graded, their report shows the key. The test PDF may hold the answers.
    @Transactional(readOnly = true)
    public DocumentService.StoredFile testPdf(String examId) {
        return documentService.readForExam(testFileId(staffExam(examId)));
    }

    // a test from photos (D-70) has no file: its photos are served one by one (ExamImageService)
    private static String testFileId(Exam exam) {
        if (exam.getQcmFileId() == null)
            throw new NotFoundException("Ce test vient de photos : il n'a pas de fichier.");
        return exam.getQcmFileId();
    }

    // the text the questions were read from (a Word file has no PDF to show next to the review)
    @Transactional(readOnly = true)
    public SourceText testText(String examId) {
        DocumentService.StoredFile stored = documentService.readForExam(testFileId(staffExam(examId)));
        boolean word = DocxText.isDocx(stored.data());
        try {
            if (word)
                return new SourceText(stored.file().getName(), "WORD", DocxText.text(stored.data()));
            try (PDDocument doc = PDDocument.load(stored.data())) {
                return new SourceText(stored.file().getName(), "PDF", new PDFTextStripper().getText(doc));
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("Le fichier du test n'a pas pu être lu.");
        }
    }

    @Transactional(readOnly = true)
    public DocumentService.StoredFile answerPdf(String examId) {
        Exam exam = staffExam(examId);
        if (exam.getCorrectionFileId() == null)
            throw new NotFoundException("Le corrigé n'a pas encore été déposé.");
        return documentService.readForExam(exam.getCorrectionFileId());
    }

    // ---- helpers ----

    // the exam as the caller may see it: staff any of the formation's, a student a published one
    Exam visibleExam(String examId) {
        Exam exam = examRepository.findByIdAndTenantId(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (!isStaff() && !exam.isPublished())
            throw new NotFoundException("Ce test n'existe pas.");
        return exam;
    }

    // the controller lets staff only in; checked again so a new route can't hand a student the PDFs
    Exam staffExam(String examId) {
        if (!isStaff())
            throw new AccessDeniedException("Le PDF du test est réservé au formateur.");
        return visibleExam(examId);
    }

    boolean isStaff() {
        UserRole role = currentUser.role();
        return role == UserRole.OWNER || role == UserRole.ASSISTANT;
    }

    // The test file, recognised by its bytes (browsers send Word files under various types): a PDF,
    // or a Word file (.docx). An old .doc, an image or anything else is refused with what to do.
    private FileEntity storeTestFile(MultipartFile file) throws IOException {
        if (file == null || file.isEmpty())
            throw new IllegalArgumentException("Le fichier est vide.");
        byte[] bytes = file.getBytes();
        String name = file.getOriginalFilename() == null || file.getOriginalFilename().isBlank() ? "test"
            : file.getOriginalFilename().strip();
        if (bytes.length > 4 && bytes[0] == '%' && bytes[1] == 'P' && bytes[2] == 'D' && bytes[3] == 'F')
            return documentService.storeFile(bytes, name, MediaType.APPLICATION_PDF_VALUE, FileKind.QCM);
        if (DocxText.isDocx(bytes))
            return documentService.storeFile(bytes, name, DocxText.CONTENT_TYPE, FileKind.QCM);
        throw new IllegalArgumentException("Le fichier doit être un PDF ou un fichier Word (.docx). "
            + "Un ancien fichier .doc s'enregistre en .docx depuis Word (Fichier › Enregistrer sous).");
    }

    private FileEntity storePdf(MultipartFile file, FileKind kind) throws IOException {
        if (file == null || file.isEmpty())
            throw new IllegalArgumentException("Le fichier est vide.");
        String type = file.getContentType();
        if (type == null || !MediaType.APPLICATION_PDF.isCompatibleWith(MediaType.parseMediaType(type)))
            throw new IllegalArgumentException("Le fichier doit être un PDF (un fichier Word s'exporte en PDF).");
        return documentService.store(file, null, kind);
    }

    ExamDetail detail(Exam exam, boolean staff) {
        return detail(exam, staff, questionRepository.findByExamIdOrderByQuestionNo(exam.getId()));
    }

    private ExamDetail detail(Exam exam, boolean staff, List<ExamQuestion> questions) {
        boolean locked = staff && submissionRepository.existsByExamId(exam.getId());
        Map<String, ThemeView> themes = new HashMap<>();
        themeService.views(questions.stream().map(ExamQuestion::getThemeId).filter(java.util.Objects::nonNull)
            .collect(java.util.stream.Collectors.toSet())).forEach(t -> themes.put(t.id(), t));
        String testFile = !staff ? null : exam.getQcmFileId() == null ? "IMAGES"
            : DocxText.CONTENT_TYPE.equals(documentService.contentType(exam.getQcmFileId())) ? "WORD" : "PDF";
        int images = staff && exam.getQcmFileId() == null ? imageRepository.countByExamId(exam.getId()) : 0;
        return new ExamDetail(exam.getId(), exam.getTitle(), exam.getStatus(), staff ? exam.getExtractionError() : null,
            exam.getPublishedAt(), exam.isKeyPublished(), exam.getCorrectionFileId() != null, locked,
            staff ? exam.getExtractionWarnings() : List.of(), questions.stream().map(q -> Question.of(q, themes, staff)).toList(), testFile,
            themeService.views(exam.getThemeIds()), exam.getKeyReleaseAt(), images);
    }

    private static ExamSummary summary(Exam e, AttemptView mine, List<ThemeView> themes) {
        return new ExamSummary(e.getId(), e.getTitle(), e.getStatus(), e.getQuestionCount(), e.getCreatedAt(),
            e.getPublishedAt(), e.isKeyPublished(), e.getExtractionError(), mine, themes, e.getKeyReleaseAt());
    }

    // same questions in the same order with the same number of options: only their text changes
    private static boolean sameStructure(List<ExamQuestion> before, List<QuestionInput> after) {
        if (before.size() != after.size())
            return false;
        for (int i = 0; i < after.size(); i++) {
            QuestionInput q = after.get(i);
            if (q.from() == null || q.from() != i + 1 || q.options().size() != before.get(i).getOptions().size())
                return false;
        }
        return true;
    }

    // the key's letters that still exist after a question lost options
    private static String keepLetters(String letters, int optionCount) {
        StringBuilder kept = new StringBuilder();
        for (char c : letters.toCharArray())
            if (c - 'A' < optionCount)
                kept.append(c);
        return kept.toString();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
