package com.docuMind.backend.services;

import java.nio.charset.StandardCharsets;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.docuMind.backend.model.ResultForms.StudentOverview;
import com.docuMind.backend.exception.ConflictException;
import com.docuMind.backend.exception.NotFoundException;
import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.Exam;
import com.docuMind.backend.model.ExamForms.AttemptView;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.model.ResultForms.ExamAnalytics;
import com.docuMind.backend.model.ResultForms.ExamOverview;
import com.docuMind.backend.model.ResultForms.ExamResults;
import com.docuMind.backend.model.ResultForms.FormationAnalytics;
import com.docuMind.backend.model.ResultForms.Outcome;
import com.docuMind.backend.model.ResultForms.QuestionStat;
import com.docuMind.backend.model.ResultForms.Report;
import com.docuMind.backend.model.ResultForms.ReportRow;
import com.docuMind.backend.model.ResultForms.StudentExamResult;
import com.docuMind.backend.model.ResultForms.StudentResult;
import com.docuMind.backend.model.ResultForms.StudentResults;
import com.docuMind.backend.model.ResultForms.StudentStatus;
import com.docuMind.backend.model.ResultForms.WorstQuestion;
import com.docuMind.backend.model.Submission;
import com.docuMind.backend.model.User;
import com.docuMind.backend.model.enums.ExamStatus;
import com.docuMind.backend.model.enums.UserRole;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.SubmissionRepository;
import com.docuMind.backend.repository.UserRepository;
import com.docuMind.backend.security.CurrentUser;

// What the trainer and assistants see of the students' work (docs/DESIGN.md rule 8, D-45): scores per
// exam and per student, a student's answers next to the key, and the dashboard of where students
// fail, per question and per topic. Official submissions only: practice is the student's own and
// never counts. The controller restricts it to OWNER and ASSISTANT; everything is tenant-scoped.
@Service
@Transactional(readOnly = true)
public class ResultsService {

    private static final int WORST_QUESTIONS = 10;

    private final ExamRepository examRepository;
    private final ExamQuestionRepository questionRepository;
    private final AnswerKeyRepository answerKeyRepository;
    private final SubmissionRepository submissionRepository;
    private final UserRepository userRepository;
    private final CurrentUser currentUser;
    private final ThemeService themeService;

    public ResultsService(ExamRepository examRepository, ExamQuestionRepository questionRepository,
                          AnswerKeyRepository answerKeyRepository, SubmissionRepository submissionRepository,
                          UserRepository userRepository, CurrentUser currentUser,
                          ThemeService themeService) {
        this.themeService = themeService;
        this.examRepository = examRepository;
        this.questionRepository = questionRepository;
        this.answerKeyRepository = answerKeyRepository;
        this.submissionRepository = submissionRepository;
        this.userRepository = userRepository;
        this.currentUser = currentUser;
    }

    // every student of the formation and their submission to this exam
    public ExamResults examResults(String examId) {
        Exam exam = exam(examId);
        Map<String, Submission> byStudent = new HashMap<>();
        submissionRepository.findByExamId(examId).forEach(s -> byStudent.put(s.getStudentId(), s));
        List<StudentResult> rows = new ArrayList<>();
        int graded = 0, submitted = 0, inProgress = 0;
        List<int[]> scores = new ArrayList<>();
        for (User student : students()) {
            Submission s = byStudent.get(student.getId());
            StudentStatus status = status(s);
            if (status == StudentStatus.GRADED) {
                graded++;
                scores.add(new int[] { s.getScore(), s.getTotal() });
            } else if (status == StudentStatus.SUBMITTED)
                submitted++;
            else if (status == StudentStatus.IN_PROGRESS)
                inProgress++;
            rows.add(new StudentResult(student.getId(), name(student), student.getEmail(), status,
                s == null ? null : s.getScore(), s == null ? null : s.getTotal(), s == null ? null : s.getSubmittedAt(),
                s == null ? null : s.getGradedAt()));
        }
        // graded first, best score first; then sent; then in progress; then not started, by name
        rows.sort(Comparator.comparingInt((StudentResult r) -> -r.status().ordinal())
            .thenComparing(r -> r.score() == null ? 0 : -r.score())
            .thenComparing(StudentResult::name, String.CASE_INSENSITIVE_ORDER));
        return new ExamResults(exam.getId(), exam.getTitle(), exam.isKeyPublished(), rows.size(), graded, submitted,
            inProgress, Reports.averagePercent(scores), rows);
    }

    // a student's submission next to the key (outcomes once the key has the question's row), once the
    // student has sent it: answers still being written stay theirs (D-57)
    public Report studentReport(String examId, String studentId) {
        Exam exam = exam(examId);
        User student = student(studentId);
        Submission s = submissionRepository.findByExamIdAndStudentId(examId, studentId)
            .orElseThrow(() -> new NotFoundException("Cet étudiant n'a pas commencé ce test."));
        if (!s.isSubmitted())
            throw new ConflictException("Cet étudiant n'a pas encore envoyé sa copie : elle sera visible une fois envoyée.");
        List<ReportRow> rows = Reports.rows(questionRepository.findByExamIdOrderByQuestionNo(examId),
            answerKeyRepository.findByExamIdOrderByQuestionNo(examId), s.getAnswers());
        return new Report(exam.getId(), exam.getTitle(), name(student), AttemptView.of(s), Reports.count(rows, Outcome.RIGHT),
            Reports.count(rows, Outcome.WRONG), Reports.count(rows, Outcome.BLANK), Reports.count(rows, Outcome.CANCELLED), rows);
    }

