package com.riskradar.pipeline.financial;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.client.DartClient;
import com.riskradar.pipeline.client.DartClient.DartApiException;
import com.riskradar.pipeline.client.DartClient.FinancialAccount;
import com.riskradar.pipeline.financial.AuditOpinionParser.Parsed;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.RatioRow;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.Statement;
import com.riskradar.pipeline.quality.QualityGate;

import lombok.extern.slf4j.Slf4j;

/**
 * 재무·감사의견 수집 (FINANCIAL_COLLECT Job, F203·F204). 합의서 5장.
 * <ul>
 *   <li>재무: DART 다중회사 주요계정으로 기업 {@value DartClient#MULTI_MAX}곳씩, 사업연도 × 보고서 4종을 받아
 *       분기 단독 값·비율을 계산해 {@code financial_ratio}에 저장 (백필 2019~: 약 100번 호출)</li>
 *   <li>연결·별도 고정 (5-2): 수집한 데이터에 연결(CFS)이 한 번이라도 있으면 CFS, 없으면 OFS. {@code company.fs_div}에 저장.
 *       고정값의 재무제표가 없는 분기는 행을 만들지 않는다</li>
 *   <li>정정 (5-1): 접수번호가 다르면 새 행, 같은 분기 중 가장 최근 접수번호만 {@code is_latest}.
 *       DART API는 그 시점의 최신 보고서만 주므로, 원본 보고서 값은 그때 수집해 둔 경우에만 남는다 (백필은 정정본만)</li>
 *   <li>감사의견: 사업보고서가 새로 보이거나(새 접수번호) 아직 감사의견이 없는 기업·연도만 감사의견 API를 부른다</li>
 *   <li>기간 기본값: 작년 ~ 올해 사업연도. 백필은 from=2019-01-01 (연도만 본다)</li>
 *   <li>품질 게이트: 연도별 행 수 급감·자산총계 누락이면 재무를 저장하지 않고 HELD ({@link QualityGate})</li>
 * </ul>
 */
@Slf4j
@Service
public class FinancialCollectService {

    /** 보고서 코드 → 분기 */
    static final Map<String, Integer> REPORTS = Map.of("11013", 1, "11012", 2, "11014", 3, "11011", 4);
    static final String CFS = "CFS";
    static final String OFS = "OFS";
    /** 이 연도부터 받는 실행을 백필로 본다 (합의서 5-4 공시 백필 시작과 같은 해) */
    static final int BACKFILL_FROM_YEAR = 2019;

    private final DartClient dart;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;

    public FinancialCollectService(DartClient dart, JdbcTemplate jdbc, TransactionTemplate tx) {
        this.dart = dart;
        this.jdbc = jdbc;
        this.tx = tx;
    }

