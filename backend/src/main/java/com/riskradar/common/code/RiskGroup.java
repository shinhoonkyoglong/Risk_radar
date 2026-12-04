package com.riskradar.common.code;

/**
 * 위험 그룹: 같은 그룹 안에서는 가장 큰 점수 하나만 총점에 반영한다 (합의서 6-2).
 * <p>묶이지 않는 이벤트 유형은 유형마다 단독 그룹을 가진다.
 */
public enum RiskGroup {
    // 여러 신호가 묶이는 그룹
    CAPITAL,
    AUDIT,
    LISTING,
    MARKET,
    // 재무 단독
    LEVERAGE,
    PROFITABILITY,
    // 이벤트 단독
    REHABILITATION,
    DEFAULT_ON_DEBT,
    EMBEZZLEMENT,
    TRADING_HALT,
    MAJOR_SHAREHOLDER_CHANGE,
    CAPITAL_INCREASE,
    CONVERTIBLE_BOND,
    LAWSUIT,
    UNFAITHFUL_DISCLOSURE,
    /** 자금조달·지배구조 변경 반복 (전환사채·유상증자·최대주주 변경이 1년에 여러 번). 개별 이벤트와 따로 더한다 (점수 규칙 v2) */
    FUNDING_REPEAT
}
