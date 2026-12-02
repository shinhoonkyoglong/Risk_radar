package com.riskradar.pipeline.score;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;
import com.riskradar.pipeline.score.ScoreInputs.Audit;
import com.riskradar.pipeline.score.ScoreInputs.Event;
import com.riskradar.pipeline.score.ScoreInputs.Financial;
import com.riskradar.pipeline.score.ScoreInputs.Price;

/**
 * 대상 기업 전체의 점수 재료를 한 번에 읽는다. 기준일이 여러 날이어도(백필·백테스트) DB를 기업·날짜마다 다시 읽지 않도록.
 * 주가는 {@code priceFrom} 이후만 읽는다 (3개월·1년 비교에 필요한 만큼).
 */
@Component
public class ScoreDataLoader {

    private final JdbcTemplate jdbc;

    public ScoreDataLoader(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** is_target 기업 → 재료 */
    public Map<String, ScoreInputs> load(LocalDate priceFrom) {
        Map<String, LocalDate> delisted = new HashMap<>();
        jdbc.query("SELECT corp_code, delisted_date FROM company WHERE is_target",
                rs -> {
                    delisted.put(rs.getString("corp_code"), rs.getObject("delisted_date", LocalDate.class));
                });

        Map<String, List<Financial>> financials = new HashMap<>();
        jdbc.query("""
                SELECT f.corp_code, f.fiscal_year, f.quarter, f.source_rcept_no, f.disclosed_date, f.debt_ratio,
                       f.operating_income, f.capital_impairment
                FROM financial_ratio f JOIN company c ON c.corp_code = f.corp_code AND c.is_target
                """, rs -> {
                    String impairment = rs.getString("capital_impairment");
                    BigDecimal op = rs.getBigDecimal("operating_income");
                    financials.computeIfAbsent(rs.getString("corp_code"), k -> new ArrayList<>()).add(new Financial(
                            rs.getInt("fiscal_year"), rs.getInt("quarter"), rs.getString("source_rcept_no"),
                            rs.getObject("disclosed_date", LocalDate.class), rs.getBigDecimal("debt_ratio"),
                            op == null ? null : op.longValue(),
                            impairment == null ? null : CapitalImpairment.valueOf(impairment)));
                });

        Map<String, List<Audit>> audits = new HashMap<>();
        jdbc.query("""
                SELECT a.corp_code, a.fiscal_year, a.rcept_no, a.disclosed_date, a.opinion
                FROM audit_opinion a JOIN company c ON c.corp_code = a.corp_code AND c.is_target
                """, rs -> {
                    audits.computeIfAbsent(rs.getString("corp_code"), k -> new ArrayList<>()).add(new Audit(
                            rs.getInt("fiscal_year"), rs.getString("rcept_no"),
                            rs.getObject("disclosed_date", LocalDate.class), AuditOpinion.valueOf(rs.getString("opinion"))));
                });

        Map<String, List<Event>> events = new HashMap<>();
        jdbc.query("""
                SELECT e.corp_code, e.rcept_no, e.event_type, e.severity, e.event_date, e.disclosed_date, e.status,
                       e.status_effective_date
                FROM risk_event e JOIN company c ON c.corp_code = e.corp_code AND c.is_target
                """, rs -> {
                    events.computeIfAbsent(rs.getString("corp_code"), k -> new ArrayList<>()).add(new Event(
                            rs.getString("rcept_no"), EventType.valueOf(rs.getString("event_type")),
                            Severity.valueOf(rs.getString("severity")), rs.getObject("event_date", LocalDate.class),
                            rs.getObject("disclosed_date", LocalDate.class), EventStatus.valueOf(rs.getString("status")),
                            rs.getObject("status_effective_date", LocalDate.class)));
                });

        Map<String, List<Price>> prices = new HashMap<>();
        jdbc.query("""
                SELECT p.corp_code, p.trade_date, p.close_price, p.market_cap
                FROM stock_price_daily p JOIN company c ON c.corp_code = p.corp_code AND c.is_target
                WHERE p.trade_date >= ? ORDER BY p.corp_code, p.trade_date
                """, rs -> {
                    prices.computeIfAbsent(rs.getString("corp_code"), k -> new ArrayList<>()).add(new Price(
                            rs.getObject("trade_date", LocalDate.class), rs.getBigDecimal("close_price"),
                            rs.getBigDecimal("market_cap")));
                }, priceFrom);

        Map<String, ScoreInputs> inputs = new HashMap<>();
        delisted.forEach((corp, date) -> inputs.put(corp, new ScoreInputs(corp, date,
                financials.getOrDefault(corp, List.of()), audits.getOrDefault(corp, List.of()),
                events.getOrDefault(corp, List.of()), prices.getOrDefault(corp, List.of()))));
        return inputs;
    }
}
