package com.riskradar.common.code;

/** 위험 이벤트 상태 (합의서 4-3). 점수에는 {@link #ACTIVE}만 반영한다. */
public enum EventStatus {
    /** 유효 */
    ACTIVE,
    /** 정정되어 대체됨 */
    CORRECTED,
    /** 철회됨 */
    WITHDRAWN,
    /** 원 공시를 찾지 못해 관리자 확인 필요 */
    NEEDS_REVIEW
}
