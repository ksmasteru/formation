package com.docuMind.backend.seed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

import com.docuMind.backend.model.AnswerKey;
import com.docuMind.backend.model.ExamQuestion;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.AnswerNormaliser;
import com.docuMind.backend.services.AnswerPdfKeyReader;
import com.docuMind.backend.services.GradingService;
import com.docuMind.backend.services.QcmExtractionService;
import com.docuMind.backend.services.QcmFormat;
import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.ObjectMapper;

// The dev seed's invented exam holds together (docs/EXAM_PLAN.md slice 5): valid questions, a key
// the app would accept, the student's answers as autosave would store them, the expected grade, and
// a PDF in the standard format that reads back as the same exam. No database.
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

    // the standard format read back by code (QcmFormat): the same questions and the same key, no AI call
    @Test
    void itsPdfReadsBackAsTheSameExamWithoutTheModel() {
        ChatModel chat = mock(ChatModel.class);
        QcmExtractionService reader = new QcmExtractionService(mock(ExamRepository.class), mock(ExamQuestionRepository.class),
            mock(AnswerKeyRepository.class), mock(FileContentRepository.class), new AnswerPdfKeyReader(), chat,
            new ObjectMapper(), null, null, null, null, null, null);

        QcmExtractionService.Outcome outcome = reader.extract(DemoExam.pdf(), List.of());

        assertThat(outcome.error()).isNull();
        assertThat(outcome.reader()).isEqualTo(QcmExtractionService.Reader.FORMAT);
        assertThat(outcome.warnings()).isEmpty();
        assertThat(outcome.questions()).hasSize(questions.size());
        for (int i = 0; i < questions.size(); i++) {
            ExamQuestion want = questions.get(i);
            Extracted got = outcome.questions().get(i);
            assertThat(got.sourceNo()).isEqualTo(want.getSourceNo());
            assertThat(got.context()).isEqualTo(want.getContext());
            assertThat(got.stem()).isEqualTo(want.getStem());
            assertThat(got.options()).isEqualTo(want.getOptions());
            assertThat(got.topic()).isEqualTo(want.getTopic());
        }
        assertThat(outcome.keySource()).isEqualTo(QcmExtractionService.KeySource.ANSWERS_SECTION);
        assertThat(outcome.keyWarnings()).isEmpty();
        assertThat(outcome.key()).containsExactlyElementsOf(key.stream()
            .map(k -> new QcmFormat.KeyDraft(k.getQuestionNo(), k.getCorrectOptions(), k.isCancelled())).toList());
        verifyNoInteractions(chat);
    }

    @Test
    void longLinesAreWrapped() throws Exception {
        for (String line : DemoExam.lines())
            assertThat(String.join(" ", DemoExam.wrap(line))).isEqualTo(line);
        assertThat(DemoExam.wrap(questions.get(4).getContext())).hasSizeGreaterThan(1);
    }
}
