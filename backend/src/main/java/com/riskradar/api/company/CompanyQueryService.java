package com.riskradar.api.company;

import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.code.ListingStatus;
import com.riskradar.common.code.Market;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.PageResponse;

/**
 * 기업 목록·필터 (F101·F102). 대상 기업({@code is_target})만 보여 준다.
 * <p>점수는 {@code risk_score}의 최신 행을 찾지 않고 요약 테이블 {@code company_risk_latest}를 조인한다 (합의서 2-3).
 * 점수 계산 전인 기업도 목록에 나오고 점수·등급은 null이다. 상장폐지 기업도 대상이면 나온다 (화면에 상태 표시).
 */
@Service
public class CompanyQueryService {

    public static final int MAX_SIZE = 100;
    static final int MAX_KEYWORD = 50;

    private static final String SELECT = """
            SELECT c.corp_code, c.stock_code, c.corp_name, c.market, c.industry_group, c.industry_name,
                   c.listing_status, c.delisted_date, l.base_date, l.total_score, l.grade,
                   l.last_grade_change_date, l.last_grade_change_from, p.corp_code IS NOT NULL AS mine
            """;
    private static final String FROM = """
            FROM company c
            LEFT JOIN company_risk_latest l ON l.corp_code = c.corp_code
            LEFT JOIN member_portfolio p ON p.corp_code = c.corp_code AND p.member_id = :memberId
            """;

    private final NamedParameterJdbcTemplate jdbc;

    public CompanyQueryService(NamedParameterJdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /**
     * @param filter 비어 있는 조건은 적용하지 않는다
     */
    @Transactional(readOnly = true)
    public PageResponse<CompanySummary> search(long memberId, CompanyFilter filter, CompanySort sort, int page,
            int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "page는 0 이상, size는 1~" + MAX_SIZE + "입니다.");
        }
        MapSqlParameterSource params = new MapSqlParameterSource("memberId", memberId);
        String where = where(filter, params);

