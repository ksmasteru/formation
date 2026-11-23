package com.docuMind.backend.services;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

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
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.FileEntity;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.FileKind;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.AnswerKeyRepository;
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

    public ExamService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                       AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                       DocumentService documentService, AnswerPdfKeyReader keyReader,
                       ApplicationEventPublisher events, CurrentUser currentUser) {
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

    // a new exam from its test PDF: EXTRACTING, its questions are read in the background (slice 2)
    @Transactional
    public ExamDetail create(String title, MultipartFile testPdf) throws IOException {
        if (title == null || title.isBlank())
            throw new IllegalArgumentException("Le titre du test est obligatoire.");
        FileEntity file = storePdf(testPdf, FileKind.QCM);
        Exam exam = new Exam(currentUser.tenantId(), title.strip(), file.getId(), ExamStatus.EXTRACTING, currentUser.userId());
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
        if (exam.getStatus() != ExamStatus.EXTRACTING)
            startExtraction(exam);
        return detail(examRepository.save(exam), true);
    }

    // a new run id: a result of an older run is ignored. The run starts once this transaction commits
    private void startExtraction(Exam exam) {
        exam.setStatus(ExamStatus.EXTRACTING);
        exam.setExtractionError(null);
        exam.setExtractionWarnings(null);
        exam.setExtractionRun(UUID.randomUUID().toString());
        events.publishEvent(new QcmExtractionService.Requested(exam.getId(), exam.getExtractionRun()));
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
        if (submissionRepository.existsByExamId(examId))
            throw new ConflictException("Des étudiants ont déjà commencé ce test : les questions ne peuvent plus changer. "
                + "Une question fausse s'annule dans le corrigé.");
        if (input.isEmpty())
            throw new IllegalArgumentException("Un test a au moins une question.");
        List<ExamQuestion> before = questionRepository.findByExamIdOrderByQuestionNo(examId);
        if (exam.isKeyPublished() && !sameStructure(before, input))
            throw new ConflictException("Le corrigé est publié : on peut corriger le texte des questions, "
                + "pas en ajouter, en supprimer, les déplacer ni changer leur nombre d'options.");

        Set<Integer> moved = new HashSet<>();
        Map<Integer, Integer> newNumber = new HashMap<>();   // old number -> new number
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
            questions.add(new ExamQuestion(examId, no, q.sourceNo(), blankToNull(q.context()), q.stem().strip(), options,
                QcmText.topic(q.topic())));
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
        if (exam.getStatus() == ExamStatus.EXTRACTION_FAILED) {   // entered by hand after a failed reading
            exam.setStatus(ExamStatus.DRAFT);
            exam.setExtractionError(null);
            exam = examRepository.save(exam);
        }
        return detail(exam, true, questions);
    }

    // DRAFT → PUBLISHED: students see it from now on (one-way)
    @Transactional
    public ExamDetail publish(String examId) {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.isPublished())
            return detail(exam, true);
        if (exam.getStatus() != ExamStatus.DRAFT)
            throw new ConflictException("Le test n'est pas prêt : ses questions sont en cours de lecture ou la lecture a échoué.");
        if (questionRepository.findByExamIdOrderByQuestionNo(examId).isEmpty())
            throw new ConflictException("Le test n'a aucune question.");
        exam.setStatus(ExamStatus.PUBLISHED);
        exam.setPublishedAt(Instant.now());
        return detail(examRepository.save(exam), true);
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
        examRepository.delete(exam);
        examRepository.flush();
        documentService.deleteExamFile(exam.getQcmFileId());
        if (exam.getCorrectionFileId() != null)
            documentService.deleteExamFile(exam.getCorrectionFileId());
    }

    // another test PDF, before publishing only (slice 2 reads its questions again)
    @Transactional
    public ExamDetail replaceTestPdf(String examId, MultipartFile testPdf) throws IOException {
        Exam exam = examRepository.lockForWrite(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (exam.isPublished())
            throw new ConflictException("Le test est publié : son PDF ne peut plus changer.");
        String old = exam.getQcmFileId();
        exam.setQcmFileId(storePdf(testPdf, FileKind.QCM).getId());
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
                .map(e -> summary(e, null)).toList();
        String studentId = currentUser.userId();
        return examRepository.findByTenantIdAndStatusOrderByPublishedAtDesc(tenantId, ExamStatus.PUBLISHED).stream()
            .map(e -> summary(e, submissionRepository.findByExamIdAndStudentId(e.getId(), studentId)
                .map(AttemptView::of).orElse(null)))
            .toList();
    }

    @Transactional(readOnly = true)
    public ExamDetail get(String examId) {
        return detail(visibleExam(examId), isStaff());
    }

    // the test PDF: staff always, a student once the exam is published
    @Transactional(readOnly = true)
    public DocumentService.StoredFile testPdf(String examId) {
        return documentService.readForExam(visibleExam(examId).getQcmFileId());
    }

    // the answer PDF (rule 9): staff always; a student only once their own submission is GRADED
    @Transactional(readOnly = true)
    public DocumentService.StoredFile answerPdf(String examId) {
        Exam exam = visibleExam(examId);
        if (exam.getCorrectionFileId() == null)
            throw new NotFoundException("Le corrigé n'a pas encore été déposé.");
        if (!isStaff() && submissionRepository.findByExamIdAndStudentId(examId, currentUser.userId())
                .filter(s -> s.isGraded()).isEmpty())
            throw new AccessDeniedException("Le corrigé sera visible après votre correction.");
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

    boolean isStaff() {
        UserRole role = currentUser.role();
        return role == UserRole.OWNER || role == UserRole.ASSISTANT;
    }

    private FileEntity storePdf(MultipartFile file, FileKind kind) throws IOException {
        if (file == null || file.isEmpty())
            throw new IllegalArgumentException("Le fichier est vide.");
        String type = file.getContentType();
        if (type == null || !MediaType.APPLICATION_PDF.isCompatibleWith(MediaType.parseMediaType(type)))
            throw new IllegalArgumentException("Le fichier doit être un PDF (un fichier Word s'exporte en PDF).");
        return documentService.store(file, null, kind);
    }

    private ExamDetail detail(Exam exam, boolean staff) {
        return detail(exam, staff, questionRepository.findByExamIdOrderByQuestionNo(exam.getId()));
    }

    private ExamDetail detail(Exam exam, boolean staff, List<ExamQuestion> questions) {
        boolean locked = staff && submissionRepository.existsByExamId(exam.getId());
        return new ExamDetail(exam.getId(), exam.getTitle(), exam.getStatus(), staff ? exam.getExtractionError() : null,
            exam.getPublishedAt(), exam.isKeyPublished(), exam.getCorrectionFileId() != null, locked,
            staff ? exam.getExtractionWarnings() : List.of(), questions.stream().map(Question::of).toList());
    }

    private static ExamSummary summary(Exam e, AttemptView mine) {
        return new ExamSummary(e.getId(), e.getTitle(), e.getStatus(), e.getQuestionCount(), e.getCreatedAt(),
            e.getPublishedAt(), e.isKeyPublished(), e.getExtractionError(), mine);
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
