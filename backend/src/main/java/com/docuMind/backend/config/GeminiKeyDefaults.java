package com.docuMind.backend.config;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;
import org.springframework.util.StringUtils;

// Gemini is optional (docs/DESIGN.md D-73), but its auto-configurations stop the app at startup when its
// key is blank. ${GEMINI_API_KEY:not-set} only covers a missing variable: a blank line in .env
// (GEMINI_API_KEY=) sets it to "". A blank key becomes "not-set" here, before the beans are made, so the
// app starts and "Vérifier avec Google" answers that Gemini isn't set up (GoogleAiConfig.keySet).
// Registered in META-INF/spring.factories; runs after application.properties is loaded.
public class GeminiKeyDefaults implements EnvironmentPostProcessor {

    static final List<String> KEYS = List.of("spring.ai.google.genai.api-key", "spring.ai.google.genai.embedding.api-key");

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> blank = new HashMap<>();
        for (String key : KEYS)
            if (!StringUtils.hasText(environment.getProperty(key)))
                blank.put(key, GoogleAiConfig.KEY_NOT_SET);
        if (!blank.isEmpty())
            environment.getPropertySources().addFirst(new MapPropertySource("geminiKeyNotSet", blank));
    }
}
