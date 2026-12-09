package com.riskradar.pipeline.stock;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.calendar.BusinessCalendar;
import com.riskradar.pipeline.client.StockPriceClient;
import com.riskradar.pipeline.client.StockPriceClient.StockPrice;
import com.riskradar.pipeline.quality.QualityGate;

import lombok.extern.slf4j.Slf4j;

/**
 * 주가 수집 (STOCK_PRICE_COLLECT Job, F202).
 * <ul>
 *   <li>영업일마다 한 번 호출로 전 종목을 받아 대상 기업({@code is_target})만 저장 (근거 C)</li>
 *   <li>기간 기본값: 마지막 저장일 다음 날 ~ 어제. 백필은 from을 넘긴다 (예: 2020-01-02)</li>
 *   <li>자연 키 (corp_code, trade_date) upsert라 다시 실행해도 중복 없음</li>
 *   <li>상장폐지 기업은 {@code delisted_date} 이후 행을 넣지 않는다</li>
 *   <li>영업일인데 0건이면: 기간의 마지막 날은 "아직 발표 전"으로 보고 넘어가고(다음 실행에서 다시 받음),
 *       그보다 앞선 날이면 빠진 날로 보고 Job을 실패시킨다 (10장 보조 확인)</li>
 *   <li>품질 게이트: 하루치를 저장하기 전에 건수 급감·값 범위를 검사하고, 이상하면 그날부터 저장하지 않고 HELD로 끝낸다
 *       ({@link QualityGate}). 이미 저장한 앞날들은 그대로 둔다</li>
 *   <li>날짜 공백 점검: 끝나면 최근 {@value #COVERAGE_DAYS}일 영업일 중 비어 있는 날을 경고로 남긴다
 *       (기본 기간은 "마지막 저장일 다음 날"부터라, 중간이 빠지면 다시 받지 않기 때문)</li>
 * </ul>
 */
@Slf4j
@Service
public class StockPriceCollectService {

    /** 처음 실행할 때(저장된 주가가 없을 때) 거슬러 올라갈 기간 */
    static final int FIRST_RUN_DAYS = 14;
    /** 날짜 공백 점검 기간: 점수의 1년 시가총액 비교 + 여유 */
    static final int COVERAGE_DAYS = 400;

    private final StockPriceClient client;
    private final BusinessCalendar calendar;
    private final JdbcTemplate jdbc;
    private final boolean forceQuality;

    public StockPriceCollectService(StockPriceClient client, BusinessCalendar calendar, JdbcTemplate jdbc,
            @Value("${riskradar.quality.force:false}") boolean forceQuality) {
        this.client = client;
        this.calendar = calendar;
        this.jdbc = jdbc;
        this.forceQuality = forceQuality;
    }

    /** from·to가 null이면 기본 기간 */
    public JobResult collect(LocalDate from, LocalDate to) {
        LocalDate end = to != null ? to : LocalDate.now().minusDays(1);
        LocalDate start = from != null ? from : defaultStart(end);
        Map<String, Target> targets = targets();
        if (targets.isEmpty()) {
            throw new PipelineException("대상 기업이 없습니다. 기업 마스터(COMPANY_MASTER)를 먼저 실행하세요");
        }

        List<LocalDate> days = calendar.businessDays(start, end);
        log.info("주가 수집 {} ~ {} (영업일 {}일, 대상 {}곳)", start, end, days.size(), targets.size());
        JobResult.Builder result = new JobResult.Builder();
        List<LocalDate> emptyDays = new ArrayList<>();
        for (LocalDate day : days) {
            List<StockPrice> prices = client.pricesOn(day);
            if (prices.isEmpty()) {
                emptyDays.add(day);
                continue;
            }
            List<Object[]> rows = toRows(prices, targets, day);
            Optional<String> problem = check(day, rows);
            if (problem.isPresent() && forceQuality) {
                result.warn(problem.get() + ", 강제 반영(riskradar.quality.force)");
            } else if (problem.isPresent()) {
                log.warn("품질 게이트 보류: {}", problem.get());
                result.hold(problem.get());
                return result.build();
            }
            result.read(rows.size()).written(save(rows));
        }

        if (!emptyDays.isEmpty() && emptyDays.get(emptyDays.size() - 1).equals(days.get(days.size() - 1))) {
            result.warn(emptyDays.remove(emptyDays.size() - 1) + " 주가 아직 없음 (다음 실행에서 다시 받음)");
        }
        if (!emptyDays.isEmpty()) {
            throw new PipelineException("영업일인데 주가 0건: " + emptyDays + " (API 장애 또는 휴장일 누락)");
        }
        coverage(end).ifPresent(result::warn);
        return result.build();
    }

