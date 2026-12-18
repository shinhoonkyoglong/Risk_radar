package com.riskradar.api.report;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.api.company.CompanyDetail.Audit;
import com.riskradar.api.company.CompanyDetail.Event;
import com.riskradar.api.company.CompanyDetail.Reason;
import com.riskradar.api.report.WeeklyReport.Change;
import com.riskradar.api.report.WeeklyReport.CompanyAudit;
import com.riskradar.api.report.WeeklyReport.CompanyEvent;
import com.riskradar.api.report.WeeklyReport.CompanyRow;
import com.riskradar.api.report.WeeklyReport.Financial;
import com.riskradar.api.report.WeeklyReport.Memo;
import com.riskradar.api.report.WeeklyReport.NearBoundary;
import com.riskradar.api.report.WeeklyReport.Price;
import com.riskradar.api.report.WeeklyReport.ReasonChange;
import com.riskradar.api.report.WeeklyReport.ScoreAt;
import com.riskradar.api.report.WeeklyReport.Summary;
import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.ListingStatus;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.Severity;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.price.DailyPrice;
import com.riskradar.common.price.SplitAdjustment;

/**
 * 주간 리포트 (F216, docs/service-design.md 5-5). 요청할 때 계산하고 저장하지 않는다. 경계 테이블은 읽기만 한다.
 * 담당 기업은 회원당 최대 50곳이라 기업별 조회를 반복해도 부담이 작다.
 */
@Service
public class WeeklyReportService {

    static final LocalDate MIN_DATE = LocalDate.of(2020, 1, 1);
    /** 다음 등급까지 이 점수 이하로 남으면 "경계에 가까운 기업" */
    static final int NEAR_GAP = 5;

    private final NamedParameterJdbcTemplate jdbc;

    public WeeklyReportService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * 두 기준일 사이에 총점 반영 점수가 달라진 근거 (챗봇이 "등급이 왜 바뀌었나"에 쓴다. 주간 리포트와 같은 비교).
     * 총점이 0보다 큰 기준일에 근거 행이 없으면(근거를 남기지 않은 데이터) 비교할 수 없어 빈 값.
     */
    @Transactional(readOnly = true)
    public Optional<List<ReasonChange>> reasonChanges(String corpCode, LocalDate before, int beforeScore,
            LocalDate after, int afterScore) {
        List<Reason> from = reasons(corpCode, before);
        List<Reason> to = reasons(corpCode, after);
        if (from.isEmpty() && beforeScore > 0 || to.isEmpty() && afterScore > 0) {
            return Optional.empty();
        }
        return Optional.of(diff(from, to));
    }

