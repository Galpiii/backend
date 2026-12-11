package com.github.galpiii.galpi.global.perf;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 붙인 메서드의 실행 시간과 그 안에서 실행된 쿼리 수를 로그로 남긴다.
 * DATASOURCE_PROXY_ENABLED=true일 때만 측정하고, 꺼져 있으면 아무 일도 하지 않는다.
 *
 * <p>스프링 AOP라 다른 빈에서 호출될 때만 측정된다. 같은 클래스 안에서 this로 부르면 잡히지 않는다.
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface MeasureTime {

    /** 로그에 찍을 구간 이름 */
    String value();
}
