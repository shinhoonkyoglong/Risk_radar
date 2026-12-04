package com.riskradar.api.notification;

import jakarta.validation.constraints.NotNull;

/**
 * 알림 설정 (합의서 8장). CRITICAL 위험 이벤트는 항상 알리므로 설정이 없다.
 *
 * @param gradeDownEnabled 등급 하락 알림
 * @param highEventEnabled HIGH 위험 이벤트 알림
 */
public record NotificationSetting(@NotNull Boolean gradeDownEnabled, @NotNull Boolean highEventEnabled) {

    /** 설정을 바꾼 적 없는 회원 (테이블 DEFAULT와 같다) */
    public static final NotificationSetting DEFAULT = new NotificationSetting(true, false);
}
