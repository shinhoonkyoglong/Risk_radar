package com.riskradar.api.report;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.riskradar.api.company.CompanyDetail.Audit;
import com.riskradar.api.company.CompanyDetail.Event;
import com.riskradar.api.company.CompanyDetail.Reason;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.ListingStatus;
import com.riskradar.common.code.RiskGrade;

/**
 * 주간 리포트 (F216, docs/service-design.md 5-5). 내 담당 기업의 한 주 변화.
 *
 * @param weekStart      월요일
 * @param weekEnd        일요일
 * @param inProgress     이번 주라 오늘까지만 본 리포트
 * @param startBaseDate  주 시작 전 마지막 점수 기준일 (기업 중 가장 늦은 날). 점수가 없으면 null
 * @param endBaseDate    주 끝(또는 오늘)까지 마지막 점수 기준일
 * @param priceDate      주 끝까지 마지막 주가 날짜
 */
public record WeeklyReport(LocalDate weekStart, LocalDate weekEnd, boolean inProgress, LocalDate startBaseDate,
        LocalDate endBaseDate, LocalDate priceDate, Summary summary, List<CompanyRow> companies, List<Change> changes,
        List<NearBoundary> nearBoundary, List<CompanyEvent> events, List<Financial> financials,
        List<CompanyAudit> auditOpinions, List<Price> prices, List<Memo> memos) {

    /**
     * @param gradesBefore 주 시작 전 등급별 기업 수 (네 등급 모두 키가 있음)
     * @param unscoredBefore 주 시작 전 점수가 없던 기업 수
     */
    public record Summary(int companies, Map<RiskGrade, Long> gradesBefore, long unscoredBefore,
            Map<RiskGrade, Long> gradesAfter, long unscoredAfter, int downgraded, int upgraded, int events,
            int memos) {
    }

    public record ScoreAt(LocalDate baseDate, int score, RiskGrade grade) {
    }

    /** 담당 기업 전체 (기업명 순). 점수가 없던 쪽은 null */
    public record CompanyRow(String corpCode, String corpName, String stockCode, ListingStatus listingStatus,
            ScoreAt before, ScoreAt after) {
    }

    /**
     * 점수가 바뀐 기업. 등급 하락 → 상승 → 점수 변화 큰 순.
     *
     * @param before        주 시작 전 점수 (그때 점수가 없었으면 null)
     * @param reasons       총점에 반영된 점수가 달라진 근거
     * @param auditOpinions 감사의견 근거를 문장으로 만들 때 쓴다 (기업 상세와 같음)
     */
    public record Change(String corpCode, String corpName, String stockCode, ListingStatus listingStatus,
            ScoreAt before, ScoreAt after, List<ReasonChange> reasons, List<Audit> auditOpinions) {
    }

    /**
     * 근거 하나의 전·후. 새로 생긴 근거는 {@code before}가, 사라진 근거는 {@code after}가 null.
     *
     * @param delta 총점에 반영된 점수의 변화 (반영 안 된 근거는 0점으로 본다)
     */
    public record ReasonChange(String reasonCode, Reason before, Reason after, int delta) {
    }

    /** 다음 등급까지 {@code gap}점 남은 기업 */
    public record NearBoundary(String corpCode, String corpName, int score, RiskGrade grade, RiskGrade nextGrade,
            int gap) {
    }

    public record CompanyEvent(String corpCode, String corpName, Event event) {
    }

    /**
     * 이번 주 공시된 분기 재무.
     *
     * @param previousDebtRatio 직전 분기 부채비율. 직전 분기가 없거나, 연결·별도 구분이 다르거나, 계산할 수 없으면 null
     */
    public record Financial(String corpCode, String corpName, int fiscalYear, int quarter, LocalDate disclosedDate,
            String rceptNo, String fsDiv, BigDecimal debtRatio, BigDecimal previousDebtRatio,
            BigDecimal operatingMargin, CapitalImpairment capitalImpairment) {
    }

    public record CompanyAudit(String corpCode, String corpName, Audit audit) {
    }

    /**
     * @param tradeDate        주 끝까지 마지막 거래일
     * @param weekChange       전주 마지막 종가 대비 등락률(%). 이번 주 거래가 없거나 비교할 값이 없으면 null
     * @param threeMonthChange 3개월 전 종가 대비 등락률(%). 조건은 같다
     */
    public record Price(String corpCode, String corpName, LocalDate tradeDate, BigDecimal closePrice,
            BigDecimal weekChange, BigDecimal threeMonthChange) {
    }

    public record Memo(long id, String corpCode, String corpName, String content, LocalDateTime createdAt,
            LocalDateTime updatedAt) {
    }
}
