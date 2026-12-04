package com.riskradar.api.notification;

import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import com.riskradar.common.event.RiskEventsClassifiedEvent;
import com.riskradar.common.event.RiskScoreCalculatedEvent;

import lombok.extern.slf4j.Slf4j;

/**
 * 점수 Job·분류기가 커밋 뒤 발행한 이벤트를 받아 알림을 만든다 (합의서 8장).
 * <p>{@code @TransactionalEventListener}는 발행 쪽에 트랜잭션이 없으면 조용히 무시되므로 쓰지 않는다.
 * 알림 실패가 Job을 실패로 만들지 않도록 예외는 로그만 남긴다.
 */
@Slf4j
@Component
public class NotificationListener {

    private final NotificationCreator creator;

    public NotificationListener(NotificationCreator creator) {
        this.creator = creator;
    }

    @EventListener
    public void on(RiskScoreCalculatedEvent event) {
        run("등급 하락 " + event.baseDate(), () -> creator.createGradeDown(event.baseDate()));
        run("위험 이벤트 유실 복구", creator::createMissedRiskEvents);
    }

    @EventListener
    public void on(RiskEventsClassifiedEvent event) {
        run("위험 이벤트 " + event.newEventIds().size() + "건", () -> creator.createRiskEvents(event.newEventIds()));
    }

    private void run(String what, Runnable task) {
        try {
            task.run();
        } catch (RuntimeException e) {
            log.error("알림 생성 실패 ({})", what, e);
        }
    }
}
