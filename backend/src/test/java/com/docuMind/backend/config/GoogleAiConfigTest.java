package com.docuMind.backend.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.text.GoogleGenAiTextEmbeddingModel;
import org.springframework.ai.model.google.genai.autoconfigure.chat.GoogleGenAiChatAutoConfiguration;
import org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiEmbeddingConnectionAutoConfiguration;
import org.springframework.ai.model.google.genai.autoconfigure.embedding.GoogleGenAiTextEmbeddingAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiChatAutoConfiguration;
import org.springframework.ai.model.openai.autoconfigure.OpenAiEmbeddingAutoConfiguration;
import org.springframework.ai.model.tool.autoconfigure.ToolCallingAutoConfiguration;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiEmbeddingModel;
import org.springframework.ai.retry.autoconfigure.SpringAiRetryAutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.web.client.RestClientAutoConfiguration;
import org.springframework.boot.autoconfigure.web.reactive.function.client.WebClientAutoConfiguration;
import org.springframework.boot.context.annotation.ImportCandidates;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.ClassUtils;

import com.docuMind.backend.rag.DriveVectorStore;

// OpenAI and Gemini side by side (D-73), with the real auto-configurations and application.properties'
// AI settings: the app starts without a Gemini key, the existing services still get OpenAI, and the
// Gemini client and the Drive store exist. No network call: nothing is asked of either model.
class GoogleAiConfigTest {

    // what an existing service asks for (AskService, QcmImageReader, IngestionService…)
    record ExistingService(ChatModel chatModel, EmbeddingModel embeddingModel) {}

    // the app's AI wiring: both providers' auto-configurations, GoogleAiConfig, and a bean like the existing services
    static ApplicationContextRunner app(Path dir, String... extra) throws IOException {
        List<String> settings = aiSettings();
        settings.add("OPENAI_API_KEY=sk-test");
        settings.add("app.rag.vector-store-path=" + dir.resolve("vectorstore.json"));
        settings.addAll(List.of(extra));
        return new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(JacksonAutoConfiguration.class, RestClientAutoConfiguration.class,
                WebClientAutoConfiguration.class))
            .withConfiguration(AutoConfigurations.of(springAi()))
            .withUserConfiguration(GoogleAiConfig.class)
            .withBean(ExistingService.class)
            .withPropertyValues(settings.toArray(String[]::new));
    }

    @Test
    void bothProvidersStartWithoutAGeminiKeyAndTheExistingServicesKeepOpenAi(@TempDir Path dir) throws IOException {
        app(dir)   // GEMINI_API_KEY is not set
            .run(context -> {
                assertThat(context).hasNotFailed();
                ExistingService service = context.getBean(ExistingService.class);
                assertThat(service.chatModel()).isInstanceOf(OpenAiChatModel.class);
                assertThat(service.embeddingModel()).isInstanceOf(OpenAiEmbeddingModel.class);
                assertThat(context).hasSingleBean(GoogleGenAiChatModel.class).hasSingleBean(GoogleGenAiTextEmbeddingModel.class)
                    .hasSingleBean(DriveVectorStore.class);
                assertThat(context.getBean("geminiChatClient")).isInstanceOf(ChatClient.class);
                assertThat(context.getBean(DriveVectorStore.class).isEmpty()).isTrue();
                assertThat(GoogleAiConfig.keySet(context.getEnvironment().getProperty("spring.ai.google.genai.api-key"))).isFalse();
            });
    }

    // GEMINI_API_KEY= in .env: the variable is there but blank, and ${GEMINI_API_KEY:not-set} gives ""
    @Test
    void aBlankKeyInDotEnvDoesNotStopTheApp(@TempDir Path dir) throws IOException {
        app(dir, "GEMINI_API_KEY=").run(context -> assertThat(context).hasFailed());   // what GeminiKeyDefaults is for
        app(dir, "GEMINI_API_KEY=")
            .withInitializer(context -> new GeminiKeyDefaults().postProcessEnvironment(context.getEnvironment(), null))
            .run(context -> {
                assertThat(context).hasNotFailed();
                assertThat(context.getEnvironment().getProperty("spring.ai.google.genai.api-key")).isEqualTo(GoogleAiConfig.KEY_NOT_SET);
                assertThat(context.getEnvironment().getProperty("spring.ai.google.genai.embedding.api-key")).isEqualTo(GoogleAiConfig.KEY_NOT_SET);
            });
        app(dir, "GEMINI_API_KEY=AIza-real")
            .withInitializer(context -> new GeminiKeyDefaults().postProcessEnvironment(context.getEnvironment(), null))
            .run(context -> assertThat(context.getEnvironment().getProperty("spring.ai.google.genai.api-key")).isEqualTo("AIza-real"));
    }

    // registered (META-INF/spring.factories) and run once application.properties is read: a real, empty app
    @Test
    void theBlankKeyGuardRunsAtStartup() {
        SpringApplication app = new SpringApplication(Empty.class);
        app.setWebApplicationType(WebApplicationType.NONE);
        try (ConfigurableApplicationContext context = app.run("--GEMINI_API_KEY=")) {
            assertThat(context.getEnvironment().getProperty("spring.ai.google.genai.api-key")).isEqualTo(GoogleAiConfig.KEY_NOT_SET);
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Empty {}

    @Test
    void aRealKeyIsTold() {
        assertThat(GoogleAiConfig.keySet("AIzaSy-real")).isTrue();
        assertThat(GoogleAiConfig.keySet(GoogleAiConfig.KEY_NOT_SET)).isFalse();
        assertThat(GoogleAiConfig.keySet("  ")).isFalse();
        assertThat(GoogleAiConfig.keySet(null)).isFalse();
    }

    // every Spring AI auto-configuration on the classpath, as Spring Boot finds them at startup (Spring AI
    // 1.1.8 is built for Boot 3.5: each must still load on 3.4.5)
    static Class<?>[] springAi() {
        List<Class<?>> out = new ArrayList<>();
        for (String name : ImportCandidates.load(AutoConfiguration.class, GoogleAiConfigTest.class.getClassLoader()))
            if (name.startsWith("org.springframework.ai."))
                out.add(ClassUtils.resolveClassName(name, GoogleAiConfigTest.class.getClassLoader()));
        assertThat(out).contains(OpenAiChatAutoConfiguration.class, OpenAiEmbeddingAutoConfiguration.class,
            GoogleGenAiChatAutoConfiguration.class, GoogleGenAiEmbeddingConnectionAutoConfiguration.class,
            GoogleGenAiTextEmbeddingAutoConfiguration.class, SpringAiRetryAutoConfiguration.class, ToolCallingAutoConfiguration.class);
        return out.toArray(Class<?>[]::new);
    }

    // the spring.ai.* and app.rag.* lines of the app's own application.properties
    static List<String> aiSettings() throws IOException {
        Properties p = new Properties();
        try (InputStream in = GoogleAiConfigTest.class.getResourceAsStream("/application.properties")) {
            p.load(in);
        }
        List<String> out = new ArrayList<>();
        p.stringPropertyNames().stream().filter(k -> k.startsWith("spring.ai.") || k.startsWith("app.rag."))
            .forEach(k -> out.add(k + "=" + p.getProperty(k)));
        return out;
    }
}
