package com.riskradar.pipeline.freshness;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.riskradar.pipeline.calendar.BusinessCalendar;

/**
 * 데이터 신선도 조회 (10장). 서비스의 {@code GET /api/system/status}가 부른다. 읽기만 한다.
 * <ul>
 *   <li>기준일: risk_score 최신 기준일, stock_price_daily 최신 거래일, financial_ratio 최신(is_latest) 분기</li>
 *   <li>마지막 성공: batch_job_log에서 Job별 SUCCESS의 최신 시작 시각</li>
 *   <li>보류: Job별 가장 최근 실행(RUNNING 제외)이 HELD인 것</li>
 * </ul>
 */
@Service
public class DataFreshnessService {

    private final JdbcTemplate jdbc;
    private final BusinessCalendar calendar;

    public DataFreshnessService(JdbcTemplate jdbc, BusinessCalendar calendar) {
        this.jdbc = jdbc;
        this.calendar = calendar;
    }

    public DataFreshness current() {
        LocalDateTime now = LocalDateTime.now();
        LocalDate scoreBase = jdbc.queryForObject("SELECT MAX(base_date) FROM risk_score", LocalDate.class);
        LocalDate priceBase = jdbc.queryForObject("SELECT MAX(trade_date) FROM stock_price_daily", LocalDate.class);
        String financialBase = jdbc.query("""
                SELECT fiscal_year, quarter FROM financial_ratio WHERE is_latest
                ORDER BY fiscal_year DESC, quarter DESC LIMIT 1""",
                rs -> rs.next() ? rs.getInt(1) + "Q" + rs.getInt(2) : null);

        Map<String, LocalDateTime> lastSuccess = new HashMap<>();
        jdbc.query("SELECT job_name, MAX(started_at) FROM batch_job_log WHERE status = 'SUCCESS' GROUP BY job_name",
                rs -> {
                    lastSuccess.put(rs.getString(1), rs.getObject(2, LocalDateTime.class));
                });
        List<String> held = jdbc.queryForList("""
                SELECT l.job_name FROM batch_job_log l
                JOIN (SELECT job_name, MAX(id) id FROM batch_job_log WHERE status <> 'RUNNING' GROUP BY job_name) last
                  ON last.id = l.id
                WHERE l.status = 'HELD' ORDER BY l.job_name""", String.class);

        LocalDate expected = DataFreshness.expectedPriceDate(now, calendar::isBusinessDay, calendar::previousBusinessDay);
        int lag = priceBase == null ? 0
                : priceBase.isBefore(expected) ? calendar.businessDays(priceBase.plusDays(1), expected).size() : 0;
        return DataFreshness.judge(now, scoreBase, priceBase, financialBase, lastSuccess, lag, held);
    }
}
