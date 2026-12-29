package com.github.galpiii.galpi.global.perf;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;

/** SECTION_TIMER_ENABLED=true일 때 구간 타이머를 켠다. */
@Configuration
public class SectionTimerConfig {

    public SectionTimerConfig(@Value("${perf.section-timer.enabled:false}") boolean enabled) {
        SectionTimer.enable(enabled);
    }
}
