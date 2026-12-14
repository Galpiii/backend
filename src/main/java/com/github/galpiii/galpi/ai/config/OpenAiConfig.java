package com.github.galpiii.galpi.ai.config;

import com.openai.client.OpenAIClient;
import com.openai.client.okhttp.OpenAIOkHttpClient;
import com.openai.models.Reasoning;
import com.openai.models.ReasoningEffort;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
@RequiredArgsConstructor
public class OpenAiConfig {

    /** gpt-5.4 계열은 reasoning effort 기본값이 none이라, 이전 gpt-5 계열 기본값(medium)과 같게 명시한다. */
    public static final Reasoning REASONING = Reasoning.builder().effort(ReasoningEffort.MEDIUM).build();

    private final OpenAiProperties properties;

    @Bean
    public OpenAIClient openAIClient() {
        return OpenAIOkHttpClient.builder()
                .apiKey(properties.apiKey())
                .maxRetries(0)
                .timeout(properties.timeout())
                .build();
    }
}