    public JobResult collect(LocalDate from, LocalDate to) {
        int thisYear = LocalDate.now().getYear();
        int toYear = to != null ? to.getYear() : thisYear;
        int fromYear = from != null ? from.getYear() : toYear - 1;
        if (fromYear > toYear) {
            throw new PipelineException("기간이 잘못됐습니다: " + fromYear + " ~ " + toYear);
        }
        Map<String, String> fsDivs = targets();
        if (fsDivs.isEmpty()) {
            throw new PipelineException("대상 기업이 없습니다. 기업 마스터(COMPANY_MASTER)를 먼저 실행하세요");
        }
        log.info("재무 수집 {} ~ {}년 (대상 {}곳)", fromYear, toYear, fsDivs.size());
        JobResult.Builder result = new JobResult.Builder();

        // 1) 받기: 기업 → 연도 → 분기 → (CFS/OFS → 재무제표)
        Map<String, Map<Integer, Map<Integer, Map<String, Statement>>>> data = new HashMap<>();
        List<String> corps = new ArrayList<>(fsDivs.keySet());
        for (int year = fromYear; year <= toYear; year++) {
            for (Map.Entry<String, Integer> report : new TreeMap<>(REPORTS).entrySet()) {
                for (int i = 0; i < corps.size(); i += DartClient.MULTI_MAX) {
                    List<String> chunk = corps.subList(i, Math.min(i + DartClient.MULTI_MAX, corps.size()));
                    List<FinancialAccount> accounts;
                    try {
                        accounts = dart.financials(chunk, year, report.getKey());
                    } catch (DartApiException e) {
                        if (e.fatal()) {
                            throw e;
                        }
                        result.failed(year + " " + report.getKey() + " " + e.getMessage());
                        continue;
                    }
                    Map<String, List<FinancialAccount>> byCorp = new HashMap<>();
                    accounts.forEach(a -> byCorp.computeIfAbsent(a.corpCode(), k -> new ArrayList<>()).add(a));
                    for (Map.Entry<String, List<FinancialAccount>> e : byCorp.entrySet()) {
                        data.computeIfAbsent(e.getKey(), k -> new HashMap<>())
                                .computeIfAbsent(year, k -> new HashMap<>())
                                .put(report.getValue(), FinancialRatioCalculator.statements(e.getValue()));
                    }
                }
            }
        }

        // 2) 연결·별도 고정 → 비율 계산 → 저장 (fs_div 변경·이전 행 삭제도 저장과 같은 트랜잭션)
        List<RatioRow> rows = new ArrayList<>();
        Map<String, String> fsDivUpdates = new HashMap<>();
        List<String> switchedToCfs = new ArrayList<>();
        for (Map.Entry<String, Map<Integer, Map<Integer, Map<String, Statement>>>> corp : data.entrySet()) {
            String fsDiv = decideFsDiv(corp.getKey(), fsDivs.get(corp.getKey()), corp.getValue(), fromYear, result,
                    fsDivUpdates, switchedToCfs);
            corp.getValue().forEach((year, quarters) -> rows.addAll(rowsOf(corp.getKey(), year, fsDiv, quarters)));
        }
        Optional<String> problem = check(rows, fromYear, toYear);
        if (problem.isPresent()) {
            log.warn("품질 게이트 보류: {}", problem.get());
            result.read(rows.size()).hold(problem.get());   // 재무는 저장하지 않고 직전 값 유지, 감사의견은 계속
        } else {
            result.read(rows.size()).written(saveRatios(rows, fromYear, toYear, fsDivUpdates, switchedToCfs));
        }

        // 3) 감사의견: 사업보고서가 있는 기업·연도 중 아직 그 접수번호의 감사의견이 없는 것만
        collectAuditOpinions(data, result, fromYear, toYear);
        return result.build();
    }

    /** 품질 게이트: 연도별 행 수가 이미 저장된 최신 행보다 크게 줄었거나, 자산총계가 많이 비면 저장하지 않는다 */
    private Optional<String> check(List<RatioRow> rows, int fromYear, int toYear) {
        Map<Integer, Long> stored = new HashMap<>();
        jdbc.query("""
                SELECT fiscal_year, COUNT(*) FROM financial_ratio
                WHERE is_latest AND fiscal_year BETWEEN ? AND ? GROUP BY fiscal_year""",
                rs -> {
                    stored.put(rs.getInt(1), rs.getLong(2));
                }, fromYear, toYear);
        Map<Integer, Long> incoming = rows.stream()
                .collect(java.util.stream.Collectors.groupingBy(RatioRow::fiscalYear, java.util.stream.Collectors.counting()));
        for (Map.Entry<Integer, Long> year : stored.entrySet()) {
            Optional<String> drop = QualityGate.countDrop("재무 " + year.getKey() + "년", year.getValue(),
                    incoming.getOrDefault(year.getKey(), 0L), QualityGate.FINANCIAL_MIN_BASELINE);
            if (drop.isPresent()) {
                return drop;
            }
        }
        long noAssets = rows.stream().filter(r -> r.totalAssets() == null).count();
        return QualityGate.nullShare("재무 자산총계", noAssets, rows.size());
    }