    /** 최근 영업일 중 주가가 비었거나 적게 들어온 날 (마지막 영업일은 발표 전일 수 있어 뺀다) */
    private Optional<String> coverage(LocalDate end) {
        LocalDate last = end;
        LocalDate first = end.minusDays(COVERAGE_DAYS);
        LocalDate firstStored = jdbc.queryForObject("SELECT MIN(trade_date) FROM stock_price_daily", LocalDate.class);
        if (firstStored == null || last.isBefore(first)) {
            return Optional.empty();
        }
        if (firstStored.isAfter(first)) {
            first = firstStored;   // 처음 실행·짧은 백필: 데이터가 있는 날부터만 본다
        }
        Map<LocalDate, Long> counts = new HashMap<>();
        jdbc.query("SELECT trade_date, COUNT(*) FROM stock_price_daily WHERE trade_date BETWEEN ? AND ? GROUP BY trade_date",
                rs -> {
                    counts.put(rs.getObject(1, LocalDate.class), rs.getLong(2));
                }, first, last);
        List<LocalDate> days = new ArrayList<>(calendar.businessDays(first, last));
        if (!days.isEmpty()) {
            days.remove(days.size() - 1);
        }
        List<LocalDate> missing = QualityGate.missingDays(days, counts);
        Optional<String> warning = QualityGate.describeMissing("주가", missing);
        warning.ifPresent(w -> log.warn("날짜 공백: {}", w));
        return warning;
    }

    /** 품질 게이트: 직전 5거래일 건수 중앙값과 비교, 직전 거래일 종가와 비교 */
    private Optional<String> check(LocalDate day, List<Object[]> rows) {
        List<Long> recent = jdbc.queryForList("""
                SELECT COUNT(*) FROM stock_price_daily WHERE trade_date < ?
                GROUP BY trade_date ORDER BY trade_date DESC LIMIT 5""", Long.class, day);
        Optional<String> drop = QualityGate.countDrop("주가 " + day, QualityGate.median(recent), rows.size(),
                QualityGate.STOCK_MIN_BASELINE);
        if (drop.isPresent()) {
            return drop;
        }
        Map<String, BigDecimal> previous = new HashMap<>();
        jdbc.query("""
                SELECT corp_code, close_price FROM stock_price_daily
                WHERE trade_date = (SELECT MAX(trade_date) FROM stock_price_daily WHERE trade_date < ?)""",
                rs -> {
                    previous.put(rs.getString(1), rs.getBigDecimal(2));
                }, day);
        Map<String, BigDecimal> today = new HashMap<>();
        for (Object[] row : rows) {
            today.put((String) row[0], (BigDecimal) row[2]);
        }
        return QualityGate.priceRange("주가 " + day, today, previous);
    }

    private LocalDate defaultStart(LocalDate end) {
        LocalDate last = jdbc.queryForObject("SELECT MAX(trade_date) FROM stock_price_daily", LocalDate.class);
        return last != null ? last.plusDays(1) : end.minusDays(FIRST_RUN_DAYS);
    }

    private Map<String, Target> targets() {
        Map<String, Target> byStockCode = new HashMap<>();
        jdbc.query("SELECT corp_code, stock_code, delisted_date FROM company WHERE is_target", rs -> {
            Target target = new Target(rs.getString("corp_code"), rs.getObject("delisted_date", LocalDate.class));
            // 종목코드가 재사용된 경우 상장 중인 기업을 우선한다 (2-3 idx_stock_code가 UNIQUE가 아닌 이유)
            byStockCode.merge(rs.getString("stock_code"), target,
                    (a, b) -> a.delistedDate() == null ? a : b);
        });
        return byStockCode;
    }

    static List<Object[]> toRows(List<StockPrice> prices, Map<String, Target> targets, LocalDate day) {
        List<Object[]> rows = new ArrayList<>();
        for (StockPrice price : prices) {
            Target target = targets.get(price.stockCode());
            if (target == null || price.closePrice() == null) {
                continue;
            }
            if (target.delistedDate() != null && !day.isBefore(target.delistedDate())) {
                continue;
            }
            rows.add(new Object[] {target.corpCode(), price.tradeDate(), price.closePrice(), price.volume(),
                    price.marketCap()});
        }
        return rows;
    }

    private int save(List<Object[]> rows) {
        if (rows.isEmpty()) {
            return 0;
        }
        jdbc.batchUpdate("""
                INSERT INTO stock_price_daily (corp_code, trade_date, close_price, volume, market_cap)
                VALUES (?, ?, ?, ?, ?) AS new
                ON DUPLICATE KEY UPDATE close_price = new.close_price, volume = new.volume, market_cap = new.market_cap
                """, rows);
        return rows.size();
    }

    record Target(String corpCode, LocalDate delistedDate) {
    }
}
