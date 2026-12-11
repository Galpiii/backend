package com.github.galpiii.galpi.global.perf;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import net.ttddyy.dsproxy.QueryCount;
import net.ttddyy.dsproxy.QueryCountHolder;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * 요청 하나에서 실행된 쿼리 수와 시간을 로그로 남긴다.
 * ThreadLocal 기반이라 같은 요청 스레드의 쿼리만 센다.
 * 인증 필터(인터셉터 이전)와 @Async 추출 작업의 쿼리는 포함되지 않는다.
 */
@Slf4j
public class QueryCountInterceptor implements HandlerInterceptor {

    private static final String START_ATTR = QueryCountInterceptor.class.getName() + ".start";

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        QueryCountHolder.clear();
        request.setAttribute(START_ATTR, System.nanoTime());
        return true;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        try {
            QueryCount c = QueryCountHolder.getGrandTotal();
            Object start = request.getAttribute(START_ATTR);
            long elapsedMs = start == null ? -1 : (System.nanoTime() - (long) start) / 1_000_000;
            Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
            log.info("[쿼리 측정] {} {} | status {} | 쿼리 {}회 (select {}, insert {}, update {}, delete {}, other {}) | 쿼리 시간 {}ms | 전체 {}ms",
                    request.getMethod(), pattern != null ? pattern : request.getRequestURI(), response.getStatus(),
                    c.getTotal(), c.getSelect(), c.getInsert(), c.getUpdate(), c.getDelete(), c.getOther(),
                    c.getTime(), elapsedMs);
        } finally {
            QueryCountHolder.clear();
        }
    }
}
