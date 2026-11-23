package com.docuMind.backend.model;

import java.time.Instant;
import java.util.List;
import java.util.Map;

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
    public record Question(int no, Integer sourceNo, String context, String stem, List<String> options, String topic) {
        public static Question of(ExamQuestion q) {
            return new Question(q.getQuestionNo(), q.getSourceNo(), q.getContext(), q.getStem(), q.getOptions(), q.getTopic());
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
        @Size(max = 80, message = "Un thème fait au plus 80 caractères.") String topic) {}

    public record QuestionsInput(@NotNull @Valid List<QuestionInput> questions) {}

    // a student's own submission or practice attempt
    public record AttemptView(String id, AttemptStatus status, Map<String, String> answers, Integer score,
                              Integer total, Instant startedAt, Instant gradedAt) {
        public static AttemptView of(BaseAttempt a) {
            return new AttemptView(a.getId(), a.getStatus(), a.getAnswers(), a.getScore(), a.getTotal(),
                a.getStartedAt(), a.getGradedAt());
        }
    }

    // one line of the exam list. mySubmission: the student's own (null for staff, or not started)
    public record ExamSummary(String id, String title, ExamStatus status, int questionCount, Instant createdAt,
                              Instant publishedAt, boolean keyPublished, String extractionError, AttemptView mySubmission) {}

    // locked: a submission exists, the questions can no longer change (staff only, false for students).
    // warnings: what the extraction asks the trainer to check (staff only, empty for students)
    public record ExamDetail(String id, String title, ExamStatus status, String extractionError, Instant publishedAt,
                             boolean keyPublished, boolean hasAnswerPdf, boolean locked, List<String> warnings,
                             List<Question> questions) {}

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
