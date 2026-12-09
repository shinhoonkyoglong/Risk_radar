package com.riskradar.pipeline.score;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;
import com.riskradar.common.price.DailyPrice;

/**
 * 한 기업의 점수 계산 재료. 버전·상태를 모두 담고, "기준일에 알 수 있었던 것"은 계산기가 고른다 (합의서 6-4).
 *
 * @param prices 거래일 오름차순
 */
public record ScoreInputs(String corpCode, LocalDate delistedDate, List<Financial> financials, List<Audit> audits,
        List<Event> events, List<Price> prices) {

    /** financial_ratio 한 행 (정정 버전 포함) */
    public record Financial(int fiscalYear, int quarter, String rceptNo, LocalDate disclosedDate,
            BigDecimal debtRatio, Long operatingIncome, CapitalImpairment capitalImpairment) {

        /** 분기 말일 */
        public LocalDate periodEnd() {
            return LocalDate.of(fiscalYear, quarter * 3, 1).plusMonths(1).minusDays(1);
        }

        /** 분기 순서 번호 (연속 판단용) */
        int periodIndex() {
            return fiscalYear * 4 + quarter - 1;
        }

        String refKey() {
            return fiscalYear + "Q" + quarter;
        }
    }

    /** audit_opinion 한 행 (정정 버전 포함) */
    public record Audit(int fiscalYear, String rceptNo, LocalDate disclosedDate, AuditOpinion opinion) {
    }

    /** risk_event 한 행 */
    public record Event(String rceptNo, EventType eventType, Severity severity, LocalDate eventDate,
            LocalDate disclosedDate, EventStatus status, LocalDate statusEffectiveDate) {
    }

    public record Price(LocalDate tradeDate, BigDecimal closePrice, BigDecimal marketCap) implements DailyPrice {
    }
}
