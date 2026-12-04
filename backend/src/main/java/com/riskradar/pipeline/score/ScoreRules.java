package com.riskradar.pipeline.score;

import java.math.BigDecimal;
import java.time.Period;
import java.util.EnumMap;
import java.util.Map;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;

/**
 * 점수 규칙 v1 (README 8장 초안 + 합의서 12장 4번). 백테스트를 보고 숫자를 바꾸면 {@link #VERSION}을 올린다.
 * <ul>
 *   <li>재무: 기준일까지 공시된 가장 최근 분기 (분기 말이 {@link #FINANCIAL_STALE} 넘게 지났으면 쓰지 않음)</li>
 *   <li>감사의견: 기준일까지 공시된 가장 최근 사업연도, 공시 후 1년 동안</li>
 *   <li>이벤트: {@code (EventType, Severity)}별 점수와 반영 기간. 사건일부터 6개월이 지나면 절반 (감쇠)</li>
 *   <li>시장: 3개월 주가 하락률, 1년 시가총액 감소율</li>
 * </ul>
 */
public final class ScoreRules {

    /**
     * v1: README 8장 초안. v2: 자금조달 반복 가산 추가 (v1 백테스트에서 놓친 부실 대부분이 재무는 정상이고
     * 전환사채·유상증자·최대주주 변경이 반복된 "상장적격성 실질심사" 유형이었음, analysis/backtest_analysis.sql 5번)
     */
    public static final String VERSION = "v2";

    // 재무
    static final BigDecimal DEBT_RATIO_THRESHOLD = new BigDecimal("200");
    static final int DEBT_RATIO_SCORE = 15;
    static final int CONSECUTIVE_LOSS_QUARTERS = 2;
    static final int CONSECUTIVE_LOSS_SCORE = 15;
    static final int CAPITAL_PARTIAL_SCORE = 20;
    static final int CAPITAL_FULL_SCORE = 30;
    /** 분기 말에서 이만큼 지난 재무는 오래돼서 쓰지 않는다 (보고서가 끊긴 기업) */
    static final Period FINANCIAL_STALE = Period.ofMonths(15);

    // 감사의견
    static final Period AUDIT_WINDOW = Period.ofYears(1);
    static final Map<AuditOpinion, Integer> AUDIT_SCORE = Map.of(
            AuditOpinion.QUALIFIED, 25,
            AuditOpinion.ADVERSE, 40,
            AuditOpinion.DISCLAIMER, 40);

    // 이벤트
    static final Period DECAY_AFTER = Period.ofMonths(6);
    static final BigDecimal DECAY_FACTOR = new BigDecimal("0.50");
    /** 비적정설은 공시 후 90일이 지나면 만료 (6-3) */
    static final int AUDIT_RUMOR_EXPIRE_DAYS = 90;
    private static final Map<EventType, Integer> EVENT_SCORE = new EnumMap<>(EventType.class);
    private static final Map<Severity, Integer> SEVERITY_SCORE = Map.of(
            Severity.CRITICAL, 50, Severity.HIGH, 30, Severity.MEDIUM, 10, Severity.LOW, 5);

    static {
        EVENT_SCORE.put(EventType.REHABILITATION, 50);
        EVENT_SCORE.put(EventType.DEFAULT_ON_DEBT, 50);
        EVENT_SCORE.put(EventType.DELISTING_CAUSE, 50);
        EVENT_SCORE.put(EventType.AUDIT_RUMOR, 25);
        EVENT_SCORE.put(EventType.LISTING_REVIEW, 35);
        EVENT_SCORE.put(EventType.MANAGED_STOCK, 30);
        EVENT_SCORE.put(EventType.CAPITAL_IMPAIRMENT_DISCLOSURE, 30);
        EVENT_SCORE.put(EventType.EMBEZZLEMENT, 25);
        EVENT_SCORE.put(EventType.TRADING_HALT, 10);
        EVENT_SCORE.put(EventType.MAJOR_SHAREHOLDER_CHANGE, 10);
        EVENT_SCORE.put(EventType.CAPITAL_INCREASE, 5);
        EVENT_SCORE.put(EventType.CONVERTIBLE_BOND, 5);
        EVENT_SCORE.put(EventType.LAWSUIT, 5);
        EVENT_SCORE.put(EventType.MANAGED_WARNING, 10);
        EVENT_SCORE.put(EventType.UNFAITHFUL_DISCLOSURE, 10);
    }

    // 자금조달 반복 (v2)
    static final java.util.Set<EventType> FUNDING_EVENTS = java.util.EnumSet.of(
            EventType.CONVERTIBLE_BOND, EventType.CAPITAL_INCREASE, EventType.MAJOR_SHAREHOLDER_CHANGE);
    static final Period FUNDING_WINDOW = Period.ofYears(1);
    static final int FUNDING_REPEAT_MIN = 3;
    static final int FUNDING_REPEAT_SCORE = 20;

    // 시장
    static final Period PRICE_PERIOD = Period.ofMonths(3);
    static final BigDecimal PRICE_DROP_THRESHOLD = new BigDecimal("-40");
    static final int PRICE_DROP_SCORE = 15;
    static final Period MARKET_CAP_PERIOD = Period.ofYears(1);
    static final BigDecimal MARKET_CAP_DROP_THRESHOLD = new BigDecimal("-50");
    static final int MARKET_CAP_DROP_SCORE = 10;
    /**
     * 액면분할·병합·무상증자 판단: 하루 사이 주식 수(시가총액 ÷ 종가)가 이 배수 이상 바뀌고
     * 종가가 가격제한폭(±30%)을 넘게 움직였는데 시가총액은 ±30% 안에서 이어지는 날.
     * 유상증자·CB 전환은 주식 수가 늘어도 기준가가 이만큼 조정되지 않고, 인적분할은 시가총액도 함께 줄어 제외된다
     */
    static final BigDecimal SHARE_COUNT_CHANGE_RATIO = new BigDecimal("1.5");
    static final BigDecimal DAILY_PRICE_LIMIT = new BigDecimal("0.30");

    private ScoreRules() {
    }

    /** 첫 기준일 점수에 필요한 주가 시작일 (1년 시가총액 비교 + 휴장 여유) */
    public static java.time.LocalDate priceDataFrom(java.time.LocalDate firstBaseDate) {
        return firstBaseDate.minus(MARKET_CAP_PERIOD).minusDays(15);
    }

    /**
     * 이벤트 기본 점수. 규칙이 유형의 기본 심각도와 다른 심각도를 줬으면(예: 불성실공시 지정예고 LOW) 심각도별 점수와
     * 유형 점수 중 작은 쪽 (심각도를 낮춘 규칙이 점수를 올리지 않도록)
     */
    static int eventScore(EventType type, Severity severity) {
        int byType = EVENT_SCORE.get(type);
        if (severity == null || severity == type.defaultSeverity()) {
            return byType;
        }
        int bySeverity = SEVERITY_SCORE.get(severity);
        return severity.compareTo(type.defaultSeverity()) > 0 ? Math.min(byType, bySeverity) : Math.max(byType, bySeverity);
    }

    /** 이벤트 반영 기간: CRITICAL·HIGH 12개월, 그 외 6개월 (비적정설은 따로 90일) */
    static Period eventWindow(EventType type) {
        return type.defaultSeverity().compareTo(Severity.HIGH) <= 0 ? Period.ofMonths(12) : Period.ofMonths(6);
    }
}
