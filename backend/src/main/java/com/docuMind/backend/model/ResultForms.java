package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.docuMind.backend.model.ExamForms.AttemptView;

// Response bodies of the reports, the progress and the trainer's results and dashboard (docs/DESIGN.md
// rules 4, 8, 12; D-43 to D-47). All computed on read from the attempts and the key.
public final class ResultForms {

    private ResultForms() {}

    public enum Outcome { RIGHT, WRONG, BLANK, CANCELLED }

    // one question of a report: what was given, what was right. correct and outcome are null when the
    // key has no row for it yet (a trainer looking at an attempt before the key is complete)
    public record ReportRow(int no, Integer sourceNo, String context, String stem, List<String> options, String topic,
                            String given, String correct, Outcome outcome) {}

    public record Report(String examId, String title, String studentName, AttemptView attempt,
                         int right, int wrong, int blank, int cancelled, List<ReportRow> rows) {}

    // ---- the student's progress ----

    public record Score(String attemptId, int score, int total, Instant gradedAt) {}

    public record ExamProgress(String examId, String title, Instant publishedAt, boolean keyPublished,
                               AttemptView submission, int practiceCount, Score practiceBest, Score practiceLast,
                               List<Score> practice) {}

    // averagePercent: the mean of the official scores (graded exams with total > 0), null if none
    public record Progress(int exams, int graded, Double averagePercent, List<ExamProgress> rows) {}

    public record RandomPractice(String examId, String title, AttemptView attempt) {}

    // ---- the trainer's results ----

    public enum StudentStatus { NOT_STARTED, IN_PROGRESS, GRADED }

    public record StudentResult(String studentId, String name, String email, StudentStatus status,
                                Integer score, Integer total, Instant gradedAt) {}

    public record ExamResults(String examId, String title, boolean keyPublished, int students, int graded,
                              int inProgress, Double averagePercent, List<StudentResult> rows) {}

    public record StudentExamResult(String examId, String title, Instant publishedAt, StudentStatus status,
                                    Integer score, Integer total, Instant gradedAt) {}

    public record StudentResults(String studentId, String name, String email, int graded, Double averagePercent,
                                 List<StudentExamResult> exams) {}

    // ---- the dashboard (GRADED submissions only, practice never counts) ----

    // choices: how many graded students ticked each letter; topWrongAnswer: the most frequent wrong answer
    public record QuestionStat(int no, Integer sourceNo, String stem, String topic, String correct, boolean cancelled,
                               int graded, int right, int wrong, int blank, Double wrongRate,
                               Map<String, Integer> choices, String topWrongAnswer, int topWrongCount) {}

    public record TopicStat(String topic, int questions, int answers, int wrong, Double wrongRate) {}

    public record ExamAnalytics(String examId, String title, int students, int graded, Double averagePercent,
                                List<QuestionStat> questions, List<TopicStat> topics) {}

    public record ExamOverview(String examId, String title, Instant publishedAt, boolean keyPublished, int students,
                               int graded, Double averagePercent) {}

    public record WorstQuestion(String examId, String examTitle, int no, String stem, String topic, int graded,
                                Double wrongRate) {}

    public record FormationAnalytics(int students, List<ExamOverview> exams, List<TopicStat> topics,
                                     List<WorstQuestion> worstQuestions) {}
}
