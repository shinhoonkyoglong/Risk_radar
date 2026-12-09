package com.riskradar.auth.audit;

/**
 * 감사 로그 행위 (docs/service-design.md 4장). DB에는 이름 그대로 저장된다 (VARCHAR(40)).
 * 기능을 만들 때 필요한 값을 추가한다.
 */
public enum AuditAction {

    // 인증
    LOGIN,
    LOGOUT,
    WITHDRAW,

    // 조회·변경
    COMPANY_VIEW,
    PORTFOLIO_ADD,
    PORTFOLIO_REMOVE,
    MEMBER_UPDATE,
    MEMO_CREATE,
    MEMO_UPDATE,
    MEMO_DELETE,

    // 관리자 (/api/admin/**)
    /** {@link Audited}가 없는 관리자 변경 API, 권한 없이 관리자 API를 부른 경우 (조회 포함) */
    ADMIN_REQUEST,
    ADMIN_RULE_CREATE,
    ADMIN_RULE_UPDATE,
    ADMIN_EVENT_REVIEW,
    ADMIN_RECLASSIFY,
    ADMIN_JOB_RUN
}
