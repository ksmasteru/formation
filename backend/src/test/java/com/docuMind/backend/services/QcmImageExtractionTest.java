package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;

import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.QcmExtractionService.KeySource;
import com.docuMind.backend.services.QcmExtractionService.Outcome;
import com.fasterxml.jackson.databind.ObjectMapper;

// A test from photos (DESIGN D-70) with a mocked chat model and invented questions: the photos go to the
// vision model in one call, the answers are proposed by a second call and become the draft key with
// their reasons; bad letters are dropped, a hard-to-read part flags its card, a failed answer call
// leaves the questions.
class QcmImageExtractionTest {

    final ChatModel chat = mock(ChatModel.class);
    final ObjectMapper json = new ObjectMapper();
    final QcmExtractionService service = new QcmExtractionService(mock(ExamRepository.class),
        mock(ExamQuestionRepository.class), mock(AnswerKeyRepository.class), mock(FileContentRepository.class),
        new AnswerPdfKeyReader(), chat, json, null, null, null, null,
        new QcmImageReader(chat, json, "gpt-4o"), new AiAnswerService(chat, json, "gpt-4o"));

    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10};
    static final List<QcmImageReader.Image> PHOTOS = List.of(
        new QcmImageReader.Image(JPEG, "image/jpeg"), new QcmImageReader.Image(JPEG, "image/jpeg"));

    static final String READ = """
        {"questions": [
          {"sourceNo": 1, "context": null, "stem": "La fréquence respiratoire normale de l'adulte est :",
           "options": ["8 à 10 cycles par minute", "12 à 20 cycles par minute", "25 à 30 cycles par minute"],
           "topic": "Soins respiratoires", "unreadable": null},
          {"sourceNo": 2, "context": null, "stem": "Les signes d'une déshydratation sont :",
           "options": ["une soif intense", "une peau sèche", "une polyurie (bonne réponse)", "un pli cutané persistant"],
           "topic": "Hydratation", "unreadable": "fin de l'option D coupée"},
          {"sourceNo": 3, "context": null, "stem": "L'unité de l'insuline est :",
           "options": ["le milligramme", "l'unité internationale"], "topic": "Pharmacologie", "unreadable": null}]}""";

    static final String ANSWERS = """
        {"answers": [
          {"no": 1, "letters": ["B"], "explanation": "Normale : 12 à 20 cycles par minute."},
          {"no": 2, "letters": ["D", "a", "B"], "explanation": "Soif, peau sèche, pli cutané."},
          {"no": 3, "letters": ["C"], "explanation": "Lettre hors des options."}]}""";

    @Test
    void thePhotosAreReadThenTheAnswersProposed() {
        when(chat.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"),
            QcmExtractionServiceTest.reply(ANSWERS, "STOP"));

        Outcome outcome = service.extractImages(PHOTOS, List.of("Hydratation"));

        assertThat(outcome.error()).isNull();
        assertThat(outcome.reader()).isEqualTo(QcmExtractionService.Reader.AI);
        assertThat(outcome.questions()).hasSize(3);
        assertThat(outcome.questions().get(1).options().get(2)).isEqualTo("une polyurie");   // the mark is stripped
        assertThat(outcome.warnings()).contains("Question 2 : difficile à lire sur la photo (fin de l'option D coupée).");

        // the draft key: sorted letters; question 3's letter beyond its options is dropped
        assertThat(outcome.keySource()).isEqualTo(KeySource.AI);
        assertThat(outcome.key()).extracting(QcmFormat.KeyDraft::questionNo, QcmFormat.KeyDraft::letters)
            .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(1, "B"), org.assertj.core.groups.Tuple.tuple(2, "ABD"));
        assertThat(outcome.suggestions().get(1).explanation()).isEqualTo("Normale : 12 à 20 cycles par minute.");
        assertThat(outcome.keyWarnings()).contains(QcmExtractionService.FROM_AI,
            "Question 3 : pas de réponse proposée par l'IA, cochez-la à la main.");

        // both photos went in the first call; the second had the questions as text, options lettered
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(chat, times(2)).call(prompts.capture());
        UserMessage photos = (UserMessage) prompts.getAllValues().get(0).getInstructions().get(1);
        assertThat(photos.getMedia()).hasSize(2);
        assertThat(photos.getText()).contains("KNOWN TOPICS: Hydratation");
        String questions = prompts.getAllValues().get(1).getInstructions().get(1).getText();
        assertThat(questions).contains("Question 2", "D) un pli cutané persistant").doesNotContain("bonne réponse");
    }

    @Test
    void aFailedAnswerCallLeavesTheQuestions() {
        when(chat.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"))
            .thenThrow(new RuntimeException("timeout"));

        Outcome outcome = service.extractImages(PHOTOS, List.of());

        assertThat(outcome.error()).isNull();
        assertThat(outcome.questions()).hasSize(3);
        assertThat(outcome.keySource()).isEqualTo(KeySource.NONE);
        assertThat(outcome.keyWarnings()).containsExactly(QcmExtractionService.NO_AI_ANSWERS);
    }

    @Test
    void anUnusableReadingIsRetriedOnceThenFails() {
        String bad = "{\"questions\": [{\"sourceNo\": 1, \"context\": null, \"stem\": \"Q ?\", \"options\": [\"seule\"], "
            + "\"topic\": null, \"unreadable\": null}]}";
        when(chat.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(bad, "STOP"));

        Outcome outcome = service.extractImages(PHOTOS, List.of());

        assertThat(outcome.error()).startsWith("Les questions n'ont pas pu être lues sur les photos")
            .contains("La question 1 a 1 option");
        verify(chat, times(2)).call(any(Prompt.class));
    }

    @Test
    void noPhotosFailsAtOnce() {
        assertThat(service.extractImages(List.of(), List.of()).error()).isEqualTo(QcmExtractionService.NO_IMAGES);
    }

    @Test
    void photosAreRecognisedByTheirBytes() {
        assertThat(ImageFiles.typeOf(JPEG)).isEqualTo("image/jpeg");
        assertThat(ImageFiles.typeOf(new byte[] {(byte) 0x89, 'P', 'N', 'G', 13, 10, 26, 10, 0})).isEqualTo("image/png");
        assertThat(ImageFiles.typeOf("RIFF\0\0\0\0WEBPVP8 ".getBytes())).isEqualTo("image/webp");
        assertThat(ImageFiles.typeOf("%PDF-1.7".getBytes())).isNull();
        byte[] heic = "\0\0\0\u0018ftypheic\0\0\0\0".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
        assertThat(ImageFiles.typeOf(heic)).isNull();
        assertThat(ImageFiles.isHeic(heic)).isTrue();
    }
}
