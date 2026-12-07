package com.riskradar.api.dashboard;

import java.time.LocalDate;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.api.company.CompanyQueryService;
import com.riskradar.api.dashboard.Dashboard.PortfolioGrades;
import com.riskradar.api.dashboard.Dashboard.RiskEventItem;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.Severity;

/**
 * 대시보드 (F210). 읽기만 한다.
 * <ul>
 *   <li>등급 분포: 내 담당 기업(대상 기업만)의 최신 등급 ({@code company_risk_latest})</li>
 *   <li>최근 등급 하락: 대상 기업 전체. 담당 기업을 먼저 보여 준다</li>
 *   <li>위험 이벤트: 대상 기업 전체의 {@code ACTIVE}, 높음 이상, 정정 공시 제외. 기간은 알림과 같다 (합의서 8장)</li>
 * </ul>
 */
@Service
public class DashboardService {

    static final int DOWNGRADE_DAYS = 7;
    static final int EVENT_DAYS = 3;
    static final int LIMIT = 20;

    private final NamedParameterJdbcTemplate jdbc;
    private final CompanyQueryService companies;

    public DashboardService(NamedParameterJdbcTemplate jdbc, CompanyQueryService companies) {
        this.jdbc = jdbc;
        this.companies = companies;
    }

    @Transactional(readOnly = true)
    public Dashboard get(long memberId) {
        LocalDate today = LocalDate.now();
        return new Dashboard(portfolio(memberId),
                companies.recentDowngrades(memberId, today.minusDays(DOWNGRADE_DAYS), LIMIT),
                riskEvents(memberId, today.minusDays(EVENT_DAYS)));
    }

    private PortfolioGrades portfolio(long memberId) {
        Map<RiskGrade, Long> grades = new EnumMap<>(RiskGrade.class);
        for (RiskGrade grade : RiskGrade.values()) {
            grades.put(grade, 0L);
        }
        long[] unscored = {0};
        jdbc.query("""
                SELECT l.grade, COUNT(*) AS companies
                FROM member_portfolio p
                JOIN company c ON c.corp_code = p.corp_code AND c.is_target = TRUE
                LEFT JOIN company_risk_latest l ON l.corp_code = p.corp_code
                WHERE p.member_id = :memberId
                GROUP BY l.grade
                """, new MapSqlParameterSource("memberId", memberId), rs -> {
                    String grade = rs.getString("grade");
                    if (grade == null) {
                        unscored[0] = rs.getLong("companies");
                    } else {
                        grades.put(RiskGrade.valueOf(grade), rs.getLong("companies"));
                    }
                });
        long total = unscored[0] + grades.values().stream().mapToLong(Long::longValue).sum();
        return new PortfolioGrades(total, grades, unscored[0]);
    }

    private List<RiskEventItem> riskEvents(long memberId, LocalDate since) {
        return jdbc.query("""
                SELECT e.rcept_no, e.corp_code, c.corp_name, e.event_type, e.severity, e.event_date, e.disclosed_date,
                       d.report_name, p.corp_code IS NOT NULL AS mine
                FROM risk_event e
                JOIN company c ON c.corp_code = e.corp_code AND c.is_target = TRUE
                LEFT JOIN disclosure_staging d ON d.rcept_no = e.rcept_no
                LEFT JOIN member_portfolio p ON p.corp_code = e.corp_code AND p.member_id = :memberId
                WHERE e.status = 'ACTIVE' AND e.severity IN ('CRITICAL', 'HIGH') AND e.origin_rcept_no IS NULL
                  AND e.disclosed_date >= :since
                ORDER BY mine DESC, e.disclosed_date DESC, FIELD(e.severity, 'CRITICAL', 'HIGH'), e.rcept_no DESC
                LIMIT :limit
                """, new MapSqlParameterSource("memberId", memberId).addValue("since", since).addValue("limit", LIMIT),
                (rs, n) -> new RiskEventItem(rs.getString("rcept_no"), rs.getString("corp_code"),
                        rs.getString("corp_name"), EventType.valueOf(rs.getString("event_type")),
                        Severity.valueOf(rs.getString("severity")), rs.getObject("event_date", LocalDate.class),
                        rs.getObject("disclosed_date", LocalDate.class), rs.getString("report_name"),
                        rs.getBoolean("mine")));
    }
}
