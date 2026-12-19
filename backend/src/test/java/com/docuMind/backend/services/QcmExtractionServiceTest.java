package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;

import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.QcmFormat.KeyDraft;
import com.docuMind.backend.services.QcmText.Extracted;
import com.docuMind.backend.support.TestPdfs;
import com.fasterxml.jackson.databind.ObjectMapper;

// The question extraction with a mocked chat model, on an invented QCM made into a real PDF
// (src/test/resources/qcm/): the standard format read with no model call, what reaches the model
// otherwise (never the RÉPONSES section), parsing, marks, retry, failures, the draft key.
class QcmExtractionServiceTest {

    final ChatModel chat = mock(ChatModel.class);
    final QcmExtractionService service = new QcmExtractionService(mock(ExamRepository.class),
        mock(ExamQuestionRepository.class), mock(AnswerKeyRepository.class), mock(FileContentRepository.class),
        new AnswerPdfKeyReader(), chat, new ObjectMapper(), null, null, null, null, null, null);

    static ChatResponse reply(String json, String finish) {
        return new ChatResponse(List.of(new Generation(new AssistantMessage(json),
            ChatGenerationMetadata.builder().finishReason(finish).build())));
    }

    static byte[] qcm() throws Exception {
        return TestPdfs.pdf(TestPdfs.fixture("qcm-invente.txt"));
    }

