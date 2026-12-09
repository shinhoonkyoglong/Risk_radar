package com.riskradar.pipeline.client;

import java.time.Duration;

/** 외부 API 호출 간격을 지킨다. 한 클라이언트 안에서만 쓴다. */
final class Throttle {

    private final long intervalNanos;
    private long lastCallNanos;

    Throttle(Duration interval) {
        this.intervalNanos = interval.toNanos();
    }

    synchronized void await() {
        long wait = lastCallNanos + intervalNanos - System.nanoTime();
        if (lastCallNanos != 0 && wait > 0) {
            try {
                Thread.sleep(Duration.ofNanos(wait));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        lastCallNanos = System.nanoTime();
    }
}
