package com.riskradar.common.classification;

import java.time.LocalDate;

/**
 * 공시 이벤트 분류 진입점 (합의서 4장). 구현은 {@code classifier} 패키지(이승엽), 호출은 파이프라인(신훈교).
 * <p>호출 규칙 (합의서 4-4): 수집 chunk 안이 아니라 <b>별도 Step</b>에서 부른다.
 * 구현체는 자기 {@code REQUIRES_NEW} 트랜잭션을 쓰고, 한 번에 하나만 실행된다.
 * 락을 못 잡으면 기다리지 않고 건수가 모두 0인 요약을 반환한다.
 */
public interface EventClassificationService {

    /** classified_at이 NULL인 공시를 분류해 risk_event에 반영하고 classified_at을 갱신한다. */
    ClassificationSummary classifyPending();

    /** 기간 내 공시를 다시 분류한다. (규칙 변경 시 관리자 재분류. 알림 이벤트를 발행하지 않음) */
    ClassificationSummary reclassify(LocalDate from, LocalDate to);
}
