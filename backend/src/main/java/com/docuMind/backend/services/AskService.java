package com.docuMind.backend.services;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import com.docuMind.backend.exception.NoAiResultException;
import com.docuMind.backend.exception.NoChunksException;
import com.docuMind.backend.metrics.RagMetrics;
import com.docuMind.backend.model.AiResponse;
import com.docuMind.backend.model.AiResponse.chatAnswer;
import com.docuMind.backend.model.AskInteraction;
import com.docuMind.backend.model.AskRequest;
import com.docuMind.backend.model.RetrievedSource;
import com.docuMind.backend.model.enums.AskOutcome;
import com.docuMind.backend.repository.AskInteractionRepository;
import com.docuMind.backend.repository.ChunkRepository;
import com.docuMind.backend.repository.ChunkRepository.ChunkMatch;
import com.docuMind.backend.security.CurrentUser;

import io.micrometer.core.instrument.Timer;

// The Q&A over the course documents (RAG). The question is embedded, the closest chunks are found
// with pgvector, and the chat model answers from those excerpts only. Every question is kept as an
// AskInteraction: the question, the chunks given to the model (and which ones it used), the answer
// and its outcome.
@Service
public class AskService {

    // the model's whole reply when nothing in the excerpts bears on the question; the UI shows its own words
    public static final String NO_ANSWER = "null";
    // 12 rather than 5: a course runs to hundreds of 500-word chunks, and five of them is too thin
    // a slice to answer a broad question from
    static final int CHUNKS = 12;
    static final String PROMPT_VERSION = "2.0";

    static final String SYSTEM_PROMPT = """
        You are the study assistant of a training that prepares nursing students for their exams.
        You answer only from the excerpts below, which come from the training's course documents.
        Answer in the language of the question.

        READ THE QUESTION CHARITABLY
        Questions are typed on a phone, so they are often short, misspelled or ungrammatical.
        Answer their most plausible reading. Never refuse because of wording, spelling or grammar.

        USE THE EXCERPTS
        An answer is often spread across several excerpts rather than stated in one place:
        assemble it. If the excerpts discuss the subject without defining it in so many words,
        build the answer from what they do say. Tables arrive with their rows flattened onto a
        single line: read a value by its position against the column header.

        Never add facts from your own knowledge, and never invent specifics (doses, values,
        names, procedures) the excerpts do not contain. Quote figures exactly as written, with
        their units.

        WHEN THE EXCERPTS SUPPORT AN ANSWER, EVEN IN PART
        Answer clearly and briefly. If only part of the question is covered, answer that part
        and add one sentence naming what the documents do not cover. Partial coverage is an
        answer, never a refusal.
        End with exactly these two lines, and nothing after them:
        sources : filename1, filename2
        chunks : 0, 3, 5
        The first line names the files you used. The second lists the numbers of the excerpts
        you actually took facts from: the N in each "--- Chunk N ---" header. Leave out excerpts
        you read but did not use. Write plain numbers separated by commas.

        WHEN NOTHING IN THE EXCERPTS BEARS ON THE QUESTION
        Reply with exactly:
        null
        Four lowercase characters and nothing else: no apology, no explanation, no quotation
        marks, no full stop, no sources line, no chunks line.
        null is for questions about a different subject entirely. Uncertainty, a figure sitting
        in a table, or an answer assembled from several excerpts are never reasons to reply null.
        """;

    private final EmbeddingModel embeddingModel;
    private final ChatModel chatModel;
    private final ChunkRepository chunkRepository;
    private final RagMetrics ragMetrics;
    private final DocumentService documentService;
    private final AskInteractionRepository askInteractionRepository;
    private final CurrentUser currentUser;
    // Self-injected proxy: @Cacheable only takes effect when the call travels back through
    // Spring's AOP proxy. A direct in-class call to getAnswer(...) or questionEmbedding(...)
    // bypasses the proxy and silently skips the cache, so both are reached via `self`.
    // @Lazy breaks the circular dependency this self-reference creates during construction.
    @Autowired
    @Lazy
    private AskService self;

    public AskService(EmbeddingModel embeddingModel, ChatModel chatModel, ChunkRepository chunkRepository,
            RagMetrics ragMetrics, DocumentService documentService, AskInteractionRepository askInteractionRepository,
            CurrentUser currentUser)
    {
        this.embeddingModel = embeddingModel;
        this.chatModel = chatModel;
        this.chunkRepository = chunkRepository;
        this.ragMetrics = ragMetrics;
        this.documentService = documentService;
        this.askInteractionRepository = askInteractionRepository;
        this.currentUser = currentUser;
    }

