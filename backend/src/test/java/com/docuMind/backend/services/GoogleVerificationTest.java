package com.docuMind.backend.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyDouble;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.document.Document;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.google.genai.common.GoogleGenAiThinkingLevel;
import org.springframework.ai.model.ModelOptionsUtils;

import com.docuMind.backend.rag.DriveVectorStore;
import com.docuMind.backend.repository.AnswerKeyRepository;
import com.docuMind.backend.repository.ExamQuestionRepository;
import com.docuMind.backend.repository.ExamRepository;
import com.docuMind.backend.repository.FileContentRepository;
import com.docuMind.backend.services.QcmExtractionService.KeySource;
import com.docuMind.backend.services.QcmExtractionService.Outcome;
import com.docuMind.backend.services.QcmText.Extracted;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.google.genai.types.Schema;

// "Vérifier avec Google" (DESIGN D-73), with Gemini mocked behind its ChatClient and invented questions:
// the same photos give the same outcome as "Terminer et lire le sujet", read and answered by Gemini, the
// Drive excerpts in the answer prompt; OpenAI is never called. Without indexed documents a warning says so.
class GoogleVerificationTest {

    final ChatModel openAi = mock(ChatModel.class);
    final ChatModel gemini = mock(ChatModel.class);
    final DriveVectorStore store = mock(DriveVectorStore.class);
    final ObjectMapper json = new ObjectMapper();
    final GeminiAnswerService answers = new GeminiAnswerService(ChatClient.create(gemini), store, json);
    final QcmExtractionService service = new QcmExtractionService(mock(ExamRepository.class),
        mock(ExamQuestionRepository.class), mock(AnswerKeyRepository.class), mock(FileContentRepository.class),
        new AnswerPdfKeyReader(), openAi, json, null, null, null, null,
        new QcmImageReader(openAi, json, "gpt-4o"), new AiAnswerService(openAi, json, "gpt-4o"),
        new GeminiPhotoReader(ChatClient.create(gemini), json), answers);

    static final List<QcmImageReader.Image> PHOTOS = QcmImageExtractionTest.PHOTOS;

    // Gemini's reading: a field that would be null is left out (GeminiPhotoReader.SCHEMA)
    static final String READ = """
        {"questions": [
          {"sourceNo": 1, "stem": "La fréquence respiratoire normale de l'adulte est :",
           "options": ["8 à 10 cycles par minute", "12 à 20 cycles par minute", "25 à 30 cycles par minute"],
           "topic": "Soins respiratoires"},
          {"sourceNo": 2, "stem": "Les signes d'une déshydratation sont :",
           "options": ["une soif intense", "une peau sèche", "une polyurie (bonne réponse)", "un pli cutané persistant"],
           "topic": "Hydratation", "unreadable": "fin de l'option D coupée"},
          {"stem": "L'unité de l'insuline est :", "options": ["le milligramme", "l'unité internationale"]}]}""";

    static final String ANSWERS = """
        {"answers": [
          {"no": 1, "letters": ["B"], "explanation": "Normale : 12 à 20 cycles par minute. (source : Respiration.pdf)"},
          {"no": 2, "letters": ["D", "a", "B"], "explanation": "Soif, peau sèche, pli cutané."},
          {"no": 3, "letters": ["C"], "explanation": "Lettre hors des options."}]}""";

    static Document excerpt(String id, String file, String text, double score) {
        return Document.builder().id(id).text(text).metadata(Map.of(DriveVectorStore.FILE_NAME, file)).score(score).build();
    }

    @Test
    void geminiReadsThePhotosThenAnswersFromTheDriveDocuments() {
        when(store.isEmpty()).thenReturn(false);
        when(store.search(anyList(), anyInt(), anyDouble())).thenReturn(List.of(
            List.of(excerpt("c1", "Respiration.pdf", "Chez l'adulte, 12 à 20 cycles par minute.", 0.81)),
            List.of(), List.of()));
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"),
            QcmExtractionServiceTest.reply(ANSWERS, "STOP"));

        Outcome outcome = service.extractImagesWithGoogle(PHOTOS, List.of("Hydratation"));