    /**
     * 연결·별도 고정 (5-2). 수집한 데이터에 CFS가 한 번이라도 있으면 CFS.
     * <ul>
     *   <li>처음 정하는 기업: 이번 데이터로 정한다</li>
     *   <li>OFS로 고정된 기업에 CFS가 새로 보이면: <b>백필 실행(from ≤ {@value #BACKFILL_FROM_YEAR})에서만</b> CFS로 바꾸고
     *       이전 OFS 행을 지운다 (과거 연도까지 다시 받으므로 빈 곳이 생기지 않음). 매일 실행에서는 OFS를 유지하고 경고만 남긴다</li>
     *   <li>CFS로 고정됐는데 별도재무제표만 낸 분기가 있으면 그 분기는 행이 없으므로 경고한다</li>
     * </ul>
     */
    private String decideFsDiv(String corpCode, String stored, Map<Integer, Map<Integer, Map<String, Statement>>> years,
            int fromYear, JobResult.Builder result, Map<String, String> updates, List<String> switchedToCfs) {
        boolean anyCfs = years.values().stream()
                .flatMap(q -> q.values().stream())
                .anyMatch(s -> s.containsKey(CFS));
        String decided;
        if (stored == null) {
            decided = anyCfs ? CFS : OFS;
            updates.put(corpCode, decided);
        } else if (OFS.equals(stored) && anyCfs) {
            if (fromYear <= BACKFILL_FROM_YEAR) {
                decided = CFS;
                updates.put(corpCode, CFS);
                switchedToCfs.add(corpCode);
                result.warn(corpCode + " 연결재무제표가 보여 OFS→CFS로 변경 (이전 OFS 행은 이번 백필 값으로 교체)");
            } else {
                decided = OFS;
                result.warn(corpCode + " 연결재무제표가 새로 보임. from=" + BACKFILL_FROM_YEAR
                        + "-01-01 백필을 돌리면 CFS로 바뀜 (그 전까지 OFS 유지)");
            }
        } else {
            decided = stored;
        }
        if (CFS.equals(decided)) {
            List<String> ofsOnly = new ArrayList<>();
            years.forEach((year, quarters) -> quarters.forEach((q, statements) -> {
                if (!statements.containsKey(CFS) && statements.containsKey(OFS)) {
                    ofsOnly.add(year + "Q" + q);
                }
            }));
            if (!ofsOnly.isEmpty()) {
                java.util.Collections.sort(ofsOnly);
                log.warn("연결 고정인데 별도재무제표만 있는 분기 {} {}", corpCode, ofsOnly);
                result.warn(corpCode + " 연결 고정인데 별도만 있는 분기 " + ofsOnly.size() + "개 (행 없음, 예: "
                        + ofsOnly.get(ofsOnly.size() - 1) + ")");
            }
        }
        return decided;
    }

    static List<RatioRow> rowsOf(String corpCode, int year, String fsDiv, Map<Integer, Map<String, Statement>> quarters) {
        List<RatioRow> rows = new ArrayList<>();
        for (int q = 1; q <= 3; q++) {
            Statement s = quarters.getOrDefault(q, Map.of()).get(fsDiv);
            if (s != null) {
                rows.add(FinancialRatioCalculator.quarter(corpCode, year, q, fsDiv, s));
            }
        }
        Statement annual = quarters.getOrDefault(4, Map.of()).get(fsDiv);
        if (annual != null) {
            Statement q3 = quarters.getOrDefault(3, Map.of()).get(fsDiv);
            rows.add(FinancialRatioCalculator.fourth(corpCode, year, fsDiv, annual, q3));
        }
        return rows;
    }

    private int saveRatios(List<RatioRow> rows, int fromYear, int toYear, Map<String, String> fsDivUpdates,
            List<String> switchedToCfs) {
        List<Object[]> args = rows.stream().map(r -> new Object[] {
                r.corpCode(), r.fiscalYear(), r.quarter(), r.sourceRceptNo(), r.disclosedDate(), r.fsDiv(), r.q4Derived(),
                r.totalAssets(), r.totalLiabilities(), r.totalEquity(), r.capitalStock(), r.revenue(),
                r.operatingIncome(), r.netIncome(), r.debtRatio(), r.operatingMargin(),
                r.capitalImpairment() == null ? null : r.capitalImpairment().name()}).toList();
        tx.executeWithoutResult(status -> {
            for (String corp : switchedToCfs) {
                jdbc.update("DELETE FROM financial_ratio WHERE corp_code = ? AND fs_div = ?", corp, OFS);
            }
            fsDivUpdates.forEach((corp, fsDiv) ->
                    jdbc.update("UPDATE company SET fs_div = ?, updated_at = NOW() WHERE corp_code = ?", fsDiv, corp));
            if (args.isEmpty()) {
                return;
            }
            jdbc.batchUpdate("""
                    INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest,
                        fs_div, q4_derived, total_assets, total_liabilities, total_equity, capital_stock, revenue,
                        operating_income, net_income, debt_ratio, operating_margin, capital_impairment)
                    VALUES (?, ?, ?, ?, ?, FALSE, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) AS new
                    ON DUPLICATE KEY UPDATE disclosed_date = new.disclosed_date, fs_div = new.fs_div,
                        q4_derived = new.q4_derived, total_assets = new.total_assets,
                        total_liabilities = new.total_liabilities, total_equity = new.total_equity,
                        capital_stock = new.capital_stock, revenue = new.revenue, operating_income = new.operating_income,
                        net_income = new.net_income, debt_ratio = new.debt_ratio, operating_margin = new.operating_margin,
                        capital_impairment = new.capital_impairment
                    """, args);
            refreshLatest("financial_ratio", "source_rcept_no", "corp_code, fiscal_year, quarter", fromYear, toYear);
        });
        return rows.size();
    }

