package com.riskradar.api.company;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;

/**
 * 기업 상세 (F209).
 *
 * @param reasons       최신 기준일의 점수 근거. 반영된 근거 먼저, 점수 높은 순
 * @param financials    최근 분기부터 최대 12개
 * @param auditOpinions 최근 사업연도부터
 * @param events        최근 사건부터. 정정으로 대체된 이벤트와 검수 전(NEEDS_REVIEW) 이벤트는 빠진다
 */
public record CompanyDetail(CompanySummary company, List<Reason> reasons, List<Financial> financials,
        List<Audit> auditOpinions, List<Event> events) {

    /**
     * 점수 근거 (합의서 6-1). 문장은 화면이 {@code reasonCode}로 만든다.
     *
     * @param reasonCode 점수 엔진이 코드를 먼저 늘려도 조회가 깨지지 않도록 문자열로 준다
     * @param applied    false면 같은 위험 그룹의 더 큰 점수에 가려 총점에 반영되지 않음 (6-2)
     * @param eventDate  이벤트 근거의 사건일 (그 외 null)
     */
    public record Reason(String reasonCode, BigDecimal measuredValue, BigDecimal thresholdValue, int baseScore,
            BigDecimal decayFactor, int score, boolean applied, String refRceptNo, String refKey, LocalDate eventDate) {
    }

    /**
     * 분기 재무 (정정이 반영된 최신 버전). 손익은 그 분기 3개월 값.
     *
     * @param fsDiv              CFS 연결 / OFS 별도
     * @param revenueYoy         매출 전년 동기 대비 증감률(%). 전년 값이 없거나 0 이하, 연결·별도가 다르면 null
     * @param operatingIncomeYoy 영업이익 전년 동기 대비 증감률(%). 조건은 매출과 같다
     */
    public record Financial(int fiscalYear, int quarter, String fsDiv, BigDecimal totalAssets, BigDecimal totalLiabilities,
            BigDecimal totalEquity, BigDecimal revenue, BigDecimal operatingIncome, BigDecimal netIncome,
            BigDecimal debtRatio, BigDecimal operatingMargin, CapitalImpairment capitalImpairment,
            BigDecimal revenueYoy, BigDecimal operatingIncomeYoy) {
    }

    public record Audit(int fiscalYear, AuditOpinion opinion, String rceptNo, LocalDate disclosedDate) {
    }

    /**
     * @param status              ACTIVE 또는 WITHDRAWN
     * @param statusEffectiveDate 철회된 날
     */
    public record Event(String rceptNo, EventType eventType, Severity severity, LocalDate eventDate,
            LocalDate disclosedDate, EventStatus status, LocalDate statusEffectiveDate, String title) {
    }
}
