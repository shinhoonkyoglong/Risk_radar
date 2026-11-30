package com.riskradar.common.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 스케줄러 on/off: {@code riskradar.scheduler.enabled} (합의서 11장).
 * <p>{@code dev} 프로필에서만 켠다. {@code local}·{@code test}에서는 {@code @Scheduled} 메서드가 돌지 않는다.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(prefix = "riskradar.scheduler", name = "enabled", havingValue = "true")
public class SchedulingConfig {
}