    private void collectAuditOpinions(Map<String, Map<Integer, Map<Integer, Map<String, Statement>>>> data,
            JobResult.Builder result, int fromYear, int toYear) {
        Set<String> known = new HashSet<>(jdbc.queryForList(
                "SELECT CONCAT(corp_code, ':', fiscal_year, ':', rcept_no) FROM audit_opinion WHERE fiscal_year BETWEEN ? AND ?",
                String.class, fromYear, toYear));
        List<Object[]> rows = new ArrayList<>();
        int calls = 0;
        for (Map.Entry<String, Map<Integer, Map<Integer, Map<String, Statement>>>> corp : data.entrySet()) {
            for (Map.Entry<Integer, Map<Integer, Map<String, Statement>>> year : corp.getValue().entrySet()) {
                Map<String, Statement> annual = year.getValue().get(4);
                if (annual == null || annual.isEmpty()) {
                    continue;
                }
                String annualRcept = annual.values().iterator().next().rceptNo();
                if (known.contains(corp.getKey() + ":" + year.getKey() + ":" + annualRcept)) {
                    continue;
                }
                if (++calls % 200 == 0) {
                    log.info("  감사의견 조회 {}건째", calls);
                }
                try {
                    AuditOpinionParser.Result parsed = AuditOpinionParser.parse(dart.auditOpinions(corp.getKey(), year.getKey()));
                    for (String raw : parsed.unknown()) {
                        log.warn("감사의견 모름 {} {}: {}", corp.getKey(), year.getKey(), raw);
                        result.warn(corp.getKey() + " " + year.getKey() + " 감사의견 모름: " + raw);
                    }
                    parsed.opinion().ifPresent(p -> rows.add(auditRow(corp.getKey(), year.getKey(), p)));
                } catch (DartApiException e) {
                    if (e.fatal()) {
                        throw e;
                    }
                    result.failed(corp.getKey() + " " + year.getKey() + " 감사의견 " + e.getMessage());
                }
            }
        }
        log.info("감사의견 조회 {}건, 저장 {}건", calls, rows.size());
        if (rows.isEmpty()) {
            return;
        }
        tx.executeWithoutResult(status -> {
            jdbc.batchUpdate("""
                    INSERT INTO audit_opinion (corp_code, fiscal_year, rcept_no, opinion, raw_opinion, disclosed_date, is_latest)
                    VALUES (?, ?, ?, ?, ?, ?, FALSE) AS new
                    ON DUPLICATE KEY UPDATE opinion = new.opinion, raw_opinion = new.raw_opinion,
                        disclosed_date = new.disclosed_date
                    """, rows);
            refreshLatest("audit_opinion", "rcept_no", "corp_code, fiscal_year", fromYear, toYear);
        });
        result.read(calls).written(rows.size());
    }

    private static Object[] auditRow(String corpCode, int year, Parsed p) {
        return new Object[] {corpCode, year, p.rceptNo(), p.opinion().name(), p.raw(),
                FinancialRatioCalculator.disclosedDate(p.rceptNo())};
    }

    /** 키별로 접수번호가 가장 큰(가장 최근) 행만 is_latest (5-1). 같은 트랜잭션 안에서 부른다 */
    private void refreshLatest(String table, String rceptColumn, String keyColumns, int fromYear, int toYear) {
        jdbc.update("UPDATE " + table + " SET is_latest = FALSE WHERE fiscal_year BETWEEN ? AND ?", fromYear, toYear);
        String where = String.join(" AND ", java.util.Arrays.stream(keyColumns.split(","))
                .map(String::strip).map(c -> c + " = ?").toList());
        List<Object[]> latest = jdbc.query(
                "SELECT " + keyColumns + ", MAX(" + rceptColumn + ") FROM " + table
                        + " WHERE fiscal_year BETWEEN ? AND ? GROUP BY " + keyColumns,
                (rs, n) -> {
                    int cols = rs.getMetaData().getColumnCount();
                    Object[] values = new Object[cols];
                    for (int i = 0; i < cols; i++) {
                        values[i] = rs.getObject(i + 1);
                    }
                    return values;
                }, fromYear, toYear);
        jdbc.batchUpdate("UPDATE " + table + " SET is_latest = TRUE WHERE " + where + " AND " + rceptColumn + " = ?",
                latest);
    }

    /** corp_code → 고정된 fs_div (없으면 null) */
    private Map<String, String> targets() {
        Map<String, String> targets = new HashMap<>();
        jdbc.query("SELECT corp_code, fs_div FROM company WHERE is_target",
                rs -> {
                    targets.put(rs.getString("corp_code"), rs.getString("fs_div"));
                });
        return targets;
    }
}
