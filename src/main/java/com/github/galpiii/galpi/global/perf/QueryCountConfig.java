package com.github.galpiii.galpi.global.perf;

import net.ttddyy.dsproxy.listener.QueryCountStrategy;
import net.ttddyy.dsproxy.listener.ThreadQueryCountHolder;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * DATASOURCE_PROXY_ENABLED=true일 때만 등록되므로 기본값에서는 동작에 영향이 없다.
 */
@Configuration
@ConditionalOnProperty(name = "decorator.datasource.enabled", havingValue = "true")
public class QueryCountConfig implements WebMvcConfigurer {

    // 스타터 기본값(SingleQueryCountHolder)은 모든 스레드의 쿼리를 앱 전체로 누적해 요청별로 나눌 수 없다.
    // 스레드별로 세도록 바꿔야 요청 하나의 쿼리 수가 나온다.
    @Bean
    public QueryCountStrategy queryCountStrategy() {
        return new ThreadQueryCountHolder();
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        // 측정 대상 경로는 부분별로 하나씩 추가한다.
        registry.addInterceptor(new QueryCountInterceptor())
                .addPathPatterns(
                        "/projects/*/feature-specs", "/feature-specs/*/status",
                        "/feature-specs/*/features", "/feature-specs/*/review-summary",
                        "/feature-specs/*/features/**");
    }
}
