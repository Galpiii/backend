package com.github.galpiii.galpi.global.perf;

import lombok.extern.slf4j.Slf4j;
import net.ttddyy.dsproxy.QueryCount;
import net.ttddyy.dsproxy.QueryCountHolder;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * {@link MeasureTime}이 붙은 메서드의 시간과 쿼리 수를 로그로 남긴다.
 * 요청 스레드 밖(@Async, 스케줄러)에서 도는 작업도 잴 수 있다.
 * DATASOURCE_PROXY_ENABLED=true일 때만 등록되므로 기본값에서는 동작에 영향이 없다.
 */
@Slf4j
@Aspect
@Component
@ConditionalOnProperty(name = "decorator.datasource.enabled", havingValue = "true")
public class MeasureTimeAspect {

    @Around("@annotation(measureTime)")
    public Object measure(ProceedingJoinPoint joinPoint, MeasureTime measureTime) throws Throwable {
        // 카운터를 비우지 않고 전후 차이로 센다. 비우면 감싸고 있는 요청이나 구간의 집계가 깨진다.
        QueryCount before = QueryCountHolder.getGrandTotal();
        long start = System.nanoTime();
        boolean failed = false;
        try {
            return joinPoint.proceed();
        } catch (Throwable e) {
            failed = true;
            throw e;
        } finally {
            long elapsedMs = (System.nanoTime() - start) / 1_000_000;
            QueryCount after = QueryCountHolder.getGrandTotal();
            log.info("[구간 측정] {}{} ({}) | {}ms | 쿼리 {}회 (select {}, insert {}, update {}, delete {})",
                    measureTime.value(), failed ? " [실패]" : "", joinPoint.getSignature().toShortString(), elapsedMs,
                    after.getTotal() - before.getTotal(),
                    after.getSelect() - before.getSelect(),
                    after.getInsert() - before.getInsert(),
                    after.getUpdate() - before.getUpdate(),
                    after.getDelete() - before.getDelete());
        }
    }
}