    // one student across the published exams, newest first
    public StudentResults studentResults(String studentId) {
        User student = student(studentId);
        Map<String, Submission> byExam = new HashMap<>();
        submissionRepository.findByStudentIdAndTenantId(studentId, currentUser.tenantId())
            .forEach(s -> byExam.put(s.getExamId(), s));
        List<StudentExamResult> exams = new ArrayList<>();
        List<int[]> scores = new ArrayList<>();
        int submitted = 0;
        for (Exam e : publishedExams()) {
            Submission s = byExam.get(e.getId());
            StudentStatus status = status(s);
            if (status == StudentStatus.GRADED)
                scores.add(new int[] { s.getScore(), s.getTotal() });
            if (status == StudentStatus.GRADED || status == StudentStatus.SUBMITTED)
                submitted++;
            exams.add(new StudentExamResult(e.getId(), e.getTitle(), e.getPublishedAt(), status,
                s == null ? null : s.getScore(), s == null ? null : s.getTotal(), s == null ? null : s.getSubmittedAt(),
                s == null ? null : s.getGradedAt()));
        }
        return new StudentResults(student.getId(), name(student), student.getEmail(), exams.size(), submitted,
            scores.size(), Reports.averagePercent(scores), exams);
    }

    // The Students tab (D-58): every student of the formation, what they sent of the published
    // exams and their average on the graded ones, by name
    public List<StudentOverview> studentsOverview() {
        Set<String> published = new HashSet<>();
        publishedExams().forEach(e -> published.add(e.getId()));
        Map<String, List<Submission>> byStudent = new HashMap<>();
        for (Submission s : submissionRepository.findByTenantId(currentUser.tenantId()))
            if (published.contains(s.getExamId()))
                byStudent.computeIfAbsent(s.getStudentId(), k -> new ArrayList<>()).add(s);
        List<StudentOverview> out = new ArrayList<>();
        for (User student : students()) {
            List<Submission> sent = byStudent.getOrDefault(student.getId(), List.of()).stream()
                .filter(Submission::isSubmitted).toList();
            List<int[]> scores = sent.stream().filter(Submission::isGraded).map(s -> new int[] { s.getScore(), s.getTotal() }).toList();
            Instant last = sent.stream().map(Submission::getSubmittedAt).filter(java.util.Objects::nonNull)
                .max(Comparator.naturalOrder()).orElse(null);
            out.add(new StudentOverview(student.getId(), name(student), student.getEmail(), published.size(), sent.size(),
                scores.size(), Reports.averagePercent(scores), last));
        }
        return out;
    }

    // where students fail on this exam: per question (worst first) and per topic
    public ExamAnalytics examAnalytics(String examId) {
        Exam exam = exam(examId);
        List<Submission> graded = gradedOf(examId);
        List<QuestionStat> stats = stats(examId, graded);
        return new ExamAnalytics(exam.getId(), exam.getTitle(), students().size(), graded.size(),
            Reports.averagePercent(graded.stream().map(s -> new int[] { s.getScore(), s.getTotal() }).toList()),
            stats, Reports.topics(stats));
    }

    // the formation: each published exam, the topics across exams, the worst questions
    public FormationAnalytics formationAnalytics() {
        int students = students().size();
        List<ExamOverview> exams = new ArrayList<>();
        List<QuestionStat> all = new ArrayList<>();
        List<WorstQuestion> worst = new ArrayList<>();
        for (Exam e : publishedExams()) {
            List<Submission> submissions = submissionRepository.findByExamId(e.getId());
            List<Submission> graded = submissions.stream().filter(Submission::isGraded).toList();
            int sent = (int) submissions.stream().filter(Submission::isSubmitted).count();
            exams.add(new ExamOverview(e.getId(), e.getTitle(), e.getPublishedAt(), e.isKeyPublished(), students, sent,
                graded.size(), Reports.averagePercent(graded.stream().map(s -> new int[] { s.getScore(), s.getTotal() }).toList()),
                themeService.views(e.getThemeIds()), e.getKeyReleaseAt()));
            if (graded.isEmpty())
                continue;
            List<QuestionStat> stats = stats(e.getId(), graded);
            all.addAll(stats);
            for (QuestionStat q : stats)
                if (q.wrongRate() != null)
                    worst.add(new WorstQuestion(e.getId(), e.getTitle(), q.no(), q.stem(), q.topic(), q.graded(), q.wrongRate()));
        }
        worst.sort(Comparator.comparing(WorstQuestion::wrongRate).reversed().thenComparing(WorstQuestion::graded, Comparator.reverseOrder()));
        return new FormationAnalytics(students, exams, Reports.topics(all), worst.subList(0, Math.min(worst.size(), WORST_QUESTIONS)));
    }