        Long total = jdbc.queryForObject("SELECT COUNT(*) " + FROM + where, params, Long.class);
        List<CompanySummary> content = total == null || total == 0 ? List.of() : jdbc.query(
                SELECT + FROM + where + " ORDER BY " + sort.orderBy() + " LIMIT :limit OFFSET :offset",
                params.addValue("limit", size).addValue("offset", (long) page * size), ROW_MAPPER);
        return new PageResponse<>(content, page, size, total == null ? 0 : total);
    }

    /** 조건에 맞는 대상 기업의 등급별 수 (점수 계산 전 기업은 빠진다). 챗봇이 목록 일부만 보고 세지 않게 */
    @Transactional(readOnly = true)
    public Map<RiskGrade, Long> countByGrade(long memberId, CompanyFilter filter) {
        MapSqlParameterSource params = new MapSqlParameterSource("memberId", memberId);
        String where = where(filter, params);
        Map<RiskGrade, Long> counts = new EnumMap<>(RiskGrade.class);
        for (RiskGrade grade : RiskGrade.values()) {
            counts.put(grade, 0L);
        }
        jdbc.query("SELECT l.grade, COUNT(*) AS cnt " + FROM + where + " AND l.grade IS NOT NULL GROUP BY l.grade",
                params, rs -> {
                    counts.put(RiskGrade.valueOf(rs.getString("grade")), rs.getLong("cnt"));
                });
        return counts;
    }

    /** 대상 기업 이름 전부 (챗봇이 오타 난 기업명에 비슷한 이름을 찾을 때) */
    @Transactional(readOnly = true)
    public List<String> targetNames() {
        return jdbc.getJdbcTemplate().queryForList("SELECT corp_name FROM company WHERE is_target = TRUE", String.class);
    }

    /** 기업 하나. 대상 기업이 아니면 없는 기업과 같다 */
    @Transactional(readOnly = true)
    public CompanySummary get(long memberId, String corpCode) {
        return jdbc.query(SELECT + FROM + "WHERE c.is_target = TRUE AND c.corp_code = :corpCode",
                        new MapSqlParameterSource("memberId", memberId).addValue("corpCode", corpCode), ROW_MAPPER)
                .stream().findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.COMPANY_NOT_FOUND));
    }

    /**
     * {@code since} 이후 등급이 떨어진 대상 기업 (대시보드, F210). 담당 기업 먼저, 그다음 최근 변동일·높은 점수 순.
     * 요약 테이블에는 마지막 변동만 있으므로, 마지막 변동이 개선이면 나오지 않는다
     * (7일 안에 떨어졌다가 조금 나아져 여전히 일주일 전보다 나쁜 기업도 빠진다).
     */
    @Transactional(readOnly = true)
    public List<CompanySummary> recentDowngrades(long memberId, LocalDate since, int limit) {
        return jdbc.query(SELECT + FROM + """
                WHERE c.is_target = TRUE AND l.last_grade_change_date >= :since
                  AND FIELD(l.grade, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER')
                      > FIELD(l.last_grade_change_from, 'NORMAL', 'WATCH', 'CAUTION', 'DANGER')
                ORDER BY mine DESC, l.last_grade_change_date DESC, l.total_score DESC, c.corp_code
                LIMIT :limit
                """, new MapSqlParameterSource("memberId", memberId).addValue("since", since).addValue("limit", limit),
                ROW_MAPPER);
    }

    private static String where(CompanyFilter filter, MapSqlParameterSource params) {
        List<String> conditions = new ArrayList<>(List.of("c.is_target = TRUE"));
        if (!filter.industryGroups().isEmpty()) {
            conditions.add("c.industry_group IN (:industryGroups)");
            params.addValue("industryGroups", names(filter.industryGroups()));
        }
        if (!filter.grades().isEmpty()) {
            conditions.add("l.grade IN (:grades)");
            params.addValue("grades", names(filter.grades()));
        }
        if (!filter.markets().isEmpty()) {
            conditions.add("c.market IN (:markets)");
            params.addValue("markets", names(filter.markets()));
        }
        if (filter.mine()) {
            conditions.add("p.corp_code IS NOT NULL");
        }
        String keyword = filter.keyword() == null ? "" : filter.keyword().strip();
        if (!keyword.isEmpty()) {
            if (keyword.length() > MAX_KEYWORD) {
                throw new BusinessException(ErrorCode.INVALID_REQUEST, "검색어는 " + MAX_KEYWORD + "자까지입니다.");
            }
            // 기업명 부분 일치 또는 종목코드 앞부분 일치. LIKE 특수문자는 그대로 찾도록 이스케이프
            conditions.add("(c.corp_name LIKE :name ESCAPE '!' OR c.stock_code LIKE :code ESCAPE '!')");
            String escaped = keyword.replace("!", "!!").replace("%", "!%").replace("_", "!_");
            params.addValue("name", "%" + escaped + "%").addValue("code", escaped + "%");
        }
        return "WHERE " + String.join(" AND ", conditions);
    }

    private static List<String> names(Set<? extends Enum<?>> values) {
        return values.stream().map(Enum::name).toList();
    }

    private static final RowMapper<CompanySummary> ROW_MAPPER = (rs, n) -> new CompanySummary(
            rs.getString("corp_code"),
            rs.getString("stock_code"),
            rs.getString("corp_name"),
            Market.valueOf(rs.getString("market")),
            enumOrNull(IndustryGroup.class, rs.getString("industry_group")),
            rs.getString("industry_name"),
            ListingStatus.valueOf(rs.getString("listing_status")),
            date(rs, "delisted_date"),
            date(rs, "base_date"),
            rs.getObject("total_score", Integer.class),
            enumOrNull(RiskGrade.class, rs.getString("grade")),
            date(rs, "last_grade_change_date"),
            enumOrNull(RiskGrade.class, rs.getString("last_grade_change_from")),
            rs.getBoolean("mine"));

    private static LocalDate date(ResultSet rs, String column) throws SQLException {
        Date value = rs.getDate(column);
        return value == null ? null : value.toLocalDate();
    }

    private static <E extends Enum<E>> E enumOrNull(Class<E> type, String name) {
        return name == null ? null : Enum.valueOf(type, name);
    }

    /**
     * 목록 조건. 집합이 비어 있으면 그 조건은 걸지 않는다.
     *
     * @param mine    true면 담당 기업만
     * @param keyword 기업명(부분 일치) 또는 종목코드(앞부분 일치)
     */
    public record CompanyFilter(Set<IndustryGroup> industryGroups, Set<RiskGrade> grades, Set<Market> markets,
            boolean mine, String keyword) {

        public CompanyFilter {
            industryGroups = industryGroups == null ? Set.of() : Set.copyOf(industryGroups);
            grades = grades == null ? Set.of() : Set.copyOf(grades);
            markets = markets == null ? Set.of() : Set.copyOf(markets);
        }

        public static CompanyFilter mineOnly() {
            return new CompanyFilter(null, null, null, true, null);
        }
    }
}
