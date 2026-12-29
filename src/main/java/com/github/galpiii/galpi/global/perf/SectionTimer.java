package com.github.galpiii.galpi.global.perf;

import java.util.Arrays;

/** 한 요청 안에서 구간별 누적 시간을 잰다. 꺼져 있으면 아무 일도 하지 않는다. */
public final class SectionTimer {

    public enum Section { DB, MASK, PATH, JSON, SHA, LOG }

    private static volatile boolean enabled;
    private static final ThreadLocal<long[]> NANOS =
            ThreadLocal.withInitial(() -> new long[Section.values().length]);

    private SectionTimer() {
    }

    static void enable(boolean value) {
        enabled = value;
    }

    public static boolean enabled() {
        return enabled;
    }

    public static long start() {
        return enabled ? System.nanoTime() : 0L;
    }

    public static void stop(Section section, long start) {
        if (enabled) {
            NANOS.get()[section.ordinal()] += System.nanoTime() - start;
        }
    }

    public static void reset() {
        if (enabled) {
            Arrays.fill(NANOS.get(), 0L);
        }
    }

    public static long[] snapshot() {
        return NANOS.get().clone();
    }
}