    @Test
    void theQuestionsAreReadWithoutTheirAnswers() throws Exception {
        when(chat.call(any(Prompt.class))).thenReturn(reply(TestPdfs.text("qcm-invente-reply.json"), "STOP"));

        QcmExtractionService.Outcome outcome = service.extract(qcm(), List.of("Hydratation", "Pharmacologie"));

        assertThat(outcome.error()).isNull();
        List<Extracted> qs = outcome.questions();
        assertThat(qs).hasSize(5);
        assertThat(qs.get(1).options()).hasSize(5);
        assertThat(qs.get(2).context()).startsWith("Cas clinique (questions 3 et 4)");
        assertThat(qs.get(3).options().get(0)).isEqualTo("une hypoxémie");          // the mark is stripped
        assertThat(qs.get(3).topic()).isEqualTo("Soins respiratoires");
        assertThat(outcome.warnings()).contains("Ligne de réponse retirée du sujet : « Réponse : b ».",
            "Question 4 : marque de bonne réponse retirée « (bonne réponse) ».");
        assertThat(outcome.warnings()).noneMatch(w -> w.startsWith("Option du PDF absente"));

        // the answer line never reached the model; the formation's topics did
        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chat).call(prompt.capture());
        String sent = prompt.getValue().getInstructions().get(1).getText();
        assertThat(sent).contains("KNOWN TOPICS: Hydratation, Pharmacologie").contains("12 à 20 cycles")
            .doesNotContain("Réponse : b");
    }

    @Test
    void anInvalidReplyIsRetriedOnce() throws Exception {
        String invalid = "{\"questions\": [{\"sourceNo\": 1, \"context\": null, \"stem\": \"Q ?\", \"options\": [\"seule\"], \"topic\": null}]}";
        when(chat.call(any(Prompt.class))).thenReturn(reply(invalid, "STOP"),
            reply(TestPdfs.text("qcm-invente-reply.json"), "STOP"));
        assertThat(service.extract(qcm(), List.of()).questions()).hasSize(5);
        verify(chat, times(2)).call(any(Prompt.class));
    }

    @Test
    void twoInvalidRepliesFailWithTheReason() throws Exception {
        when(chat.call(any(Prompt.class))).thenReturn(reply("not json", "STOP"),
            reply("{\"questions\": [{\"sourceNo\": 1, \"context\": null, \"stem\": \"Q ?\", \"options\": [\"seule\"], \"topic\": null}]}", "STOP"));
        QcmExtractionService.Outcome outcome = service.extract(qcm(), List.of());
        // the reason, and why the code couldn't read it without the model
        assertThat(outcome.error()).startsWith("Les questions n'ont pas pu être lues correctement : "
            + "La question 1 a 1 option (il en faut de 2 à 6). (Format standard non reconnu : ");
    }

    @Test
    void aTruncatedReplyMeansTheTestIsTooLong() throws Exception {
        when(chat.call(any(Prompt.class))).thenReturn(reply("{\"questions\": [", "LENGTH"));
        assertThat(service.extract(qcm(), List.of()).error()).startsWith(QcmExtractionService.TOO_LONG);
    }

    @Test
    void aScanOrABrokenFileFailsBeforeTheModel() throws Exception {
        assertThat(service.extract(TestPdfs.blank(2), List.of()).error()).isEqualTo(QcmText.SCANNED);
        assertThat(service.extract("%PDF-1.4 broken".getBytes(), List.of()).error()).isEqualTo(QcmExtractionService.UNREADABLE);
        verify(chat, times(0)).call(any(Prompt.class));
    }

    @Test
    void aFileInTheStandardFormatNeverReachesTheModel() throws Exception {
        byte[] pdf = TestPdfs.pdf(List.of("Concours blanc", "Thème : Hydratation",
            "1- Parmi les signes suivants, lesquels évoquent une déshydratation ?",
            "a) Soif intense", "b) Pli cutané persistant", "c) Polyurie claire",
            "2- La fréquence respiratoire normale de l'adulte est de :", "a) 6 à 8 par minute", "b) 12 à 20 par minute",
            "RÉPONSES", "1 : a, b", "2 : b"));

        QcmExtractionService.Outcome outcome = service.extract(pdf, List.of());

        assertThat(outcome.error()).isNull();
        assertThat(outcome.reader()).isEqualTo(QcmExtractionService.Reader.FORMAT);
        assertThat(outcome.questions()).extracting(Extracted::stem).containsExactly(
            "Parmi les signes suivants, lesquels évoquent une déshydratation ?", "La fréquence respiratoire normale de l'adulte est de :");
        assertThat(outcome.questions().get(0).topic()).isEqualTo("Hydratation");
        assertThat(outcome.keySource()).isEqualTo(QcmExtractionService.KeySource.ANSWERS_SECTION);
        assertThat(outcome.key()).containsExactly(new KeyDraft(1, "AB", false), new KeyDraft(2, "B", false));
        assertThat(outcome.warnings()).isEmpty();
        verifyNoInteractions(chat);
    }

    @Test
    void outOfFormatTheModelReadsTheQuestionsButNeverTheRéponses() throws Exception {
        when(chat.call(any(Prompt.class))).thenReturn(reply(TestPdfs.text("qcm-invente-reply.json"), "STOP"));
        List<String> lines = new java.util.ArrayList<>(TestPdfs.fixture("qcm-invente.txt"));
        lines.addAll(List.of("RÉPONSES", "1 : a, b, d", "2 : b", "3 : a, b, d", "4 : a", "5 : annulée"));

        QcmExtractionService.Outcome outcome = service.extract(TestPdfs.pdf(lines), List.of());

        assertThat(outcome.reader()).isEqualTo(QcmExtractionService.Reader.AI);
        assertThat(outcome.questions()).hasSize(5);
        assertThat(outcome.warnings().get(0)).startsWith("Ce PDF ne suit pas le format standard (")
            .endsWith("ses questions ont été lues par l'IA. Vérifiez-les avec soin.");
        assertThat(outcome.key()).containsExactly(new KeyDraft(1, "ABD", false), new KeyDraft(2, "B", false),
            new KeyDraft(3, "ABD", false), new KeyDraft(4, "A", false), new KeyDraft(5, "", true));
        assertThat(outcome.keyWarnings()).isEmpty();

        ArgumentCaptor<Prompt> prompt = ArgumentCaptor.forClass(Prompt.class);
        verify(chat).call(prompt.capture());
        assertThat(prompt.getValue().getInstructions().get(1).getText())
            .contains("Sécheresse des muqueuses").doesNotContain("RÉPONSES").doesNotContain("1 : a, b, d");
    }

    @Test
    void withoutRéponsesHighlightsFillTheKey() throws Exception {
        when(chat.call(any(Prompt.class))).thenReturn(reply(TestPdfs.text("qcm-invente-reply.json"), "STOP"));
        List<String> lines = TestPdfs.fixture("qcm-invente.txt");
        int soif = lines.indexOf("A) Soif intense");
        QcmExtractionService.Outcome outcome = service.extract(TestPdfs.pdf(lines, Set.of(soif), Set.of()), List.of());
        assertThat(outcome.keySource()).isEqualTo(QcmExtractionService.KeySource.HIGHLIGHTS);
        assertThat(outcome.key()).contains(new KeyDraft(1, "A", false));
        assertThat(outcome.keyWarnings().get(0)).isEqualTo(QcmExtractionService.FROM_HIGHLIGHTS);
    }
}
