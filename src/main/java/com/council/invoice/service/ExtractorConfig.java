package com.council.invoice.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

/** Selects Claude, local Ollama, or the bundled demo extractor. */
@Configuration
public class ExtractorConfig {
    private static final Logger log = LoggerFactory.getLogger(ExtractorConfig.class);

    @Bean
    Extractor extractor(RestClient.Builder builder, ObjectMapper mapper,
                        @Value("${anthropic.api-key:}") String apiKey,
                        @Value("${anthropic.model:claude-sonnet-5-5}") String model,
                        @Value("${ai.provider:demo}") String provider,
                        @Value("${ollama.base-url:http://localhost:11434}") String ollamaBaseUrl,
                        @Value("${ollama.model:gemma3:4b}") String ollamaModel) {
        Extractor e;
        if (apiKey != null && !apiKey.isBlank()) {
            e = new ClaudeExtractor(builder, mapper, apiKey, model);
        } else if ("ollama".equalsIgnoreCase(provider)) {
            e = new OllamaExtractor(builder, mapper, ollamaBaseUrl, ollamaModel);
        } else if ("demo".equalsIgnoreCase(provider)) {
            e = new DemoExtractor(mapper);
        } else {
            throw new IllegalArgumentException("Unsupported AI_PROVIDER '" + provider
                    + "'. Choose 'demo' or 'ollama', or configure ANTHROPIC_API_KEY.");
        }
        log.info("Invoice extractor: {}", e.name());
        return e;
    }
}
