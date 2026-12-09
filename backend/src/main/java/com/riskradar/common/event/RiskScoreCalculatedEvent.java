package com.riskradar.common.event;

import java.time.LocalDate;

/**
 * 점수 Job이 모든 점수 트랜잭션을 커밋한 뒤 발행한다 (신훈교, 합의서 8장).
 * <p>서비스는 {@code @EventListener}로 받아 등급 하락 알림을 만든다.
 */
public record RiskScoreCalculatedEvent(LocalDate baseDate, int gradeChangedCount) {
}
