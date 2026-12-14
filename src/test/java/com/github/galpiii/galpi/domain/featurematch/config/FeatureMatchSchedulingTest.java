package com.github.galpiii.galpi.domain.featurematch.config;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.time.Duration;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 기능대조 설정이 애플리케이션 전체의 {@code @Scheduled} 스레드 구성을 바꾸지 않는지 검증한다.
 *
 * <p>스케줄러로 오인될 수 있는 빈(ScheduledExecutorService, TaskScheduler)을 등록하면 Spring Boot가
 * 기본 스케줄러를 만들지 않고, 모든 {@code @Scheduled} 작업이 그 빈의 스레드를 나눠 쓴다.
 * 그러면 오래 걸리는 작업 하나가 다른 작업을 모두 멈춘다.
 */
class FeatureMatchSchedulingTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TaskSchedulingAutoConfiguration.class))
            .withUserConfiguration(FeatureMatchWorkerConfig.class, SchedulingTestConfig.class)
            // application.yml의 spring.task.scheduling.pool.size와 같은 값. Boot 기본값은 1이다.
            .withPropertyValues("spring.task.scheduling.pool.size=4")
            .withBean(FeatureMatchProperties.class, () -> new FeatureMatchProperties(
                    true, Duration.ofSeconds(5), Duration.ofMinutes(10), Duration.ofSeconds(5), 3, 4, 120000));

    @Test
    @DisplayName("오래 걸리는 스케줄 작업이 도는 동안에도 다른 스케줄 작업은 제 주기대로 실행된다")
    void longScheduledJobDoesNotBlockOtherScheduledJobs() {
        runner.run(context -> {
            Jobs jobs = context.getBean(Jobs.class);
            try {
                assertThat(jobs.slowStarted.await(5, TimeUnit.SECONDS)).isTrue();
                assertThat(jobs.fastRunsWhileSlowRunning.await(3, TimeUnit.SECONDS))
                        .as("긴 작업이 스레드를 잡고 있는 동안 짧은 작업이 실행되지 않았다")
                        .isTrue();
                assertThat(jobs.fastThreads).noneMatch(name -> name.startsWith("feature-match-heartbeat"));
            } finally {
                jobs.releaseSlow.countDown();
            }
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    static class SchedulingTestConfig {

        @Bean
        Jobs jobs() {
            return new Jobs();
        }
    }

    static class Jobs {

        final CountDownLatch slowStarted = new CountDownLatch(1);
        final CountDownLatch releaseSlow = new CountDownLatch(1);
        final CountDownLatch fastRunsWhileSlowRunning = new CountDownLatch(3);
        final Set<String> fastThreads = ConcurrentHashMap.newKeySet();

        /** 수십 분 걸리는 수집 작업의 대역. 테스트가 풀어 줄 때까지 스레드를 잡고 있는다. */
        @Scheduled(fixedDelay = 60_000)
        void slow() throws InterruptedException {
            slowStarted.countDown();
            releaseSlow.await(10, TimeUnit.SECONDS);
        }

        /** 기능대조 폴링, 정리 배치 같은 짧은 작업의 대역. */
        @Scheduled(fixedDelay = 100)
        void fast() {
            if (slowStarted.getCount() == 0 && releaseSlow.getCount() > 0) {
                fastThreads.add(Thread.currentThread().getName());
                fastRunsWhileSlowRunning.countDown();
            }
        }
    }
}