    // one row per student (name, e-mail, status, score, total, graded at), one column per question
    // (juste / faux / vide / annulée). UTF-8 with a BOM and ";" so that Excel opens it as is
    public byte[] csv(String examId) {
        Exam exam = exam(examId);
        List<ExamQuestion> questions = questionRepository.findByExamIdOrderByQuestionNo(examId);
        List<AnswerKey> key = answerKeyRepository.findByExamIdOrderByQuestionNo(examId);
        Map<String, Submission> byStudent = new HashMap<>();
        submissionRepository.findByExamId(examId).forEach(s -> byStudent.put(s.getStudentId(), s));
        DateTimeFormatter date = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm").withZone(ZoneId.of("Africa/Casablanca"));

        StringBuilder out = new StringBuilder("﻿");
        List<String> header = new ArrayList<>(List.of("Nom", "E-mail", "Statut", "Score", "Total", "Corrigé le"));
        questions.forEach(q -> header.add("Q" + q.getQuestionNo()));
        line(out, header);
        for (User student : students()) {
            Submission s = byStudent.get(student.getId());
            StudentStatus status = status(s);
            List<String> cells = new ArrayList<>(List.of(name(student), student.getEmail(),
                switch (status) { case GRADED -> "corrigé"; case SUBMITTED -> "envoyé"; case IN_PROGRESS -> "en cours";
                    case NOT_STARTED -> "non commencé"; },
                s == null || s.getScore() == null ? "" : String.valueOf(s.getScore()),
                s == null || s.getTotal() == null ? "" : String.valueOf(s.getTotal()),
                s == null || s.getGradedAt() == null ? "" : date.format(s.getGradedAt())));
            List<ReportRow> rows = status == StudentStatus.GRADED ? Reports.rows(questions, key, s.getAnswers()) : List.of();
            for (int i = 0; i < questions.size(); i++)
                cells.add(rows.isEmpty() || rows.get(i).outcome() == null ? "" : switch (rows.get(i).outcome()) {
                    case RIGHT -> "juste"; case WRONG -> "faux"; case BLANK -> "vide"; case CANCELLED -> "annulée"; });
            line(out, cells);
        }
        return out.toString().getBytes(StandardCharsets.UTF_8);
    }

    public String csvName(String examId) {
        return exam(examId).getTitle().replaceAll("[\\\\/:*?\"<>|]", "-") + " - résultats.csv";
    }

    // ---- helpers ----

    private Exam exam(String examId) {
        return examRepository.findByIdAndTenantId(examId, currentUser.tenantId())
            .orElseThrow(() -> new NotFoundException("Ce test n'existe pas."));
    }

    private List<Exam> publishedExams() {
        return examRepository.findByTenantIdAndStatusOrderByPublishedAtDesc(currentUser.tenantId(), ExamStatus.PUBLISHED);
    }

    private List<User> students() {
        return userRepository.findByTenantIdAndRoleInOrderByNameAsc(currentUser.tenantId(), Set.of(UserRole.STUDENT));
    }

    private User student(String studentId) {
        return userRepository.findByIdAndTenantId(studentId, currentUser.tenantId())
            .filter(u -> u.getRole() == UserRole.STUDENT)
            .orElseThrow(() -> new NotFoundException("Cet étudiant n'existe pas."));
    }

    private List<Submission> gradedOf(String examId) {
        return submissionRepository.findByExamId(examId).stream().filter(Submission::isGraded).toList();
    }

    private List<QuestionStat> stats(String examId, List<Submission> graded) {
        return Reports.questionStats(questionRepository.findByExamIdOrderByQuestionNo(examId),
            answerKeyRepository.findByExamIdOrderByQuestionNo(examId), graded.stream().map(Submission::getAnswers).toList());
    }

    private static StudentStatus status(Submission s) {
        return s == null ? StudentStatus.NOT_STARTED : s.isGraded() ? StudentStatus.GRADED
            : s.isSubmitted() ? StudentStatus.SUBMITTED : StudentStatus.IN_PROGRESS;
    }

    static String name(User u) {
        String full = ((u.getFirstName() == null ? "" : u.getFirstName()) + " " + (u.getLastName() == null ? "" : u.getLastName())).strip();
        return !full.isEmpty() ? full : u.getName() != null && !u.getName().isBlank() ? u.getName() : u.getEmail();
    }

    private static void line(StringBuilder out, List<String> cells) {
        for (int i = 0; i < cells.size(); i++) {
            String c = cells.get(i) == null ? "" : cells.get(i);
            if (!c.isEmpty() && "=+-@\t\r".indexOf(c.charAt(0)) >= 0)
                c = "'" + c;   // a name read as a formula by Excel
            if (c.contains(";") || c.contains("\"") || c.contains("\n"))
                c = "\"" + c.replace("\"", "\"\"") + "\"";
            out.append(i == 0 ? "" : ";").append(c);
        }
        out.append("\r\n");
    }
}