    // Keyed by a hash of both prompts. No catch here on purpose: @Cacheable stores whatever this
    // method returns, so swallowing a transient failure would freeze the error text into the cache.
    // Throwing caches nothing; the finally block still records the latency of a failed call.
    @Cacheable(value = "ragResponses", key = "T(org.apache.commons.codec.digest.DigestUtils).sha256Hex(#userMessage) + T(org.apache.commons.codec.digest.DigestUtils).sha256Hex(#systemPrompt)")
    public String getAnswer(String userMessage, String systemPrompt)
    {
        Timer.Sample sample = ragMetrics.startTimer();
        try {
            ChatResponse chatResponse = chatModel.call(new Prompt(List.of(
                new SystemMessage(systemPrompt),
                new UserMessage(userMessage))));
            if (chatResponse == null || chatResponse.getResult() == null)
                throw new NoAiResultException("chat model returned no result");
            return chatResponse.getResult().getOutput().getText();
        }
        finally {
            ragMetrics.recordRetrieval(sample);
        }
    }

    // the question's embedding as a pgvector literal; cached: the same text always embeds the same
    @Cacheable(value = "embeddings", key = "T(org.apache.commons.codec.digest.DigestUtils).sha256Hex(#text)")
    public String questionEmbedding(String text)
    {
        Timer.Sample sample = ragMetrics.startTimer();
        float[] embedding = embeddingModel.embed(text);
        ragMetrics.recordEmbedding(sample);
        return Arrays.toString(embedding);
    }

    // The caller's formation's COURSE documents only (only those are ingested, docs/DESIGN.md §5.2).
    // request.fileId (optional) limits the search to one document.
    public AiResponse answerWithAiRag(AskRequest request)
    {
        ragMetrics.incrementAsk();
        String tenantId = currentUser.tenantId();
        AskInteraction interaction = new AskInteraction();
        interaction.setTenant(tenantId);
        interaction.setUserId(currentUser.userId());
        interaction.setQuestionRaw(request.question());
        interaction.setPromptVersion(PROMPT_VERSION);

        String embedding = self.questionEmbedding(request.question());
        List<ChunkMatch> chunks = (request.fileId() != null && !request.fileId().isBlank())
            ? chunkRepository.findSimilarChunksInDocumentWithDistance(tenantId, embedding, CHUNKS, request.fileId())
            : chunkRepository.findSimilarChunksWithDistance(tenantId, embedding, CHUNKS);

        if (chunks.isEmpty()) {
            // saved before throwing: a question with no documents to search is a gap worth seeing
            interaction.setAnswer("no chunks");
            interaction.setAskOutcome(AskOutcome.NO_CHUNKS);
            askInteractionRepository.save(interaction);
            throw new NoChunksException("La formation n'a pas encore de document consultable par l'assistant.");
        }

        Map<String, String> fileNames = documentService.getFileNames(
            chunks.stream().map(ChunkMatch::getFileId).collect(Collectors.toSet()));
        interaction.setSources(chunks.stream()
            .map(c -> new RetrievedSource(c.getId(), fileNames.getOrDefault(c.getFileId(), "unknown"), c.getDistance()))
            .collect(Collectors.toList()));

        String userPrompt = """
            Context:
            %s

            Question: %s
            """.formatted(IntStream.range(0, chunks.size())
                // numbered so the model has an index to cite in its "chunks :" line
                .mapToObj(i -> "--- Chunk " + i + " --- file : "
                    + fileNames.getOrDefault(chunks.get(i).getFileId(), "unknown") + "\n" + chunks.get(i).getChunkText())
                .collect(Collectors.joining("\n\n")), request.question());

        String answer = self.getAnswer(userPrompt, SYSTEM_PROMPT).trim();
        String shown;
        if (answer.equals(NO_ANSWER)) {
            shown = NO_ANSWER;
            interaction.setAskOutcome(AskOutcome.NO_ANSWER);
        }
        else {
            shown = withoutChunksLine(answer, interaction.getSources());
            interaction.setAskOutcome(AskOutcome.ANSWERED);
        }
        // what the student saw, without the chunks line
        interaction.setAnswer(shown);
        askInteractionRepository.save(interaction);

        return new AiResponse(List.of(new chatAnswer("-", shown)), interaction.getId(), 1);
    }

    // The model ends its answer with "chunks : 0, 3, 5", the excerpts it took facts from. That line
    // is cut from what the student sees, and marks those sources as used. A malformed line only
    // loses the citation, never the answer: empty items and non-numbers are skipped.
    static String withoutChunksLine(String answer, List<RetrievedSource> sources)
    {
        List<String> lines = List.of(answer.split("\n"));
        String last = lines.get(lines.size() - 1).trim();
        if (!last.toLowerCase().startsWith("chunks"))
            return answer;

        List<Integer> used = new ArrayList<>();
        for (String n : last.substring(last.indexOf(':') + 1).split("[,\\s]+")) {
            if (n.isBlank())
                continue;
            try {
                used.add(Integer.parseInt(n.trim()));
            }
            catch (NumberFormatException ex) {
                // not a number: ignored
            }
        }
        for (int i = 0; i < sources.size(); i++)
            sources.get(i).setUsedChunk(used.contains(i));
        return String.join("\n", lines.subList(0, lines.size() - 1)).trim();
    }
}
