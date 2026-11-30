package com.riskradar.common.event;

import java.util.List;

/**
 * 분류기가 자기 {@code REQUIRES_NEW} 트랜잭션을 커밋한 뒤 발행한다 (이승엽, 합의서 4-4·8장).
 * <p>새로 {@code ACTIVE}로 저장된 {@code risk_event.id} 목록. 서비스가 위험 이벤트 알림을 만든다.
 */
public record RiskEventsClassifiedEvent(List<Long> newEventIds) {

    public RiskEventsClassifiedEvent {
        newEventIds = List.copyOf(newEventIds);
    }
}
