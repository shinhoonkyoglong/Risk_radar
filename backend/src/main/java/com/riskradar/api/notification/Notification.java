package com.riskradar.api.notification;

import java.time.LocalDateTime;

import com.riskradar.common.code.NotificationType;

/**
 * 알림 한 건 (합의서 8장).
 *
 * @param title 만든 시점의 문구 (뒤에 기업명·등급이 바뀌어도 그대로)
 */
public record Notification(long id, NotificationType type, String corpCode, String title, boolean read,
        LocalDateTime createdAt) {
}
