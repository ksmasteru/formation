package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import com.docuMind.backend.model.CourseForms.ThemeInput;
import com.docuMind.backend.model.CourseForms.ThemeView;
import com.docuMind.backend.model.enums.AttemptStatus;
import com.docuMind.backend.model.enums.ExamStatus;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

// Request and response bodies of the exam endpoints (docs/EXAM_PLAN.md slice 1).
public final class ExamForms {

    private ExamForms() {}

    // a question as everyone sees it (never with its answer)
    // theme: its branch and theme (D-65), null if not classified
    // platform: drawn from the platform's bank (D-66), told to the staff only
    // aiLetters, aiExplanation: the answer the AI proposed for a test from photos (D-70), staff only
    public record Question(int no, Integer sourceNo, String context, String stem, List<String> options, String topic,
                           ThemeView theme, boolean platform, String aiLetters, String aiExplanation) {
        public static Question of(ExamQuestion q, Map<String, ThemeView> themes, boolean staff) {
            return new Question(q.getQuestionNo(), q.getSourceNo(), q.getContext(), q.getStem(), q.getOptions(), q.getTopic(),
                q.getThemeId() == null ? null : themes.get(q.getThemeId()), staff && q.getPlatformQuestionId() != null,
                staff ? q.getAiLetters() : null, staff ? q.getAiExplanation() : null);
        }
    }

    // a question sent by the trainer. from: its number before this change (null for a new one), so
    // its key row follows it when questions are reordered or deleted
    public record QuestionInput(
        Integer from,
        Integer sourceNo,
        String context,
        @NotBlank(message = "Une question n'a pas de texte.") String stem,
        @NotNull @Size(min = 2, max = 6, message = "Une question a de 2 à 6 options.")
        List<@NotBlank(message = "Une option est vide.") String> options,
        @Size(max = 80, message = "Un thème fait au plus 80 caractères.") String topic,
        // its branch and theme (D-65), an existing one whatever the case or a new one; null: not classified
        @Valid ThemeInput theme) {}

    public record QuestionsInput(@NotNull @Valid List<QuestionInput> questions) {}

    // a student's own submission or practice attempt
    // submittedAt: when a submission was sent (null for practice, or not sent yet)
    // questionNos: the questions of a practice attempt on my mistakes (D-68), null = the whole exam
    public record AttemptView(String id, AttemptStatus status, Map<String, String> answers, Integer score,
                              Integer total, Instant startedAt, Instant gradedAt, Instant submittedAt,
                              List<Integer> questionNos, List<Integer> correctedNos) {
        public static AttemptView of(BaseAttempt a) {
            return new AttemptView(a.getId(), a.getStatus(), a.getAnswers(), a.getScore(), a.getTotal(),
                a.getStartedAt(), a.getGradedAt(), a instanceof Submission s ? s.getSubmittedAt() : null,
                a instanceof PracticeAttempt p ? p.getQuestionNos() : null, a.getCorrectedNos());
        }
    }

    // one line of the exam list. mySubmission: the student's own (null for staff, or not started)
    // themes: the branches and themes it is about (D-62)
    // resultsAt: when the results go out by themselves, if the trainer chose a date (D-64)
    public record ExamSummary(String id, String title, ExamStatus status, int questionCount, Instant createdAt,
                              Instant publishedAt, boolean keyPublished, String extractionError, AttemptView mySubmission,
                              List<ThemeView> themes, Instant resultsAt) {}

    // locked: a submission exists, the questions can no longer change (staff only, false for students).
    // warnings: what the extraction asks the trainer to check (staff only, empty for students)
    // testFile: "PDF" or "WORD", the kind of file the questions were read from (D-53), "IMAGES" for photos (D-70)
    // images: how many photos a test from photos has (pages 1..images), 0 otherwise
    public record ExamDetail(String id, String title, ExamStatus status, String extractionError, Instant publishedAt,
                             boolean keyPublished, boolean hasAnswerPdf, boolean locked, List<String> warnings,
                             List<Question> questions, String testFile, List<ThemeView> themes, Instant resultsAt,
                             int images) {}

    // a test from photos (D-70): its title (optional, given last: D-72), and the branch and theme of its
    // questions as for a file (D-65)
    public record PhotoExamInput(
        @Size(max = 200, message = "Le titre du test fait au plus 200 caractères.") String title,
        com.docuMind.backend.model.enums.Branch branch,
        @Size(max = 80, message = "Un thème fait au plus 80 caractères.") String theme) {}

    // when the results go out (D-64): now, or at that date and time (in the future)
    public record ResultsInput(boolean now, Instant at) {}

    // "Publier le test" (D-72): the test's title, given last, once its questions and answers are checked
    // (null: kept), and when the results go out, as in ResultsInput (needed when the key is complete)
    public record PublishInput(String title, boolean now, Instant at) {
        public ResultsInput results() {
            return now || at != null ? new ResultsInput(now, at) : null;
        }
    }

    // the text the reading worked from, for the review next to a Word file (no PDF to show)
    public record SourceText(String fileName, String testFile, String text) {}

    // the answer PDF's upload: the exam, and what its highlights gave (D-40). keyFilled: the questions
    // whose draft key row came from a highlight (0 when the key is already published: it is left alone)
    public record AnswerPdfResult(ExamDetail exam, int keyFilled, List<String> warnings) {}

    // one row of the key: sorted letters, '' allowed only when cancelled
    public record KeyRow(@Min(1) int questionNo, String correctOptions, boolean cancelled) {
        public static KeyRow of(AnswerKey k) {
            return new KeyRow(k.getQuestionNo(), k.getCorrectOptions(), k.isCancelled());
        }
    }

    public record KeyInput(@NotNull @Valid List<KeyRow> rows) {}

    public record KeyView(boolean published, Instant publishedAt, List<KeyRow> rows) {}

    // {"1": "AC", "2": "B"}: the whole map, as on screen
    public record AnswersInput(@NotNull Map<String, String> answers) {}
}
