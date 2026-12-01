package com.riskradar.common.code;

/** 공시 제목 기반 위험 이벤트 유형과 기본 심각도 (합의서 3장). */
public enum EventType {
    REHABILITATION("회생·파산", Severity.CRITICAL),
    DEFAULT_ON_DEBT("부도·채무 불이행", Severity.CRITICAL),
    DELISTING_CAUSE("상장폐지 사유 발생", Severity.CRITICAL),
    AUDIT_RUMOR("감사의견 비적정설", Severity.HIGH),
    LISTING_REVIEW("상장적격성 실질심사", Severity.HIGH),
    MANAGED_STOCK("관리종목 지정", Severity.HIGH),
    CAPITAL_IMPAIRMENT_DISCLOSURE("자본잠식 공시", Severity.HIGH),
    EMBEZZLEMENT("횡령·배임", Severity.HIGH),
    TRADING_HALT("매매거래 정지", Severity.MEDIUM),
    MAJOR_SHAREHOLDER_CHANGE("최대주주 변경", Severity.MEDIUM),
    CAPITAL_INCREASE("유상증자 결정", Severity.MEDIUM),
    CONVERTIBLE_BOND("전환사채 등 발행", Severity.MEDIUM),
    LAWSUIT("소송 제기", Severity.MEDIUM),
    MANAGED_WARNING("관리종목 지정 우려", Severity.LOW),
    /** 거래소 공시만. 지정예고는 규칙에서 LOW로, "미지정"은 제외 키워드로 뺀다 (합의서 3장). */
    UNFAITHFUL_DISCLOSURE("불성실공시법인 지정", Severity.MEDIUM);

    private final String label;
    private final Severity defaultSeverity;

    EventType(String label, Severity defaultSeverity) {
        this.label = label;
        this.defaultSeverity = defaultSeverity;
    }

    public String label() {
        return label;
    }

    public Severity defaultSeverity() {
        return defaultSeverity;
    }
}
