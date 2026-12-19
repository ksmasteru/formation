package com.docuMind.backend.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;

// The db tests replace "the" ChatModel with @MockitoBean ChatModel chatModel. With two providers there are
// three ChatModel beans (D-73): the override must still land on the one the services get, the primary
// named chatModel, or a test would call OpenAI for real.
@SpringJUnitConfig(ChatModelMockOverrideTest.Beans.class)
class ChatModelMockOverrideTest {

    // the app's layout: each provider's model, and GoogleAiConfig's primary
    @Configuration
    static class Beans {
        @Bean OpenAiChatModel openAiChatModel() { return mock(OpenAiChatModel.class); }
        @Bean GoogleGenAiChatModel googleGenAiChatModel() { return mock(GoogleGenAiChatModel.class); }
        @Bean @Primary ChatModel chatModel(OpenAiChatModel openAi) { return openAi; }
        @Bean Service service(ChatModel chatModel) { return new Service(chatModel); }
    }

    record Service(ChatModel chatModel) {}

    @MockitoBean ChatModel chatModel;
    @Autowired Service service;

    @Test
    void theServicesGetTheMock() {
        assertThat(service.chatModel()).isSameAs(chatModel);
    }
}
