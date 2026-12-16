package com.docuMind.backend.services;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.BaseAttempt;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.AttemptView;
import com.docuMind.backend.model.PracticeAttempt;
import com.docuMind.backend.model.ResultForms.ExamProgress;
import com.docuMind.backend.model.ResultForms.Outcome;
import com.docuMind.backend.model.ResultForms.Progress;
import com.docuMind.backend.model.ResultForms.QuestionCorrection;
import com.docuMind.backend.model.ResultForms.RandomPractice;
import com.docuMind.backend.model.ResultForms.Report;
import com.docuMind.backend.model.ResultForms.ReportRow;
import com.docuMind.backend.model.ResultForms.Score;
import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.AttemptStatus;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.PracticeAttemptRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.repository.UserRepository;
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
    private final NotificationService notificationService;
    private final UserRepository userRepository;

    public AttemptService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                          AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                          PracticeAttemptRepository practiceRepository, GradingService gradingService,
                          CurrentUser currentUser,
                          NotificationService notificationService, UserRepository userRepository) {
        this.notificationService = notificationService;
        this.userRepository = userRepository;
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

    // the whole answer map; the first save creates the submission. 409 once it is sent
    @Transactional
    public AttemptView saveSubmission(String examId, Map<String, String> answers) {
        Exam exam = publishedExam(examId, true);
        Submission submission = submission(exam);
        return AttemptView.of(save(submission, answers, submissionRepository::save));
    }

    // "Envoyer mes réponses" (D-57): frozen, and the trainer sees it from now on. Graded at once if the
    // key is published, else when it is (AnswerKeyService.publish). Sending it again changes nothing
    @Transactional
    public AttemptView submitSubmission(String examId) {
        Exam exam = publishedExam(examId, true);
        Submission submission = submission(exam);
        sendOnce(exam, submission);
        if (exam.isKeyPublished())
            return AttemptView.of(grade(exam, submission, submissionRepository::save));
        return AttemptView.of(submissionRepository.save(submission));
    }

    // Sending and grading in one step, once the key is published (409 before); kept for the clients
    // of before D-57. Grading an already graded one changes nothing
    @Transactional
    public AttemptView gradeSubmission(String examId) {
        Exam exam = publishedExam(examId, true);
        Submission submission = submission(exam);
        if (!submission.isGraded() && !exam.isKeyPublished())
            throw new ConflictException("Le corrigé n'est pas encore publié : la correction sera possible ensuite.");
        sendOnce(exam, submission);
        return AttemptView.of(grade(exam, submission, submissionRepository::save));
    }

    // sent now (not again): the trainer and the assistants are told (D-60)
    private void sendOnce(Exam exam, Submission submission) {
        if (submission.isSubmitted())
            return;
        submission.submit();
        notificationService.copySent(exam, submission.getStudentId());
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
            .findFirstByExamIdAndStudentIdAndStatusAndQuestionNosIsNull(examId, studentId, AttemptStatus.IN_PROGRESS)
            .orElseThrow());
    }

    // "S'entraîner sur mes erreurs" (D-68): an attempt on the questions wrong or blank in the latest graded
    // attempt (the submission, or a practice attempt graded after it), or the one already open on my
    // mistakes. 409 before the submission is graded, and when there is no mistake left to rework
    @Transactional
    public AttemptView startMistakesPractice(String examId) {
        Exam exam = publishedExam(examId, true);
        String studentId = currentUser.userId();
        Submission submission = submissionRepository.findByExamIdAndStudentId(examId, studentId)
            .filter(Submission::isGraded)
            .orElseThrow(() -> new ConflictException("L'entraînement s'ouvre une fois votre test corrigé."));
        var open = practiceRepository.findFirstByExamIdAndStudentIdAndStatusAndQuestionNosIsNotNull(
            examId, studentId, AttemptStatus.IN_PROGRESS);
        if (open.isPresent())
            return AttemptView.of(open.get());
        List<Integer> mistakes = mistakes(answerKeyRepository.findByExamIdOrderByQuestionNo(examId),
            latestGraded(submission, practiceRepository.findByExamIdAndStudentIdOrderByStartedAtDesc(examId, studentId)));
        if (mistakes.isEmpty())
            throw new ConflictException("Aucune erreur à retravailler : votre dernière correction est sans faute.");
        String json = mistakes.stream().map(String::valueOf).collect(Collectors.joining(",", "[", "]"));
        practiceRepository.openMistakesIfNone(UUID.randomUUID().toString(), exam.getTenantId(), examId, studentId, json);
        return AttemptView.of(practiceRepository
            .findFirstByExamIdAndStudentIdAndStatusAndQuestionNosIsNotNull(examId, studentId, AttemptStatus.IN_PROGRESS)
            .orElseThrow());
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

    // ---- "Corriger" on a question card (D-69) ----

    // the key of one question, before the end, in the exam as in practice: once the key is published
    // (409 before: a results date keeps it back, D-64), while the attempt is IN_PROGRESS (409 after).
    // The question is then marked corrected and its answer frozen (save keeps it). A question the key
    // has no answer for comes back with correct null and stays open
    @Transactional
    public QuestionCorrection correctSubmissionQuestion(String examId, int questionNo) {
        Exam exam = publishedExam(examId, true);
        return correctQuestion(exam, submission(exam), questionNo, submissionRepository::save);
    }

    @Transactional
    public QuestionCorrection correctPracticeQuestion(String attemptId, int questionNo) {
        PracticeAttempt attempt = ownPractice(attemptId);
        return correctQuestion(publishedExam(attempt.getExamId(), true), attempt, questionNo, practiceRepository::save);
    }

    // the questions already corrected, with their key, to show them again when the attempt is reopened
    @Transactional(readOnly = true)
    public List<QuestionCorrection> submissionCorrections(String examId) {
        Exam exam = publishedExam(examId, false);
        return submissionRepository.findByExamIdAndStudentId(examId, currentUser.userId())
            .map(s -> corrections(exam, s)).orElse(List.of());
    }

    @Transactional(readOnly = true)
    public List<QuestionCorrection> practiceCorrections(String attemptId) {
        PracticeAttempt attempt = ownPractice(attemptId);
        return corrections(publishedExam(attempt.getExamId(), false), attempt);
    }

    private <T extends BaseAttempt> QuestionCorrection correctQuestion(Exam exam, T attempt, int questionNo,
                                                                       java.util.function.Function<T, T> saver) {
        if (!exam.isKeyPublished())
            throw new ConflictException("Le corrigé n'est pas encore publié : la correction sera possible ensuite.");
        if (attempt.getStatus() != AttemptStatus.IN_PROGRESS)
            throw new ConflictException("Cette copie est déjà envoyée : son rapport montre les bonnes réponses.");
        boolean exists = questionRepository.findByExamIdOrderByQuestionNo(exam.getId()).stream()
            .anyMatch(q -> q.getQuestionNo() == questionNo);
        if (!exists || !attempt.covers(questionNo))
            throw new NotFoundException("Cette question n'existe pas dans cette copie.");
        QuestionCorrection c = correction(answerKeyRepository.findByExamIdOrderByQuestionNo(exam.getId()), questionNo);
        if (c.correct() != null || c.cancelled()) {
            attempt.markCorrected(questionNo);
            saver.apply(attempt);
        }
        return c;
    }

    private List<QuestionCorrection> corrections(Exam exam, BaseAttempt attempt) {
        if (attempt.getCorrectedNos().isEmpty() || !exam.isKeyPublished())
            return List.of();
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(exam.getId());
        return attempt.getCorrectedNos().stream().map(no -> correction(key, no)).toList();
    }

    private static QuestionCorrection correction(List<AnswerKey> key, int questionNo) {
        return key.stream().filter(k -> k.getQuestionNo() == questionNo).findFirst()
            .map(k -> new QuestionCorrection(questionNo, k.isCancelled() ? null : k.getCorrectOptions(), k.isCancelled()))
            .orElse(new QuestionCorrection(questionNo, null, false));
    }

    // ---- reports and progress (D-43, rule 12) ----

    // the graded submission, question by question: given, correct, right / wrong / blank / cancelled
    @Transactional(readOnly = true)
    public Report submissionReport(String examId) {
        Exam exam = publishedExam(examId, false);
        Submission s = submissionRepository.findByExamIdAndStudentId(examId, currentUser.userId())
            .orElseThrow(() -> new NotFoundException("Vous n'avez pas encore commencé ce test."));
        return report(exam, s);
    }

    @Transactional(readOnly = true)
    public Report practiceReport(String attemptId) {
        PracticeAttempt attempt = ownPractice(attemptId);
        return report(publishedExam(attempt.getExamId(), false), attempt);
    }

    // the same reports as a PDF to download (D-67): the student's own, once graded (409 before, like the report)
    public record ReportPdf(String fileName, byte[] data) {}

    @Transactional(readOnly = true)
    public ReportPdf submissionReportPdf(String examId) {
        Report r = submissionReport(examId);
        return new ReportPdf(ReportPdfWriter.fileName("Rapport", r.title(), null),
            ReportPdfWriter.pdf(r, "Examen corrigé", studentName()));
    }

    @Transactional(readOnly = true)
    public ReportPdf practiceReportPdf(String attemptId) {
        Report r = practiceReport(attemptId);
        return new ReportPdf(ReportPdfWriter.fileName("Entraînement", r.title(), r.attempt().gradedAt()),
            ReportPdfWriter.pdf(r, "Entraînement corrigé", studentName()));
    }

    private String studentName() {
        return userRepository.findByIdAndTenantId(currentUser.userId(), currentUser.tenantId())
            .map(ResultsService::name).orElse(null);
    }

    // every published exam: the official score, and the practice attempts (oldest first)
    @Transactional(readOnly = true)
    public Progress progress() {
        String studentId = currentUser.userId();
        String tenantId = currentUser.tenantId();
        Map<String, Submission> submissions = new HashMap<>();
        submissionRepository.findByStudentIdAndTenantId(studentId, tenantId).forEach(s -> submissions.put(s.getExamId(), s));
        Map<String, List<Score>> practice = new HashMap<>();
        Map<String, List<PracticeAttempt>> graded = new HashMap<>();
        for (PracticeAttempt p : practiceRepository.findByStudentIdAndTenantIdOrderByStartedAtAsc(studentId, tenantId))
            if (p.isGraded()) {
                graded.computeIfAbsent(p.getExamId(), x -> new ArrayList<>()).add(p);
                practice.computeIfAbsent(p.getExamId(), x -> new ArrayList<>())
                    .add(new Score(p.getId(), p.getScore(), p.getTotal(), p.getGradedAt(), p.isMistakes()));
            }
        List<ExamProgress> rows = new ArrayList<>();
        List<int[]> official = new ArrayList<>();
        for (Exam e : examRepository.findByTenantIdAndStatusOrderByPublishedAtDesc(tenantId, ExamStatus.PUBLISHED)) {
            Submission s = submissions.get(e.getId());
            int toReview = 0;
            if (s != null && s.isGraded()) {
                official.add(new int[] { s.getScore(), s.getTotal() });
                toReview = mistakes(answerKeyRepository.findByExamIdOrderByQuestionNo(e.getId()),
                    latestGraded(s, graded.getOrDefault(e.getId(), List.of()))).size();
            }
            // graded in the order they were started: the latest graded is the one graded last
            List<Score> scores = new ArrayList<>(practice.getOrDefault(e.getId(), List.of()));
            scores.sort(Comparator.comparing(Score::gradedAt));
            Score best = scores.stream().filter(x -> !x.mistakes())
                .max(Comparator.comparingDouble(AttemptService::ratio)).orElse(null);
            rows.add(new ExamProgress(e.getId(), e.getTitle(), e.getPublishedAt(), e.isKeyPublished(),
                s == null ? null : AttemptView.of(s), scores.size(), best,
                scores.isEmpty() ? null : scores.get(scores.size() - 1), scores, toReview));
        }
        return new Progress(rows.size(), official.size(), Reports.averagePercent(official), rows);
    }

    // "Au hasard": an open attempt on one of the student's graded exams, picked at random; not the one
    // practised last when there is a choice (D-44)
    @Transactional
    public RandomPractice randomPractice() {
        String studentId = currentUser.userId();
        String tenantId = currentUser.tenantId();
        Set<String> graded = submissionRepository.findByStudentIdAndTenantId(studentId, tenantId).stream()
            .filter(Submission::isGraded).map(Submission::getExamId).collect(Collectors.toSet());
        List<Exam> eligible = examRepository.findByTenantIdAndStatusOrderByPublishedAtDesc(tenantId, ExamStatus.PUBLISHED)
            .stream().filter(e -> graded.contains(e.getId())).collect(Collectors.toCollection(ArrayList::new));
        if (eligible.isEmpty())
            throw new ConflictException("Aucun test corrigé pour l'instant : passez d'abord un examen, puis entraînez-vous dessus.");
        List<PracticeAttempt> history = practiceRepository.findByStudentIdAndTenantIdOrderByStartedAtAsc(studentId, tenantId);
        if (eligible.size() > 1 && !history.isEmpty()) {
            String last = history.get(history.size() - 1).getExamId();
            eligible.removeIf(e -> e.getId().equals(last));
        }
        Exam pick = eligible.get(ThreadLocalRandom.current().nextInt(eligible.size()));
        return new RandomPractice(pick.getId(), pick.getTitle(), startPractice(pick.getId()));
    }

    private Report report(Exam exam, BaseAttempt attempt) {
        if (!attempt.isGraded())
            throw new ConflictException("Le rapport s'ouvre une fois la copie corrigée.");
        List<ReportRow> rows = Reports.rows(
            questionRepository.findByExamIdOrderByQuestionNo(exam.getId()).stream()
                .filter(q -> attempt.covers(q.getQuestionNo())).toList(),
            answerKeyRepository.findByExamIdOrderByQuestionNo(exam.getId()), attempt.getAnswers());
        return new Report(exam.getId(), exam.getTitle(), null, AttemptView.of(attempt), Reports.count(rows, Outcome.RIGHT),
            Reports.count(rows, Outcome.WRONG), Reports.count(rows, Outcome.BLANK), Reports.count(rows, Outcome.CANCELLED), rows);
    }

    private static double ratio(Score s) {
        return s.total() == 0 ? 0 : s.score() / (double) s.total();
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
        if (attempt.getStatus() == AttemptStatus.SUBMITTED)
            throw new ConflictException("Copie envoyée : les réponses ne peuvent plus changer.");
        // an answer to a question the attempt is not on (D-68) is a 400, like one to no question at all
        Map<String, String> next = new HashMap<>(AnswerNormaliser.normaliseAll(answers, questionRepository.findByExamIdOrderByQuestionNo(attempt.getExamId())
            .stream().filter(q -> attempt.covers(q.getQuestionNo())).toList()));
        // a corrected question keeps the answer it had when its key was shown (D-69)
        for (int no : attempt.getCorrectedNos()) {
            String kept = attempt.getAnswers().get(String.valueOf(no));
            if (kept == null) next.remove(String.valueOf(no)); else next.put(String.valueOf(no), kept);
        }
        attempt.setAnswers(next);
        return saver.apply(attempt);
    }

    private <T extends BaseAttempt> T grade(Exam exam, T attempt, java.util.function.Function<T, T> saver) {
        if (attempt.isGraded())
            return attempt;
        if (!exam.isKeyPublished())
            throw new ConflictException("Le corrigé n'est pas encore publié : la correction sera possible ensuite.");
        GradingService.Grade grade = gradingService.grade(attempt.getAnswers(),
            covered(answerKeyRepository.findByExamIdOrderByQuestionNo(exam.getId()), attempt));
        attempt.grade(grade.score(), grade.total());
        return saver.apply(attempt);
    }

    // the key rows of the questions an attempt is on (all of them, except on my mistakes: D-68)
    static List<AnswerKey> covered(List<AnswerKey> key, BaseAttempt attempt) {
        return key.stream().filter(k -> attempt.covers(k.getQuestionNo())).toList();
    }

    // the graded attempt "my mistakes" come from (D-68): the submission, or a practice attempt graded after it
    private static BaseAttempt latestGraded(Submission submission, List<PracticeAttempt> practice) {
        BaseAttempt latest = submission;
        for (PracticeAttempt p : practice)
            if (p.isGraded() && p.getGradedAt().isAfter(latest.getGradedAt()))
                latest = p;
        return latest;
    }

    // the questions wrong or left blank in a graded attempt, among those it was on; cancelled ones never count
    private static List<Integer> mistakes(List<AnswerKey> key, BaseAttempt attempt) {
        return covered(key, attempt).stream()
            .filter(k -> {
                Outcome o = Reports.outcome(attempt.getAnswers().get(String.valueOf(k.getQuestionNo())), k);
                return o == Outcome.WRONG || o == Outcome.BLANK;
            })
            .map(AnswerKey::getQuestionNo).sorted().toList();
    }
}
