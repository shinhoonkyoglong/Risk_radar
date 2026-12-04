package com.riskradar.api.company;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.api.company.CompanyDetail.Audit;
import com.riskradar.api.company.CompanyDetail.Event;
import com.riskradar.api.company.CompanyDetail.Financial;
import com.riskradar.api.company.CompanyDetail.Reason;
import com.riskradar.api.company.CompanyTrend.PricePoint;
import com.riskradar.api.company.CompanyTrend.ScorePoint;
import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.Severity;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/** 기업 상세와 추이 조회 (F209). 경계 테이블을 읽기만 한다. */
@Service
public class CompanyDetailService {

    static final int FINANCIAL_QUARTERS = 12;
    static final int MAX_MONTHS = 84;

    private final CompanyQueryService queryService;
    private final JdbcTemplate jdbc;

    public CompanyDetailService(CompanyQueryService queryService, JdbcTemplate jdbc) {
        this.queryService = queryService;
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public CompanyDetail detail(long memberId, String corpCode) {
        CompanySummary company = queryService.get(memberId, corpCode);
        return new CompanyDetail(company, reasons(corpCode, company.baseDate()), financials(corpCode),
                auditOpinions(corpCode), events(corpCode));
    }

    @Transactional(readOnly = true)
    public CompanyTrend trend(long memberId, String corpCode, int months) {
        if (months < 1 || months > MAX_MONTHS) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "months는 1~" + MAX_MONTHS + "입니다.");
        }
        CompanySummary company = queryService.get(memberId, corpCode);
        // 상장폐지 기업은 폐지일에 데이터가 끝나므로 그날을 기준으로 한다 (오늘 기준이면 빈 차트)
        LocalDate to = company.delistedDate() != null ? company.delistedDate() : LocalDate.now();
        LocalDate from = to.minusMonths(months);
        List<ScorePoint> scores = jdbc.query("""
                SELECT base_date, total_score, grade FROM risk_score
                WHERE corp_code = ? AND base_date BETWEEN ? AND ? ORDER BY base_date
                """, (rs, n) -> new ScorePoint(date(rs, "base_date"), rs.getInt("total_score"),
                RiskGrade.valueOf(rs.getString("grade"))), corpCode, from, to);
        List<PricePoint> prices = jdbc.query("""
                SELECT trade_date, close_price FROM stock_price_daily
                WHERE corp_code = ? AND trade_date BETWEEN ? AND ? ORDER BY trade_date
                """, (rs, n) -> new PricePoint(date(rs, "trade_date"), rs.getBigDecimal("close_price")), corpCode, from, to);
        return new CompanyTrend(from, to, scores, prices);
    }

    private List<Reason> reasons(String corpCode, LocalDate baseDate) {
        if (baseDate == null) {
            return List.of();   // 점수 계산 전
        }
        return jdbc.query("""
                SELECT r.reason_code, r.measured_value, r.threshold_value, r.base_score, r.decay_factor, r.score,
                       r.applied, r.ref_rcept_no, r.ref_key, e.event_date
                FROM risk_score_reason r
                LEFT JOIN risk_event e ON e.rcept_no = r.ref_rcept_no
                WHERE r.corp_code = ? AND r.base_date = ?
                ORDER BY r.applied DESC, r.score DESC, r.id
                """, (rs, n) -> new Reason(rs.getString("reason_code"), rs.getBigDecimal("measured_value"),
                rs.getBigDecimal("threshold_value"), rs.getInt("base_score"), rs.getBigDecimal("decay_factor"),
                rs.getInt("score"), rs.getBoolean("applied"), rs.getString("ref_rcept_no"), rs.getString("ref_key"),
                date(rs, "event_date")), corpCode, baseDate);
    }

    /** 전년 동기는 연결·별도 구분이 같을 때만 비교한다 (구분이 바뀌면 규모가 달라 증감률이 뜻이 없음) */
    private List<Financial> financials(String corpCode) {
        return jdbc.query("""
                SELECT f.*,
                       ROUND((f.revenue - y.revenue) * 100 / IF(y.revenue > 0, y.revenue, NULL), 2) AS revenue_yoy,
                       ROUND((f.operating_income - y.operating_income) * 100
                             / IF(y.operating_income > 0, y.operating_income, NULL), 2) AS operating_income_yoy
                FROM financial_ratio f
                LEFT JOIN financial_ratio y ON y.corp_code = f.corp_code AND y.fiscal_year = f.fiscal_year - 1
                     AND y.quarter = f.quarter AND y.is_latest = TRUE AND y.fs_div = f.fs_div
                WHERE f.corp_code = ? AND f.is_latest = TRUE
                ORDER BY f.fiscal_year DESC, f.quarter DESC
                LIMIT ?
                """, (rs, n) -> new Financial(rs.getInt("fiscal_year"), rs.getInt("quarter"), rs.getString("fs_div"),
                rs.getBigDecimal("total_assets"), rs.getBigDecimal("total_liabilities"), rs.getBigDecimal("total_equity"),
                rs.getBigDecimal("revenue"), rs.getBigDecimal("operating_income"), rs.getBigDecimal("net_income"),
                rs.getBigDecimal("debt_ratio"), rs.getBigDecimal("operating_margin"),
                impairment(rs.getString("capital_impairment")),
                rs.getBigDecimal("revenue_yoy"), rs.getBigDecimal("operating_income_yoy")), corpCode, FINANCIAL_QUARTERS);
    }

    private List<Audit> auditOpinions(String corpCode) {
        return jdbc.query("""
                SELECT fiscal_year, opinion, rcept_no, disclosed_date FROM audit_opinion
                WHERE corp_code = ? AND is_latest = TRUE ORDER BY fiscal_year DESC
                """, (rs, n) -> new Audit(rs.getInt("fiscal_year"), AuditOpinion.valueOf(rs.getString("opinion")),
                rs.getString("rcept_no"), date(rs, "disclosed_date")), corpCode);
    }

    private List<Event> events(String corpCode) {
        return jdbc.query("""
                SELECT e.rcept_no, e.event_type, e.severity, e.event_date, e.disclosed_date, e.status,
                       e.status_effective_date, d.report_name
                FROM risk_event e
                LEFT JOIN disclosure_staging d ON d.rcept_no = e.rcept_no
                WHERE e.corp_code = ? AND e.status IN ('ACTIVE', 'WITHDRAWN')
                ORDER BY e.event_date DESC, e.rcept_no DESC
                """, (rs, n) -> new Event(rs.getString("rcept_no"), EventType.valueOf(rs.getString("event_type")),
                Severity.valueOf(rs.getString("severity")), date(rs, "event_date"), date(rs, "disclosed_date"),
                EventStatus.valueOf(rs.getString("status")), date(rs, "status_effective_date"),
                rs.getString("report_name")), corpCode);
    }

    private static CapitalImpairment impairment(String name) {
        return name == null ? null : CapitalImpairment.valueOf(name);
    }

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDate.class);
    }
}
