package com.riskradar.common.code;

/** 알림 유형 (합의서 8장). */
public enum NotificationType {
    /** 담당 기업 등급 하락 (점수 Job 후) */
    GRADE_DOWN,
    /** 위험 이벤트 발생 (분류 직후) */
    RISK_EVENT
}
