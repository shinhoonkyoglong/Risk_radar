package com.riskradar.api.dashboard;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.riskradar.api.company.CompanySummary;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.Severity;

/**
 * 대시보드 (F210).
 *
 * @param portfolio       담당 기업 등급 분포
 * @param downgrades      최근 {@value DashboardService#DOWNGRADE_DAYS}일 안에 등급이 떨어진 대상 기업. 담당 기업 먼저
 * @param riskEvents      최근 {@value DashboardService#EVENT_DAYS}일 안에 공시된 높음 이상 위험 이벤트. 담당 기업 먼저
 */
public record Dashboard(PortfolioGrades portfolio, List<CompanySummary> downgrades, List<RiskEventItem> riskEvents) {

    /**
     * @param total    담당 기업 수
     * @param grades   등급별 기업 수. 네 등급이 모두 들어 있다 (없으면 0)
     * @param unscored 점수 계산 전 기업 수
     */
    public record PortfolioGrades(long total, Map<RiskGrade, Long> grades, long unscored) {
    }

    /**
     * @param title 공시 제목 (원본 공시가 없으면 null)
     * @param mine  로그인 회원의 담당 기업인지
     */
    public record RiskEventItem(String rceptNo, String corpCode, String corpName, EventType eventType,
            Severity severity, LocalDate eventDate, LocalDate disclosedDate, String title, boolean mine) {
    }
}
