package com.riskradar.common.code;

/** 점수 근거 코드와 영역·위험 그룹 (합의서 3장, 6-2). */
public enum ReasonCode {
    DEBT_RATIO_OVER(ReasonType.FINANCIAL, RiskGroup.LEVERAGE, null),
    CONSECUTIVE_OPERATING_LOSS(ReasonType.FINANCIAL, RiskGroup.PROFITABILITY, null),
    CAPITAL_IMPAIRMENT_PARTIAL(ReasonType.FINANCIAL, RiskGroup.CAPITAL, null),
    CAPITAL_IMPAIRMENT_FULL(ReasonType.FINANCIAL, RiskGroup.CAPITAL, null),
    AUDIT_NON_CLEAN(ReasonType.EVENT, RiskGroup.AUDIT, null),

    EVENT_REHABILITATION(ReasonType.EVENT, RiskGroup.REHABILITATION, EventType.REHABILITATION),
    EVENT_DEFAULT_ON_DEBT(ReasonType.EVENT, RiskGroup.DEFAULT_ON_DEBT, EventType.DEFAULT_ON_DEBT),
    EVENT_DELISTING_CAUSE(ReasonType.EVENT, RiskGroup.LISTING, EventType.DELISTING_CAUSE),
    EVENT_AUDIT_RUMOR(ReasonType.EVENT, RiskGroup.AUDIT, EventType.AUDIT_RUMOR),
    EVENT_LISTING_REVIEW(ReasonType.EVENT, RiskGroup.LISTING, EventType.LISTING_REVIEW),
    EVENT_MANAGED_STOCK(ReasonType.EVENT, RiskGroup.LISTING, EventType.MANAGED_STOCK),
    EVENT_CAPITAL_IMPAIRMENT_DISCLOSURE(ReasonType.EVENT, RiskGroup.CAPITAL, EventType.CAPITAL_IMPAIRMENT_DISCLOSURE),
    EVENT_EMBEZZLEMENT(ReasonType.EVENT, RiskGroup.EMBEZZLEMENT, EventType.EMBEZZLEMENT),
    EVENT_TRADING_HALT(ReasonType.EVENT, RiskGroup.TRADING_HALT, EventType.TRADING_HALT),
    EVENT_MAJOR_SHAREHOLDER_CHANGE(ReasonType.EVENT, RiskGroup.MAJOR_SHAREHOLDER_CHANGE, EventType.MAJOR_SHAREHOLDER_CHANGE),
    EVENT_CAPITAL_INCREASE(ReasonType.EVENT, RiskGroup.CAPITAL_INCREASE, EventType.CAPITAL_INCREASE),
    EVENT_CONVERTIBLE_BOND(ReasonType.EVENT, RiskGroup.CONVERTIBLE_BOND, EventType.CONVERTIBLE_BOND),
    EVENT_LAWSUIT(ReasonType.EVENT, RiskGroup.LAWSUIT, EventType.LAWSUIT),
    EVENT_MANAGED_WARNING(ReasonType.EVENT, RiskGroup.LISTING, EventType.MANAGED_WARNING),
    EVENT_UNFAITHFUL_DISCLOSURE(ReasonType.EVENT, RiskGroup.UNFAITHFUL_DISCLOSURE, EventType.UNFAITHFUL_DISCLOSURE),

    /** 최근 1년 전환사채·유상증자·최대주주 변경 공시가 기준 건수 이상 (점수 규칙 v2, 백테스트 분석에서 도출) */
    FUNDING_REPEAT(ReasonType.EVENT, RiskGroup.FUNDING_REPEAT, null),

    PRICE_DROP_3M(ReasonType.MARKET, RiskGroup.MARKET, null),
    MARKET_CAP_DROP(ReasonType.MARKET, RiskGroup.MARKET, null);

    private final ReasonType reasonType;
    private final RiskGroup riskGroup;
    private final EventType eventType;

    ReasonCode(ReasonType reasonType, RiskGroup riskGroup, EventType eventType) {
        this.reasonType = reasonType;
        this.riskGroup = riskGroup;
        this.eventType = eventType;
    }

    public ReasonType reasonType() {
        return reasonType;
    }

    public RiskGroup riskGroup() {
        return riskGroup;
    }

    /** {@code EVENT_*} 코드가 가리키는 이벤트 유형. 그 외 코드는 null. */
    public EventType eventType() {
        return eventType;
    }

    /** 이벤트 유형 → {@code EVENT_<EventType>} 근거 코드. */
    public static ReasonCode ofEvent(EventType eventType) {
        return valueOf("EVENT_" + eventType.name());
    }
}
