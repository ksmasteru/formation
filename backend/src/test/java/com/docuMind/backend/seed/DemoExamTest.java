package com.docuMind.backend.seed;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.services.AnswerNormaliser;
import com.docuMind.backend.services.GradingService;

// The dev seed's invented exam holds together (docs/EXAM_PLAN.md slice 5): valid questions, a key
// the app would accept, the student's answers as autosave would store them, the expected grade, and
// a test PDF that prints the same text. No database.
class DemoExamTest {

    final List<ExamQuestion> questions = DemoExam.questions("exam");
    final List<AnswerKey> key = DemoExam.key("exam");

    @Test
    void questionsAreValid() {
        assertThat(questions).hasSize(10);
        for (ExamQuestion q : questions) {
            assertThat(q.getStem()).isNotBlank();
            assertThat(q.getOptions()).hasSizeBetween(2, 6).allSatisfy(o -> assertThat(o).isNotBlank());
            assertThat(q.getTopic()).isNotBlank().hasSizeLessThanOrEqualTo(80);
            assertThat(q.getSourceNo()).isEqualTo(q.getQuestionNo());
        }
        assertThat(questions.get(4).getContext()).isNotNull().isEqualTo(questions.get(5).getContext());
    }

    @Test
    void keyIsValidWithOneCancelledQuestion() {
        assertThat(key).hasSize(questions.size());
        assertThat(key).filteredOn(AnswerKey::isCancelled).singleElement()
            .satisfies(k -> assertThat(k.getCorrectOptions()).isEmpty());
        for (AnswerKey k : key) {
            if (k.isCancelled())
                continue;
            int options = questions.get(k.getQuestionNo() - 1).getOptions().size();
            assertThat(k.getCorrectOptions()).isNotEmpty().hasSizeLessThanOrEqualTo(6)
                .isEqualTo(AnswerNormaliser.normalise(k.getCorrectOptions(), options));
        }
    }

    @Test
    void answersAreStoredAsIsAndGradeSixOutOfNine() {
        assertThat(AnswerNormaliser.normaliseAll(DemoExam.answers(), questions)).isEqualTo(DemoExam.answers());
        assertThat(DemoExam.answers()).doesNotContainKey("9");   // the blank one
        assertThat(new GradingService().grade(DemoExam.answers(), key)).isEqualTo(new GradingService.Grade(6, 9));
    }

    @Test
    void testPdfPrintsEveryQuestionWordForWord() throws Exception {
        String text;
        try (PDDocument doc = PDDocument.load(DemoExam.pdf())) {
            text = new PDFTextStripper().getText(doc).replaceAll("\\s+", " ");
        }
        for (ExamQuestion q : questions) {
            assertThat(text).contains(q.getQuestionNo() + ". " + q.getStem());
            for (int o = 0; o < q.getOptions().size(); o++)
                assertThat(text).contains((char) ('A' + o) + ") " + q.getOptions().get(o));
        }
        assertThat(text).containsOnlyOnce(questions.get(4).getContext());
    }

    @Test
    void longLinesAreWrapped() throws Exception {
        for (String line : DemoExam.lines())
            assertThat(String.join(" ", DemoExam.wrap(line))).isEqualTo(line);
        assertThat(DemoExam.wrap(questions.get(4).getContext())).hasSizeGreaterThan(1);
    }
}