    /** @param date 이 날짜가 속한 주. null이면 지난주 */
    @Transactional(readOnly = true)
    public WeeklyReport weekly(long memberId, LocalDate date) {
        LocalDate today = LocalDate.now();
        LocalDate target = date != null ? date : today.minusWeeks(1);
        LocalDate weekStart = target.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        LocalDate thisWeek = today.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));
        if (target.isBefore(MIN_DATE) || weekStart.isAfter(thisWeek)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST,
                    "주는 " + MIN_DATE + "부터 이번 주까지 고를 수 있습니다.");
        }
        LocalDate weekEnd = weekStart.plusDays(6);
        boolean inProgress = !weekEnd.isBefore(today);
        LocalDate to = inProgress ? today : weekEnd;
        LocalDate beforeWeek = weekStart.minusDays(1);

        Map<String, Company> companies = companies(memberId);
        List<Memo> memos = memos(memberId, weekStart, to);
        if (companies.isEmpty()) {
            Summary summary = new Summary(0, emptyGrades(), 0, emptyGrades(), 0, 0, 0, 0, memos.size());
            return new WeeklyReport(weekStart, weekEnd, inProgress, null, null, null, summary, List.of(), List.of(), List.of(),
                    List.of(), List.of(), List.of(), List.of(), memos);
        }
        MapSqlParameterSource corps = new MapSqlParameterSource("corps", companies.keySet())
                .addValue("from", weekStart).addValue("to", to);

        Map<String, ScoreAt> before = scores(corps, beforeWeek);
        Map<String, ScoreAt> after = scores(corps, to);
        List<Change> changes = changes(companies, before, after);
        List<CompanyEvent> events = events(companies, corps);
        List<Price> prices = prices(companies, corps, weekStart, to);

        Summary summary = new Summary(companies.size(), grades(before.values()), companies.size() - before.size(),
                grades(after.values()), companies.size() - after.size(),
                (int) changes.stream().filter(c -> gradeDelta(c) > 0).count(),
                (int) changes.stream().filter(c -> gradeDelta(c) < 0).count(), events.size(), memos.size());
        return new WeeklyReport(weekStart, weekEnd, inProgress, latest(before.values()), latest(after.values()),
                prices.stream().map(Price::tradeDate).max(Comparator.naturalOrder()).orElse(null), summary,
                companies.values().stream().map(c -> new CompanyRow(c.corpCode(), c.corpName(), c.stockCode(),
                        c.listingStatus(), before.get(c.corpCode()), after.get(c.corpCode()))).toList(),
                changes,
                nearBoundary(companies, after), events, financials(companies, corps), audits(companies, corps), prices,
                memos);
    }

    /** 지금 담당 기업 (대상 기업만). 기업명 순 */
    private Map<String, Company> companies(long memberId) {
        Map<String, Company> result = new LinkedHashMap<>();
        jdbc.query("""
                SELECT c.corp_code, c.corp_name, c.stock_code, c.listing_status
                FROM member_portfolio p JOIN company c ON c.corp_code = p.corp_code AND c.is_target = TRUE
                WHERE p.member_id = :member ORDER BY c.corp_name, c.corp_code
                """, new MapSqlParameterSource("member", memberId), rs -> {
            result.put(rs.getString("corp_code"), new Company(rs.getString("corp_code"), rs.getString("corp_name"),
                    rs.getString("stock_code"), ListingStatus.valueOf(rs.getString("listing_status"))));
        });
        return result;
    }

    /** 기업마다 {@code date}까지 마지막 점수 */
    private Map<String, ScoreAt> scores(MapSqlParameterSource corps, LocalDate date) {
        Map<String, ScoreAt> result = new HashMap<>();
        jdbc.query("""
                SELECT r.corp_code, r.base_date, r.total_score, r.grade FROM risk_score r
                JOIN (SELECT corp_code, MAX(base_date) AS base_date FROM risk_score
                      WHERE corp_code IN (:corps) AND base_date <= :date GROUP BY corp_code) last
                  ON last.corp_code = r.corp_code AND last.base_date = r.base_date
                """, with(corps, "date", date), rs -> {
            result.put(rs.getString("corp_code"), new ScoreAt(date(rs, "base_date"), rs.getInt("total_score"),
                    RiskGrade.valueOf(rs.getString("grade"))));
        });
        return result;
    }

    private List<Change> changes(Map<String, Company> companies, Map<String, ScoreAt> before,
            Map<String, ScoreAt> after) {
        List<Change> result = new ArrayList<>();
        for (Company company : companies.values()) {
            ScoreAt from = before.get(company.corpCode());
            ScoreAt to = after.get(company.corpCode());
            if (to == null || (from != null && from.score() == to.score() && from.grade() == to.grade())) {
                continue;
            }
            List<Reason> fromReasons = from == null ? List.of() : reasons(company.corpCode(), from.baseDate());
            List<ReasonChange> reasonChanges = diff(fromReasons, reasons(company.corpCode(), to.baseDate()));
            result.add(new Change(company.corpCode(), company.corpName(), company.stockCode(), company.listingStatus(),
                    from, to, reasonChanges, audits(company.corpCode())));
        }
        result.sort(Comparator.comparingInt((Change c) -> gradeDelta(c) > 0 ? 0 : gradeDelta(c) < 0 ? 1 : 2)
                .thenComparing(Comparator.comparingInt((Change c) -> Math.abs(gradeDelta(c))).reversed())
                .thenComparing(Comparator.comparingInt((Change c) -> Math.abs(scoreDelta(c))).reversed())
                .thenComparing(Change::corpName));
        return result;
    }

    /**
     * 반영된 점수가 달라진 근거만. 이벤트 근거는 공시마다, 나머지는 코드마다 하나로 본다
     * (주가 근거의 ref_key는 기간이라 날마다 바뀌어 키로 쓰면 매주 사라짐 + 새로 생김이 된다).
     */
    static List<ReasonChange> diff(List<Reason> before, List<Reason> after) {
        Map<String, Reason> from = byKey(before);
        Map<String, Reason> to = byKey(after);
        Set<String> keys = new LinkedHashSet<>(to.keySet());
        keys.addAll(from.keySet());
        List<ReasonChange> result = new ArrayList<>();
        for (String key : keys) {
            Reason b = from.get(key);
            Reason a = to.get(key);
            int delta = contribution(a) - contribution(b);
            if (delta != 0) {
                result.add(new ReasonChange(a != null ? a.reasonCode() : b.reasonCode(), b, a, delta));
            }
        }
        result.sort(Comparator.comparingInt((ReasonChange c) -> Math.abs(c.delta())).reversed()
                .thenComparing(Comparator.comparingInt(ReasonChange::delta).reversed()));
        return result;
    }

    private static Map<String, Reason> byKey(List<Reason> reasons) {
        Map<String, Reason> result = new LinkedHashMap<>();
        for (Reason reason : reasons) {
            String key = reason.reasonCode().startsWith("EVENT_")
                    ? reason.reasonCode() + "|" + reason.refRceptNo()
                    : reason.reasonCode();
            result.merge(key, reason, (x, y) -> contribution(x) >= contribution(y) ? x : y);
        }
        return result;
    }

    private static int contribution(Reason reason) {
        return reason != null && reason.applied() ? reason.score() : 0;
    }

    private List<Reason> reasons(String corpCode, LocalDate baseDate) {
        return jdbc.query("""
                SELECT r.reason_code, r.measured_value, r.threshold_value, r.base_score, r.decay_factor, r.score,
                       r.applied, r.ref_rcept_no, r.ref_key, e.event_date
                FROM risk_score_reason r
                LEFT JOIN risk_event e ON e.rcept_no = r.ref_rcept_no
                WHERE r.corp_code = :corp AND r.base_date = :date
                ORDER BY r.applied DESC, r.score DESC, r.id
                """, new MapSqlParameterSource("corp", corpCode).addValue("date", baseDate),
                (rs, n) -> new Reason(rs.getString("reason_code"), rs.getBigDecimal("measured_value"),
                        rs.getBigDecimal("threshold_value"), rs.getInt("base_score"), rs.getBigDecimal("decay_factor"),
                        rs.getInt("score"), rs.getBoolean("applied"), rs.getString("ref_rcept_no"),
                        rs.getString("ref_key"), date(rs, "event_date")));
    }

    private List<Audit> audits(String corpCode) {
        return jdbc.query("""
                SELECT fiscal_year, opinion, rcept_no, disclosed_date FROM audit_opinion
                WHERE corp_code = :corp AND is_latest = TRUE ORDER BY fiscal_year DESC
                """, new MapSqlParameterSource("corp", corpCode), (rs, n) -> audit(rs));
    }

    private static List<NearBoundary> nearBoundary(Map<String, Company> companies, Map<String, ScoreAt> after) {
        List<NearBoundary> result = new ArrayList<>();
        RiskGrade[] grades = RiskGrade.values();
        for (Company company : companies.values()) {
            ScoreAt score = after.get(company.corpCode());
            if (score == null || score.grade().ordinal() == grades.length - 1) {
                continue;
            }
            RiskGrade next = grades[score.grade().ordinal() + 1];
            int gap = next.minScore() - score.score();
            if (gap > 0 && gap <= NEAR_GAP) {
                result.add(new NearBoundary(company.corpCode(), company.corpName(), score.score(), score.grade(), next,
                        gap));
            }
        }
        result.sort(Comparator.comparingInt(NearBoundary::gap).thenComparing(NearBoundary::corpName));
        return result;
    }

    /** 이번 주 공시된 위험 이벤트. 검수 전·정정으로 대체된 이벤트는 기업 상세처럼 뺀다 */
    private List<CompanyEvent> events(Map<String, Company> companies, MapSqlParameterSource corps) {
        return jdbc.query("""
                SELECT e.corp_code, e.rcept_no, e.event_type, e.severity, e.event_date, e.disclosed_date, e.status,
                       e.status_effective_date, d.report_name
                FROM risk_event e
                LEFT JOIN disclosure_staging d ON d.rcept_no = e.rcept_no
                WHERE e.corp_code IN (:corps) AND e.disclosed_date BETWEEN :from AND :to
                  AND e.status IN ('ACTIVE', 'WITHDRAWN')
                ORDER BY e.disclosed_date DESC, e.rcept_no DESC
                """, corps, (rs, n) -> new CompanyEvent(rs.getString("corp_code"),
                companies.get(rs.getString("corp_code")).corpName(),
                new Event(rs.getString("rcept_no"), EventType.valueOf(rs.getString("event_type")),
                        Severity.valueOf(rs.getString("severity")), date(rs, "event_date"),
                        date(rs, "disclosed_date"), EventStatus.valueOf(rs.getString("status")),
                        date(rs, "status_effective_date"), rs.getString("report_name"))));
    }

    /**
     * 이번 주 공시된 분기 재무 (최신 버전)와 직전 분기 부채비율. 직전 분기는 연결·별도 구분이 같을 때만 비교한다
     * (합의서 5-2: 우선 구분이 없는 분기는 다른 구분으로 채워서 분기마다 섞일 수 있다)
     */
    private List<Financial> financials(Map<String, Company> companies, MapSqlParameterSource corps) {
        return jdbc.query("""
                SELECT f.corp_code, f.fiscal_year, f.quarter, f.disclosed_date, f.source_rcept_no, f.fs_div,
                       f.debt_ratio, f.operating_margin, f.capital_impairment, p.debt_ratio AS previous_debt_ratio
                FROM financial_ratio f
                LEFT JOIN financial_ratio p ON p.corp_code = f.corp_code AND p.is_latest = TRUE
                     AND p.fs_div = f.fs_div AND p.fiscal_year * 4 + p.quarter = f.fiscal_year * 4 + f.quarter - 1
                WHERE f.corp_code IN (:corps) AND f.is_latest = TRUE AND f.disclosed_date BETWEEN :from AND :to
                ORDER BY f.disclosed_date DESC, f.corp_code, f.fiscal_year DESC, f.quarter DESC
                """, corps, (rs, n) -> {
            String impairment = rs.getString("capital_impairment");
            return new Financial(rs.getString("corp_code"), companies.get(rs.getString("corp_code")).corpName(),
                    rs.getInt("fiscal_year"), rs.getInt("quarter"), date(rs, "disclosed_date"),
                    rs.getString("source_rcept_no"), rs.getString("fs_div"), rs.getBigDecimal("debt_ratio"),
                    rs.getBigDecimal("previous_debt_ratio"), rs.getBigDecimal("operating_margin"),
                    impairment == null ? null : CapitalImpairment.valueOf(impairment));
        });
    }

    private List<CompanyAudit> audits(Map<String, Company> companies, MapSqlParameterSource corps) {
        return jdbc.query("""
                SELECT corp_code, fiscal_year, opinion, rcept_no, disclosed_date FROM audit_opinion
                WHERE corp_code IN (:corps) AND is_latest = TRUE AND disclosed_date BETWEEN :from AND :to
                ORDER BY disclosed_date DESC, corp_code
                """, corps, (rs, n) -> new CompanyAudit(rs.getString("corp_code"),
                companies.get(rs.getString("corp_code")).corpName(), audit(rs)));
    }

    /**
     * 주가가 한 번이라도 있는 기업만. 이번 주 거래가 없으면 등락률은 null.
     * 등락률은 비교 시점 종가를 액면분할·병합만큼 보정해서 계산한다 (점수 엔진과 같은 기준, {@link SplitAdjustment})
     */
    private List<Price> prices(Map<String, Company> companies, MapSqlParameterSource corps, LocalDate weekStart,
            LocalDate to) {
        Map<String, Close> now = closes(corps, to);
        Map<String, Close> lastWeek = closes(corps, weekStart.minusDays(1));
        Map<String, Close> threeMonths = closes(corps, to.minusMonths(3));
        List<Price> result = new ArrayList<>();
        for (Company company : companies.values()) {
            Close close = now.get(company.corpCode());
            if (close == null) {
                continue;
            }
            BigDecimal weekChange = null;
            BigDecimal threeMonthChange = null;
            if (!close.tradeDate().isBefore(weekStart)) {
                Close week = lastWeek.get(company.corpCode());
                Close months = threeMonths.get(company.corpCode());
                List<Close> series = series(company.corpCode(), earliest(week, months), close.tradeDate());
                weekChange = change(adjusted(series, week), close.closePrice());
                threeMonthChange = change(adjusted(series, months), close.closePrice());
            }
            result.add(new Price(company.corpCode(), company.corpName(), close.tradeDate(), close.closePrice(),
                    weekChange, threeMonthChange));
        }
        return result;
    }

    private Map<String, Close> closes(MapSqlParameterSource corps, LocalDate date) {
        Map<String, Close> result = new HashMap<>();
        jdbc.query("""
                SELECT s.corp_code, s.trade_date, s.close_price, s.market_cap FROM stock_price_daily s
                JOIN (SELECT corp_code, MAX(trade_date) AS trade_date FROM stock_price_daily
                      WHERE corp_code IN (:corps) AND trade_date <= :date GROUP BY corp_code) last
                  ON last.corp_code = s.corp_code AND last.trade_date = s.trade_date
                """, with(corps, "date", date), rs -> {
            result.put(rs.getString("corp_code"), close(rs));
        });
        return result;
    }

    /** 비교 시점부터 이번 주 마지막 거래일까지 일별 시세 (거래일 오름차순). 비교 시점이 없으면 빈 목록 */
    private List<Close> series(String corpCode, LocalDate from, LocalDate to) {
        if (from == null) {
            return List.of();
        }
        return jdbc.query("""
                SELECT trade_date, close_price, market_cap FROM stock_price_daily
                WHERE corp_code = :corp AND trade_date BETWEEN :from AND :to ORDER BY trade_date
                """, new MapSqlParameterSource("corp", corpCode).addValue("from", from).addValue("to", to),
                (rs, n) -> close(rs));
    }

    /** {@code base}의 종가를 마지막 거래일 주식 수 기준으로 보정한 값. 비교 시점이 없으면 null */
    static BigDecimal adjusted(List<Close> series, Close base) {
        if (base == null) {
            return null;
        }
        int from = -1;
        for (int i = 0; i < series.size(); i++) {
            if (series.get(i).tradeDate().equals(base.tradeDate())) {
                from = i;
                break;
            }
        }
        return from < 0 ? base.closePrice() : SplitAdjustment.adjustedClose(series, from, series.size() - 1);
    }

    private static LocalDate earliest(Close a, Close b) {
        if (a == null || b == null) {
            return a != null ? a.tradeDate() : b != null ? b.tradeDate() : null;
        }
        return a.tradeDate().isBefore(b.tradeDate()) ? a.tradeDate() : b.tradeDate();
    }

    /** 등락률(%). 비교할 값이 없거나 0 이하면 null (계산할 수 없는 값은 0이 아니라 null) */
    static BigDecimal change(BigDecimal from, BigDecimal to) {
        if (from == null || to == null || from.signum() <= 0) {
            return null;
        }
        return to.subtract(from).multiply(BigDecimal.valueOf(100)).divide(from, 2, RoundingMode.HALF_UP);
    }

    /** 이번 주 작성하거나 수정한 내 메모. 담당 기업이 아닌 기업의 메모도 넣는다 */
    private List<Memo> memos(long memberId, LocalDate weekStart, LocalDate to) {
        return jdbc.query("""
                SELECT m.id, m.corp_code, c.corp_name, m.content, m.created_at, m.updated_at
                FROM company_memo m JOIN company c ON c.corp_code = m.corp_code
                WHERE m.member_id = :member AND m.updated_at >= :from AND m.updated_at < :until
                ORDER BY m.updated_at DESC, m.id DESC
                """, new MapSqlParameterSource("member", memberId).addValue("from", weekStart.atStartOfDay())
                .addValue("until", to.plusDays(1).atStartOfDay()),
                (rs, n) -> new Memo(rs.getLong("id"), rs.getString("corp_code"), rs.getString("corp_name"),
                        rs.getString("content"), rs.getObject("created_at", LocalDateTime.class),
                        rs.getObject("updated_at", LocalDateTime.class)));
    }

    private static int gradeDelta(Change change) {
        return change.before() == null ? 0 : change.after().grade().ordinal() - change.before().grade().ordinal();
    }

    private static int scoreDelta(Change change) {
        return change.after().score() - (change.before() == null ? 0 : change.before().score());
    }

    private static Map<RiskGrade, Long> grades(Iterable<ScoreAt> scores) {
        Map<RiskGrade, Long> result = emptyGrades();
        for (ScoreAt score : scores) {
            result.merge(score.grade(), 1L, Long::sum);
        }
        return result;
    }

    private static Map<RiskGrade, Long> emptyGrades() {
        Map<RiskGrade, Long> result = new EnumMap<>(RiskGrade.class);
        for (RiskGrade grade : RiskGrade.values()) {
            result.put(grade, 0L);
        }
        return result;
    }

    private static LocalDate latest(Iterable<ScoreAt> scores) {
        LocalDate result = null;
        for (ScoreAt score : scores) {
            if (result == null || score.baseDate().isAfter(result)) {
                result = score.baseDate();
            }
        }
        return result;
    }

    private static MapSqlParameterSource with(MapSqlParameterSource base, String name, Object value) {
        MapSqlParameterSource copy = new MapSqlParameterSource(base.getValues());
        return copy.addValue(name, value);
    }

    private static Audit audit(ResultSet rs) throws SQLException {
        return new Audit(rs.getInt("fiscal_year"), AuditOpinion.valueOf(rs.getString("opinion")),
                rs.getString("rcept_no"), date(rs, "disclosed_date"));
    }

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        return rs.getObject(column, LocalDate.class);
    }

    private record Company(String corpCode, String corpName, String stockCode, ListingStatus listingStatus) {
    }

    /** 하루 시세. 분할 보정에 시가총액을 쓴다 */
    record Close(LocalDate tradeDate, BigDecimal closePrice, BigDecimal marketCap) implements DailyPrice {
    }

    private static Close close(ResultSet rs) throws SQLException {
        return new Close(date(rs, "trade_date"), rs.getBigDecimal("close_price"), rs.getBigDecimal("market_cap"));
    }
}
