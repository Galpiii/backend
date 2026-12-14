package com.github.galpiii.galpi.domain.featurematch.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

@Configuration
public class FeatureMatchWorkerConfig {

    @Bean("featureMatchExecutor")
    public ThreadPoolTaskExecutor featureMatchExecutor(FeatureMatchProperties properties) {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.maxConcurrency());
        executor.setMaxPoolSize(properties.maxConcurrency());
        executor.setQueueCapacity(properties.maxConcurrency());
        executor.setThreadNamePrefix("feature-match-");
        executor.setWaitForTasksToCompleteOnShutdown(false);
        return executor;
    }
}