        // the same outcome as the OpenAI path, told as Gemini's
        assertThat(outcome.error()).isNull();
        assertThat(outcome.questions()).hasSize(3);
        assertThat(outcome.questions().get(1).options().get(2)).isEqualTo("une polyurie");   // the mark is stripped
        assertThat(outcome.questions().get(2).sourceNo()).isNull();
        assertThat(outcome.questions().get(2).topic()).isNull();
        assertThat(outcome.warnings()).startsWith(QcmExtractionService.READ_BY_GOOGLE)
            .contains("Question 2 : difficile à lire sur la photo (fin de l'option D coupée).");
        assertThat(outcome.keySource()).isEqualTo(KeySource.AI);
        assertThat(outcome.key()).extracting(QcmFormat.KeyDraft::questionNo, QcmFormat.KeyDraft::letters)
            .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple(1, "B"), org.assertj.core.groups.Tuple.tuple(2, "ABD"));
        assertThat(outcome.suggestions().get(1).explanation()).endsWith("(source : Respiration.pdf)");
        assertThat(outcome.keyWarnings()).startsWith(QcmExtractionService.FROM_GOOGLE)
            .contains("Question 3 : pas de réponse proposée par l'IA, cochez-la à la main.")
            .doesNotContain(QcmExtractionService.NO_DRIVE_DOCUMENTS);
        verifyNoInteractions(openAi);

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(gemini, times(2)).call(prompts.capture());
        // 1. the photos, as bytes, in one multimodal call, with Gemini's form of the schema
        Prompt reading = prompts.getAllValues().get(0);
        assertThat(reading.getOptions()).isInstanceOfSatisfying(GoogleGenAiChatOptions.class, o -> {
            assertThat(o.getResponseSchema()).isEqualTo(GeminiPhotoReader.SCHEMA);
            assertThat(o.getResponseMimeType()).isEqualTo("application/json");
            assertThat(o.getMaxOutputTokens()).isEqualTo(32000);
            assertThat(o.getThinkingLevel()).isEqualTo(GoogleGenAiThinkingLevel.LOW);
            assertThat(o.getTemperature()).isNull();   // Gemini 3's default: below 1.0 it can loop
        });
        assertThat(reading.getSystemMessage().getText()).startsWith(QcmImageReader.SYSTEM).endsWith(GeminiPhotoReader.LEAVE_OUT);
        UserMessage photos = reading.getUserMessage();
        assertThat(photos.getText()).contains("KNOWN TOPICS: Hydratation", "The 2 photos");
        assertThat(photos.getMedia()).hasSize(2).allSatisfy(m -> {
            assertThat(m.getData()).isInstanceOf(byte[].class);   // what Gemini's chat model sends inline
            assertThat(m.getMimeType().toString()).isEqualTo("image/jpeg");
        });
        // 2. the questions, then the excerpts with their file, and the instruction to cite it
        Prompt answering = prompts.getAllValues().get(1);
        assertThat(answering.getSystemMessage().getText()).contains(AiAnswerService.SYSTEM, "(source : <file name>)");
        assertThat(answering.getUserMessage().getText()).contains("Question 2", "D) un pli cutané persistant", "REFERENCE DOCUMENTS",
            "[Respiration.pdf]\nChez l'adulte, 12 à 20 cycles par minute.").doesNotContain("bonne réponse");
        assertThat(answering.getOptions()).isInstanceOfSatisfying(GoogleGenAiChatOptions.class,
            o -> assertThat(o.getResponseSchema()).isEqualTo(AiAnswerService.SCHEMA));
    }

    @Test
    void withNoDocumentIndexedGeminiAnswersAloneAndTheTrainerIsTold() {
        when(store.isEmpty()).thenReturn(true);
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"),
            QcmExtractionServiceTest.reply(ANSWERS, "STOP"));

        Outcome outcome = service.extractImagesWithGoogle(PHOTOS, List.of());

        assertThat(outcome.keyWarnings()).startsWith(QcmExtractionService.NO_DRIVE_DOCUMENTS, QcmExtractionService.FROM_GOOGLE);
        verify(store, never()).search(anyList(), anyInt(), anyDouble());
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(gemini, times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues().get(1).getSystemMessage().getText()).isEqualTo(AiAnswerService.SYSTEM);
        assertThat(prompts.getAllValues().get(1).getUserMessage().getText()).doesNotContain("REFERENCE DOCUMENTS");
    }

    @Test
    void aFailedSearchStillGetsTheAnswers() {
        when(store.isEmpty()).thenReturn(false);
        when(store.search(anyList(), anyInt(), anyDouble())).thenThrow(new RuntimeException("429 quota exceeded"));
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"),
            QcmExtractionServiceTest.reply(ANSWERS, "STOP"));

        Outcome outcome = service.extractImagesWithGoogle(PHOTOS, List.of());

        assertThat(outcome.keySource()).isEqualTo(KeySource.AI);
        assertThat(outcome.key()).hasSize(2);
    }

    @Test
    void aTestTooLongForOneReadingIsToldAsWithOpenAi() {
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply("{\"questions\": [", "MAX_TOKENS"));
        assertThat(service.extractImagesWithGoogle(PHOTOS, List.of()).error()).isEqualTo(QcmExtractionService.TOO_LONG_IMAGES);
        verify(gemini, times(1)).call(any(Prompt.class));
    }

    @Test
    void anUnreadableReplyIsRetriedOnceThenFails() {
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply("pas du JSON", "STOP"));
        assertThat(service.extractImagesWithGoogle(PHOTOS, List.of()).error())
            .startsWith("Les questions n'ont pas pu être lues sur les photos").contains("Réponse illisible de Gemini.");
        verify(gemini, times(2)).call(any(Prompt.class));
    }

    @Test
    void withoutGeminiWiredTheServerSaysSo() {
        QcmExtractionService openAiOnly = new QcmExtractionService(mock(ExamRepository.class), mock(ExamQuestionRepository.class),
            mock(AnswerKeyRepository.class), mock(FileContentRepository.class), new AnswerPdfKeyReader(), openAi, json, null, null,
            null, null, new QcmImageReader(openAi, json, "gpt-4o"), new AiAnswerService(openAi, json, "gpt-4o"));
        assertThat(openAiOnly.extractImagesWithGoogle(PHOTOS, List.of()).error()).isEqualTo(QcmExtractionService.NO_GOOGLE);
        verifyNoInteractions(openAi);
    }

    @Test
    void manyQuestionsAreAnsweredInBatchesEachWithItsOwnExcerpts() {
        int next = GeminiAnswerService.BATCH + 1;   // the second batch's first question
        when(store.isEmpty()).thenReturn(false);
        when(store.search(anyList(), anyInt(), anyDouble())).thenAnswer(i -> ((List<?>) i.getArgument(0)).stream()
            .map(q -> List.<Document>of()).toList());
        List<Extracted> questions = new ArrayList<>();
        for (int i = 1; i <= GeminiAnswerService.BATCH + 5; i++)
            questions.add(new Extracted(i, null, "Question inventée " + i + " ?", List.of("oui", "non"), null));
        // the batches are asked at the same time: each reply goes by the questions its prompt holds
        when(gemini.call(any(Prompt.class))).thenAnswer(i -> secondBatch(i.getArgument(0))
            ? QcmExtractionServiceTest.reply("{\"answers\": [{\"no\": " + next + ", \"letters\": [\"b\"], \"explanation\": \"\"}]}", "STOP")
            : QcmExtractionServiceTest.reply("{\"answers\": [{\"no\": 1, \"letters\": [\"A\"], \"explanation\": \"x\"},"
                + " {\"no\": " + next + ", \"letters\": [\"A\"], \"explanation\": \"hors du lot\"}]}", "STOP"));

        Map<Integer, AiAnswerService.Suggestion> out = answers.suggest(questions);

        assertThat(out).containsOnlyKeys(1, next);   // the first batch's answer to the second's question is not taken
        assertThat(out.get(next)).isEqualTo(new AiAnswerService.Suggestion("B", null));
        ArgumentCaptor<List<String>> queries = ArgumentCaptor.captor();
        verify(store, times(2)).search(queries.capture(), anyInt(), anyDouble());
        assertThat(queries.getAllValues()).extracting(List::size).containsExactlyInAnyOrder(GeminiAnswerService.BATCH, 5);
        assertThat(queries.getAllValues()).extracting(q -> q.get(0))
            .containsExactlyInAnyOrder("Question inventée 1 ?\noui\nnon", "Question inventée " + next + " ?\noui\nnon");
    }

    static boolean secondBatch(Prompt p) {
        return p.getUserMessage().getText().startsWith("Question " + (GeminiAnswerService.BATCH + 1) + "\n");
    }

    @Test
    void theBatchesAreAskedAtTheSameTime() throws Exception {
        when(store.isEmpty()).thenReturn(true);
        List<Extracted> questions = new ArrayList<>();
        for (int i = 1; i <= 3 * GeminiAnswerService.BATCH; i++)
            questions.add(new Extracted(i, null, "Question inventée " + i + " ?", List.of("oui", "non"), null));
        CountDownLatch allAsked = new CountDownLatch(3);
        when(gemini.call(any(Prompt.class))).thenAnswer(i -> {
            allAsked.countDown();   // a batch answers only once the three are being asked
            if (!allAsked.await(10, TimeUnit.SECONDS))
                throw new IllegalStateException("the batches were asked one after another");
            String first = ((Prompt) i.getArgument(0)).getUserMessage().getText().lines().findFirst().orElseThrow();
            int no = Integer.parseInt(first.substring("Question ".length()));
            return QcmExtractionServiceTest.reply("{\"answers\": [{\"no\": " + no + ", \"letters\": [\"A\"], \"explanation\": \"x\"}]}", "STOP");
        });

        assertThat(answers.suggest(questions)).containsOnlyKeys(1, 1 + GeminiAnswerService.BATCH, 1 + 2 * GeminiAnswerService.BATCH);
    }

    @Test
    void aFailedBatchLeavesOnlyItsOwnQuestionsWithoutAnswers() {
        when(store.isEmpty()).thenReturn(true);
        List<Extracted> questions = new ArrayList<>();
        for (int i = 1; i <= 2 * GeminiAnswerService.BATCH; i++)
            questions.add(new Extracted(i, null, "Question inventée " + i + " ?", List.of("oui", "non"), null));
        when(gemini.call(any(Prompt.class))).thenAnswer(i -> {
            if (secondBatch(i.getArgument(0)))
                throw new RuntimeException("503 UNAVAILABLE");
            return QcmExtractionServiceTest.reply("{\"answers\": [{\"no\": 2, \"letters\": [\"B\"], \"explanation\": \"x\"}]}", "STOP");
        });

        assertThat(answers.suggest(questions)).containsOnlyKeys(2);
    }

    @Test
    void whenEveryBatchFailsTheKeyIsTickedByHand() {
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"))
            .thenThrow(new RuntimeException("503 UNAVAILABLE"));

        Outcome o = service.extractImagesWithGoogle(PHOTOS, List.of());

        assertThat(o.error()).isNull();
        assertThat(o.questions()).hasSize(3);
        assertThat(o.key()).isEmpty();
        assertThat(o.keyWarnings()).contains(QcmExtractionService.NO_AI_ANSWERS);
    }

    @Test
    void geminiNeonReadsAndAnswersWithItsOwnModelTheRestUnchanged() {
        when(store.isEmpty()).thenReturn(false);
        when(store.search(anyList(), anyInt(), anyDouble())).thenAnswer(i -> ((List<?>) i.getArgument(0)).stream()
            .map(q -> List.<Document>of()).toList());
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"),
            QcmExtractionServiceTest.reply(ANSWERS, "STOP"));

        Outcome o = service.extractImagesWithNeon(PHOTOS, List.of("Hydratation"));

        assertThat(o.error()).isNull();
        assertThat(o.questions()).hasSize(3);
        assertThat(o.keySource()).isEqualTo(KeySource.AI);
        assertThat(o.warnings()).first().isEqualTo(QcmExtractionService.READ_BY_NEON);
        assertThat(o.keyWarnings()).first().isEqualTo(QcmExtractionService.FROM_NEON);
        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(gemini, times(2)).call(prompts.capture());
        // both the reading and the answers go to gemini-4-neon; the photos and the schemas as for Google
        assertThat(prompts.getAllValues()).extracting(p -> ((GoogleGenAiChatOptions) p.getOptions()).getModel())
            .containsExactly("gemini-4-neon", "gemini-4-neon");
        assertThat(((GoogleGenAiChatOptions) prompts.getAllValues().get(0).getOptions()).getResponseSchema())
            .isEqualTo(GeminiPhotoReader.SCHEMA);
        assertThat(prompts.getAllValues().get(0).getUserMessage().getMedia()).hasSize(2);
        verifyNoInteractions(openAi);
    }

    @Test
    void verifyingWithGoogleLeavesTheModelsToTheirSettings() {
        when(store.isEmpty()).thenReturn(true);
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(READ, "STOP"),
            QcmExtractionServiceTest.reply(ANSWERS, "STOP"));

        service.extractImagesWithGoogle(PHOTOS, List.of());

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(gemini, times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).extracting(p -> ((GoogleGenAiChatOptions) p.getOptions()).getModel())
            .containsExactly(null, null);   // GEMINI_CHAT_MODEL reads, GEMINI_ANSWER_MODEL (here none) answers
    }

    @Test
    void everyQuestionGetsItsBestExcerptFirstAndAPassageComesOnce() {
        when(store.isEmpty()).thenReturn(false);
        List<Document> many = new ArrayList<>();
        for (int i = 0; i < 3; i++)
            many.add(excerpt("m" + i, "Cours.pdf", "extrait " + i, 0.99 - i / 100.0));
        List<List<Document>> found = new ArrayList<>(List.of(
            List.of(excerpt("c1", "A.pdf", "un", 0.60), excerpt("c2", "B.pdf", "deux", 0.95)),
            List.of(excerpt("c1", "A.pdf", "un", 0.90)),
            many,
            List.of(excerpt("k1", "Guide.pdf", "le  même\npassage", 0.70)),
            List.of(excerpt("k2", "Guide (1).pdf", "le même passage", 0.70))));   // a copy of Guide.pdf
        for (int q = 0; q < 20; q++)
            found.add(List.of(excerpt("q" + q, "Autre.pdf", "pour la question " + q, 0.60)));
        when(store.search(anyList(), anyInt(), anyDouble())).thenReturn(found);

        List<Document> kept = answers.excerpts(List.of("une liste de questions"));

        assertThat(kept).hasSize(GeminiAnswerService.PER_CALL);
        // every question's best one first (c2 for the first, c1 for the second, m0, the guide once), the
        // weaker matches of the first questions only when there is room left
        assertThat(kept).extracting(Document::getId).startsWith("c2", "c1", "m0", "k1", "q0").doesNotContain("k2", "m1", "m2");
        assertThat(kept).extracting(Document::getId).doesNotHaveDuplicates();
    }

    @Test
    void theAnswersComeFromTheirOwnModelWhenOneIsSet() {
        when(store.isEmpty()).thenReturn(true);
        when(gemini.call(any(Prompt.class))).thenReturn(QcmExtractionServiceTest.reply(ANSWERS, "STOP"));
        GeminiAnswerService carbon = new GeminiAnswerService(ChatClient.create(gemini), store, json, " gemini-4-carbon ");

        carbon.suggest(List.of(new Extracted(1, null, "Question ?", List.of("oui", "non"), null)));
        answers.suggest(List.of(new Extracted(1, null, "Question ?", List.of("oui", "non"), null)));

        ArgumentCaptor<Prompt> prompts = ArgumentCaptor.forClass(Prompt.class);
        verify(gemini, times(2)).call(prompts.capture());
        assertThat(prompts.getAllValues()).extracting(p -> ((GoogleGenAiChatOptions) p.getOptions()).getModel())
            .containsExactly("gemini-4-carbon", null);   // none set: the client's own (the reading model)
    }

    // Spring AI hands responseSchema to Gemini as the SDK's Schema: Gemini's schemas must convert to it
    // (QcmImageReader's, with its "type": [..., "null"], doesn't: hence GeminiPhotoReader.SCHEMA)
    @Test
    void theSchemasGeminiGetsAreOnesItsSdkAccepts() throws Exception {
        Schema photos = ModelOptionsUtils.OBJECT_MAPPER.readValue(GeminiPhotoReader.SCHEMA, Schema.class);
        assertThat(photos.properties().orElseThrow().get("questions").items().orElseThrow().required().orElseThrow())
            .containsExactly("stem", "options");
        assertThat(ModelOptionsUtils.OBJECT_MAPPER.readValue(AiAnswerService.SCHEMA, Schema.class).required().orElseThrow())
            .containsExactly("answers");
        assertThatThrownBy(() -> ModelOptionsUtils.OBJECT_MAPPER.readValue(QcmImageReader.SCHEMA, Schema.class))
            .hasMessageContaining("Type");
    }
}
