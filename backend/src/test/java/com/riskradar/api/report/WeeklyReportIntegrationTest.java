package com.riskradar.api.report;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;

import java.nio.charset.StandardCharsets;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;

/**
 * 주간 리포트 (F216, docs/service-design.md 5-5)를 실제 MySQL로 확인한다.
 * 2026-11-02(월) ~ 11-08(일) 주를 본다. 테스트마다 새 회원·새 기업을 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class WeeklyReportIntegrationTest {

    private static final String URL = "/api/reports/weekly";
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final LocalDate MONDAY = LocalDate.of(2026, 11, 2);
    private static final LocalDate BEFORE = MONDAY.minusDays(1);    // 주 시작 전 마지막 점수
    private static final LocalDate SUNDAY = MONDAY.plusDays(6);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    long memberId;
    String token;
    String falling;   // 관심 → 위험
    String steady;    // 관심 37점 그대로 (주의까지 3점)

    @BeforeEach
    void portfolio() throws Exception {
        memberId = member();
        token = login(memberId);
        falling = company("하락건설");
        steady = company("경계전자");
        assign(falling);
        assign(steady);
    }

    /** 다른 테스트가 대상 기업 수를 세므로 남기지 않는다 */
    @AfterEach
    void cleanUp() {
        for (String table : List.of("company", "risk_score", "risk_score_reason", "risk_event", "financial_ratio",
                "stock_price_daily", "member_portfolio", "company_memo")) {
            jdbc.update("DELETE FROM " + table + " WHERE corp_code LIKE 'W16%'");
        }
    }

    @Test
    void showsWhatChangedAndWhyForMyCompanies() throws Exception {
        // 주 시작 전: 부채비율 15 + 유상증자 5 + 3개월 주가 15 = 35 관심
        score(falling, BEFORE, 35, "WATCH");
        reason(falling, BEFORE, "FINANCIAL", "DEBT_RATIO_OVER", "LEVERAGE", 15, true, null, "2026Q2");
        reason(falling, BEFORE, "EVENT", "EVENT_CAPITAL_INCREASE", "CAPITAL_INCREASE", 5, true, "20260601000001", null);
        reason(falling, BEFORE, "MARKET", "PRICE_DROP_3M", "MARKET", 15, true, null, "2026-08-01~2026-11-01");
        // 주 끝: 유상증자 만료, 실질심사 35 새로 → 65 위험. 부채비율·주가 근거는 그대로 (기간 문자열만 바뀜)
        score(falling, SUNDAY, 65, "DANGER");
        reason(falling, SUNDAY, "FINANCIAL", "DEBT_RATIO_OVER", "LEVERAGE", 15, true, null, "2026Q2");
        reason(falling, SUNDAY, "EVENT", "EVENT_LISTING_REVIEW", "LISTING", 35, true, "20261105000001", null);
        reason(falling, SUNDAY, "MARKET", "PRICE_DROP_3M", "MARKET", 15, true, null, "2026-08-08~2026-11-08");
        score(steady, BEFORE, 37, "WATCH");
        score(steady, SUNDAY, 37, "WATCH");

        event(falling, "20261105000001", MONDAY.plusDays(3), "LISTING_REVIEW", "HIGH", "ACTIVE");
        event(falling, "20261106000002", MONDAY.plusDays(4), "LAWSUIT", "MEDIUM", "NEEDS_REVIEW");   // 검수 전
        event(falling, "20261030000003", MONDAY.minusDays(3), "LAWSUIT", "MEDIUM", "ACTIVE");          // 지난주
        financial(falling, 2026, 2, LocalDate.of(2026, 8, 14), "CFS", "210.00");
        financial(falling, 2026, 3, MONDAY.plusDays(4), "CFS", "230.00");
        financial(steady, 2026, 2, LocalDate.of(2026, 8, 13), "OFS", "90.00");    // 직전 분기는 별도
        financial(steady, 2026, 3, MONDAY.plusDays(1), "CFS", "150.00");         // 이번 분기는 연결 → 비교 안 함
        price(falling, LocalDate.of(2026, 8, 7), 2000);
        price(falling, LocalDate.of(2026, 10, 30), 1000);
        price(falling, LocalDate.of(2026, 11, 6), 800);
        price(steady, LocalDate.of(2026, 10, 30), 5000);   // 이번 주 거래 없음
        memo(falling, "실질심사 대상 결정 확인", MONDAY.plusDays(2).atTime(9, 0));
        memo(steady, "지난주 메모", MONDAY.minusDays(5).atTime(9, 0));

        report(MONDAY.plusDays(2)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weekStart").value("2026-11-02"))
                .andExpect(jsonPath("$.data.weekEnd").value("2026-11-08"))
                .andExpect(jsonPath("$.data.inProgress").value(false))
                .andExpect(jsonPath("$.data.summary.companies").value(2))
                .andExpect(jsonPath("$.data.summary.gradesBefore.WATCH").value(2))
                .andExpect(jsonPath("$.data.summary.gradesAfter.DANGER").value(1))
                .andExpect(jsonPath("$.data.summary.downgraded").value(1))
                .andExpect(jsonPath("$.data.summary.upgraded").value(0))
                .andExpect(jsonPath("$.data.summary.events").value(1))
                .andExpect(jsonPath("$.data.summary.memos").value(1))
                .andExpect(jsonPath("$.data.companies[*].corpName").value(contains("경계전자", "하락건설")))
                .andExpect(jsonPath("$.data.companies[0].after.score").value(37))
                // 점수가 바뀐 기업만, 반영 점수가 달라진 근거만 (주가 근거는 기간만 바뀌어 빠진다)
                .andExpect(jsonPath("$.data.changes", hasSize(1)))
                .andExpect(jsonPath("$.data.changes[0].corpCode").value(falling))
                .andExpect(jsonPath("$.data.changes[0].before.grade").value("WATCH"))
                .andExpect(jsonPath("$.data.changes[0].after.score").value(65))
                .andExpect(jsonPath("$.data.changes[0].reasons[*].reasonCode")
                        .value(contains("EVENT_LISTING_REVIEW", "EVENT_CAPITAL_INCREASE")))
                .andExpect(jsonPath("$.data.changes[0].reasons[0].delta").value(35))
                .andExpect(jsonPath("$.data.changes[0].reasons[0].before").value(nullValue()))
                .andExpect(jsonPath("$.data.changes[0].reasons[1].delta").value(-5))
                .andExpect(jsonPath("$.data.changes[0].reasons[1].after").value(nullValue()))
                .andExpect(jsonPath("$.data.nearBoundary[0].corpCode").value(steady))
                .andExpect(jsonPath("$.data.nearBoundary[0].nextGrade").value("CAUTION"))
                .andExpect(jsonPath("$.data.nearBoundary[0].gap").value(3))
                .andExpect(jsonPath("$.data.events[*].event.rceptNo").value(contains("20261105000001")))
                .andExpect(jsonPath("$.data.financials", hasSize(2)))
                .andExpect(jsonPath("$.data.financials[0].debtRatio").value(230.00))
                .andExpect(jsonPath("$.data.financials[0].previousDebtRatio").value(210.00))
                .andExpect(jsonPath("$.data.financials[1].corpCode").value(steady))
                .andExpect(jsonPath("$.data.financials[1].previousDebtRatio").value(nullValue()))
                .andExpect(jsonPath("$.data.prices[?(@.corpCode == '" + falling + "')].weekChange").value(contains(-20.00)))
                .andExpect(jsonPath("$.data.prices[?(@.corpCode == '" + falling + "')].threeMonthChange")
                        .value(contains(-60.00)))
                .andExpect(jsonPath("$.data.prices[?(@.corpCode == '" + steady + "')].weekChange")
                        .value(contains(nullValue())))
                .andExpect(jsonPath("$.data.memos[*].content").value(contains("실질심사 대상 결정 확인")));
    }

    @Test
    void stockSplitIsNotShownAsACrash() throws Exception {
        String split = company("분할전자");
        assign(split);
        // 11/3(화) 1:5 액면분할: 종가 100,000 → 20,000, 시가총액 그대로. 그 뒤 실제로 10% 하락
        price(split, LocalDate.of(2026, 8, 7), 100_000, 500_000_000L);
        price(split, LocalDate.of(2026, 10, 30), 100_000, 500_000_000L);
        price(split, LocalDate.of(2026, 11, 3), 20_000, 500_000_000L);
        price(split, LocalDate.of(2026, 11, 6), 18_000, 450_000_000L);

        report(MONDAY).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.prices[?(@.corpCode == '" + split + "')].closePrice").value(contains(18000)))
                .andExpect(jsonPath("$.data.prices[?(@.corpCode == '" + split + "')].weekChange").value(contains(-10.00)))
                .andExpect(jsonPath("$.data.prices[?(@.corpCode == '" + split + "')].threeMonthChange")
                        .value(contains(-10.00)));
    }

    @Test
    void emptyPortfolioStillShowsMyMemos() throws Exception {
        long other = member();
        String otherToken = login(other);
        jdbc.update("""
                INSERT INTO company_memo (member_id, corp_code, content, created_at, updated_at)
                VALUES (?, ?, '담당 전 검토', ?, ?)
                """, other, falling, MONDAY.atTime(10, 0), MONDAY.atTime(10, 0));

        mockMvc.perform(get(URL).param("date", MONDAY.toString()).header(HttpHeaders.AUTHORIZATION,
                "Bearer " + otherToken)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.companies").value(0))
                .andExpect(jsonPath("$.data.changes", hasSize(0)))
                .andExpect(jsonPath("$.data.memos[0].corpName").value("하락건설"));
    }

    @Test
    void defaultsToLastWeekAndRejectsOutOfRange() throws Exception {
        LocalDate lastMonday = LocalDate.now().minusWeeks(1).with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY));

        mockMvc.perform(get(URL).header(HttpHeaders.AUTHORIZATION, "Bearer " + token)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.weekStart").value(lastMonday.toString()))
                .andExpect(jsonPath("$.data.inProgress").value(false));
        report(LocalDate.now()).andExpect(status().isOk()).andExpect(jsonPath("$.data.inProgress").value(true));
        report(LocalDate.now().plusWeeks(1)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        report(LocalDate.of(2019, 12, 31)).andExpect(status().isBadRequest());
    }

    private ResultActions report(LocalDate date) throws Exception {
        return mockMvc.perform(get(URL).param("date", date.toString())
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String company(String name) {
        String code = "W16%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, listing_status, is_target, updated_at)
                VALUES (?, ?, ?, 'KOSPI', 'LISTED', TRUE, NOW())
                """, code, code.substring(2), name);
        return code;
    }

    private void assign(String corp) {
        jdbc.update("INSERT INTO member_portfolio (member_id, corp_code, created_at) VALUES (?, ?, NOW())", memberId,
                corp);
    }

    private void score(String corp, LocalDate date, int total, String grade) {
        jdbc.update("""
                INSERT INTO risk_score (corp_code, base_date, total_score, grade, grade_changed, rule_version,
                    calculated_at)
                VALUES (?, ?, ?, ?, FALSE, 'v2', NOW())
                """, corp, date, total, grade);
    }

    private void reason(String corp, LocalDate date, String type, String code, String group, int score,
            boolean applied, String rceptNo, String refKey) {
        jdbc.update("""
                INSERT INTO risk_score_reason (corp_code, base_date, reason_type, reason_code, risk_group, base_score,
                    decay_factor, score, applied, ref_rcept_no, ref_key)
                VALUES (?, ?, ?, ?, ?, ?, 1.00, ?, ?, ?, ?)
                """, corp, date, type, code, group, score, score, applied, rceptNo, refKey);
    }

    private void event(String corp, String rceptNo, LocalDate date, String type, String severity, String status) {
        jdbc.update("""
                INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                """, corp, rceptNo, type, severity, date, date, status);
    }

    private void financial(String corp, int year, int quarter, LocalDate disclosed, String fsDiv, String debtRatio) {
        jdbc.update("""
                INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date,
                    is_latest, fs_div, q4_derived, debt_ratio)
                VALUES (?, ?, ?, ?, ?, TRUE, ?, FALSE, ?)
                """, corp, year, quarter, disclosed.toString().replace("-", "") + corp.substring(3) + "9", disclosed, fsDiv,
                new java.math.BigDecimal(debtRatio));
    }

    private void price(String corp, LocalDate date, long close) {
        price(corp, date, close, null);
    }

    private void price(String corp, LocalDate date, long close, Long marketCap) {
        jdbc.update("INSERT INTO stock_price_daily (corp_code, trade_date, close_price, market_cap) VALUES (?, ?, ?, ?)",
                corp, date, close, marketCap);
    }

    private void memo(String corp, String content, java.time.LocalDateTime at) {
        jdbc.update("""
                INSERT INTO company_memo (member_id, corp_code, content, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?)
                """, memberId, corp, content, at, at);
    }

    private long member() {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES ('USER', 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """);
        return jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    }

    private String login(long member) throws Exception {
        String response = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + member + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(response, "$.data.accessToken");
    }
}
