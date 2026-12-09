package com.riskradar.classifier;

/** 확인 필요({@code NEEDS_REVIEW}) 이벤트에 대한 관리자 결정 ({@code event_review}, F214). */
public enum ReviewDecision {
    /** 원 공시를 못 찾은 정정 공시를 새 이벤트로 인정한다 ({@code ACTIVE}). 철회 공시에는 쓸 수 없다 */
    ACTIVATE,
    /** 이벤트로 보지 않는다 (행을 지운다) */
    DISMISS
}
