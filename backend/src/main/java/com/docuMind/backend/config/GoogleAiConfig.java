package com.docuMind.backend.config;

import java.io.File;

import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.util.StringUtils;

import com.docuMind.backend.rag.BatchedEmbeddingModel;
import com.docuMind.backend.rag.DriveVectorStore;

// OpenAI and Gemini side by side (docs/DESIGN.md D-73). Both providers' chat and embedding models are
// created (no spring.ai.model.chat pinned), so a plain ChatModel or EmbeddingModel is ambiguous: the
// existing services (the Q&A, the readings, the photo answers, the course ingestion) keep getting OpenAI,
// marked primary here and named like their injection points. Gemini is reached only through the beans
// below: the "Vérifier avec Google" chat client and the Google Drive documents' vector store.
@Configuration
public class GoogleAiConfig {

    // the placeholder application.properties gives when GEMINI_API_KEY is not set, so the app still starts
    public static final String KEY_NOT_SET = "not-set";

    // whether a real Gemini key is configured (the Google button and the Drive sync say so otherwise)
    public static boolean keySet(String key) {
        return StringUtils.hasText(key) && !KEY_NOT_SET.equals(key.strip());
    }

    @Bean
    @Primary
    public ChatModel chatModel(OpenAiChatModel openAi) {
        return openAi;
    }

    @Bean
    @Primary
    public EmbeddingModel embeddingModel(OpenAiEmbeddingModel openAi) {
        return openAi;
    }

    // Gemini's own client (spring.ai.chat.client.enabled=false: no shared ChatClient.Builder)
    @Bean
    public ChatClient geminiChatClient(GoogleGenAiChatModel gemini) {
        return ChatClient.builder(gemini).build();
    }

    // the Drive documents' chunks with their Gemini embeddings, kept in a JSON file and loaded at startup
    // when it exists (DriveRagIngestionService fills it)
    @Bean
    public DriveVectorStore driveVectorStore(GoogleGenAiTextEmbeddingModel geminiEmbeddings,
                                             @Value("${app.rag.vector-store-path:./data/vectorstore.json}") String path) {
        return new DriveVectorStore(new BatchedEmbeddingModel(geminiEmbeddings), new File(path));
    }
}
