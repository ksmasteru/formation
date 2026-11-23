package com.docuMind.backend.services;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.BaseAttempt;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.AttemptView;
import com.docuMind.backend.model.PracticeAttempt;
import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.enums.AttemptStatus;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.PracticeAttemptRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.security.CurrentUser;

// A student's attempts at a published exam (docs/DESIGN.md §3 rules 2, 4, 5): the submission (the
// first attempt, one per exam, the official score) and, once it is GRADED, practice attempts
// (unlimited, one open at a time, seen by the student only). Answers autosave as a whole map; "Grade
// me" needs the published key and freezes the attempt. Grading holds the exam's read lock, so a key
// change in progress is waited for (AnswerKeyService takes the write lock).
@Service
public class AttemptService {

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final PracticeAttemptRepository practiceRepository;
    private final GradingService gradingService;
    private final CurrentUser currentUser;

    public AttemptService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                          AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                          PracticeAttemptRepository practiceRepository, GradingService gradingService,
                          CurrentUser currentUser) {
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.submissionRepository = submissionRepository;
        this.practiceRepository = practiceRepository;
        this.gradingService = gradingService;
        this.currentUser = currentUser;
    }

    // ---- the submission ----

    @Transactional(readOnly = true)
    public AttemptView getSubmission(String examId) {
        publishedExam(examId, false);
        return AttemptView.of(submissionRepository.findByExamIdAndStudentId(examId, currentUser.userId())
            .orElseThrow(() -> new NotFoundException("Vous n'avez pas encore commencé ce test.")));
    }

    // the whole answer map; the first save creates the submission. 409 once it is GRADED
    @Transactional
    public AttemptView saveSubmission(String examId, Map<String, String> answers) {
        Exam exam = publishedExam(examId, true);
        Submission submission = submission(exam);
        return AttemptView.of(save(submission, answers, submissionRepository::save));
    }

    // "Grade me": needs the published key; then frozen. Grading an already graded one changes nothing
    @Transactional
    public AttemptView gradeSubmission(String examId) {
        Exam exam = publishedExam(examId, true);
        Submission submission = submission(exam);
        return AttemptView.of(grade(exam, submission, submissionRepository::save));
    }

    // ---- practice ----

    @Transactional(readOnly = true)
    public List<AttemptView> listPractice(String examId) {
        publishedExam(examId, false);
        return practiceRepository.findByExamIdAndStudentIdOrderByStartedAtDesc(examId, currentUser.userId())
            .stream().map(AttemptView::of).toList();
    }

    // a blank attempt, or the one already open. Only once the submission is GRADED
    @Transactional
    public AttemptView startPractice(String examId) {
        Exam exam = publishedExam(examId, true);
        String studentId = currentUser.userId();
        boolean graded = submissionRepository.findByExamIdAndStudentId(examId, studentId)
            .filter(Submission::isGraded).isPresent();
        if (!graded)
            throw new ConflictException("L'entraînement s'ouvre une fois votre test corrigé.");
        practiceRepository.openIfNone(UUID.randomUUID().toString(), exam.getTenantId(), examId, studentId);
        return AttemptView.of(practiceRepository
            .findFirstByExamIdAndStudentIdAndStatus(examId, studentId, AttemptStatus.IN_PROGRESS).orElseThrow());
    }

    @Transactional
    public AttemptView savePractice(String attemptId, Map<String, String> answers) {
        PracticeAttempt attempt = ownPractice(attemptId);
        publishedExam(attempt.getExamId(), true);
        return AttemptView.of(save(attempt, answers, practiceRepository::save));
    }

    @Transactional
    public AttemptView gradePractice(String attemptId) {
        PracticeAttempt attempt = ownPractice(attemptId);
        Exam exam = publishedExam(attempt.getExamId(), true);
        return AttemptView.of(grade(exam, attempt, practiceRepository::save));
    }

    // ---- helpers ----

    // a published exam of the caller's formation (404 otherwise); lock: hold its read lock
    private Exam publishedExam(String examId, boolean lock) {
        String tenantId = currentUser.tenantId();
        Exam exam = (lock ? examRepository.lockForRead(examId, tenantId) : examRepository.findByIdAndTenantId(examId, tenantId))
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
        if (!exam.isPublished())
            throw new NotFoundException("Ce test n'existe pas.");
        return exam;
    }

    // the student's submission, created if it doesn't exist yet (race-free)
    private Submission submission(Exam exam) {
        String studentId = currentUser.userId();
        submissionRepository.createIfAbsent(UUID.randomUUID().toString(), exam.getTenantId(), exam.getId(), studentId);
        return submissionRepository.findByExamIdAndStudentId(exam.getId(), studentId).orElseThrow();
    }

    private PracticeAttempt ownPractice(String attemptId) {
        return practiceRepository.findByIdAndStudentIdAndTenantId(attemptId, currentUser.userId(), currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Cet entraînement n'existe pas."));
    }

    private <T extends BaseAttempt> T save(T attempt, Map<String, String> answers, java.util.function.Function<T, T> saver) {
        if (attempt.isGraded())
            throw new ConflictException("Corrigé : les réponses ne peuvent plus changer.");
        attempt.setAnswers(AnswerNormaliser.normaliseAll(answers, questionRepository.findByExamIdOrderByQuestionNo(attempt.getExamId())));
        return saver.apply(attempt);
    }

    private <T extends BaseAttempt> T grade(Exam exam, T attempt, java.util.function.Function<T, T> saver) {
        if (attempt.isGraded())
            return attempt;
        if (!exam.isKeyPublished())
            throw new ConflictException("Le corrigé n'est pas encore publié : la correction sera possible ensuite.");
        GradingService.Grade grade = gradingService.grade(attempt.getAnswers(),
            answerKeyRepository.findByExamIdOrderByQuestionNo(exam.getId()));
        attempt.grade(grade.score(), grade.total());
        return saver.apply(attempt);
    }
}
