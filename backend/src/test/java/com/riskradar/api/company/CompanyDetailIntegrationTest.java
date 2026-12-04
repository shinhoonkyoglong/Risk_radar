package com.riskradar.api.company;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;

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

/** 기업 상세·추이(F209)를 실제 MySQL로 확인한다. 테스트마다 다른 기업코드(D로 시작)를 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CompanyDetailIntegrationTest {

    private static final LocalDate BASE = LocalDate.of(2026, 12, 1);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    String token;

    @BeforeEach
    void login() throws Exception {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES ('USER', 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """);
        Long memberId = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + memberId + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        token = JsonPath.read(body, "$.data.accessToken");
    }

    @Test
    void reasonsComeFromLatestBaseDateAppliedFirst() throws Exception {
        String corp = company("D0000001", true, null);
        latestScore(corp, 25);
        event(corp, "20260502900101", "EMBEZZLEMENT", "ACTIVE", LocalDate.of(2026, 5, 2), "횡령ㆍ배임혐의발생");
        reason(corp, BASE, "EVENT_CAPITAL_INCREASE", 30, false, null);
        reason(corp, BASE, "EVENT_EMBEZZLEMENT", 13, true, "20260502900101");
        // 점수 엔진이 먼저 추가한, 이 코드에는 없는 근거 코드
        reason(corp, BASE, "SOMETHING_NEW", 20, true, null);
        reason(corp, BASE.minusDays(1), "DEBT_RATIO_OVER", 15, true, null);   // 지난 기준일

        detail(corp).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.company.corpCode").value(corp))
                .andExpect(jsonPath("$.data.company.totalScore").value(25))
                .andExpect(jsonPath("$.data.reasons[*].reasonCode").value(
                        org.hamcrest.Matchers.contains("SOMETHING_NEW", "EVENT_EMBEZZLEMENT", "EVENT_CAPITAL_INCREASE")))
                .andExpect(jsonPath("$.data.reasons[1].eventDate").value("2026-05-02"))
                .andExpect(jsonPath("$.data.reasons[0].eventDate").doesNotExist());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = 'COMPANY_VIEW' AND target_id = ?",
                Integer.class, corp)).isEqualTo(1);
    }

    @Test
    void companyWithoutAnyDataReturnsEmptyLists() throws Exception {
        String corp = company("D0000002", true, null);

        detail(corp).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.company.grade").doesNotExist())
                .andExpect(jsonPath("$.data.reasons").isEmpty())
                .andExpect(jsonPath("$.data.financials").isEmpty())
                .andExpect(jsonPath("$.data.auditOpinions").isEmpty())
                .andExpect(jsonPath("$.data.events").isEmpty());
    }

    @Test
    void financialsUseLatestVersionAndCompareSameStatementKindOnly() throws Exception {
        String corp = company("D0000003", true, null);
        financial(corp, 2025, 1, "CFS", 100, 50, true);
        financial(corp, 2025, 2, "CFS", 100, -10, true);   // 전년 영업손실 → 증감률 없음
        financial(corp, 2025, 3, "OFS", 100, 50, true);    // 전년은 별도 → 비교 안 함
        financial(corp, 2026, 1, "CFS", 999, 999, false);  // 정정 전 버전
        financial(corp, 2026, 1, "CFS", 80, 60, true);
        financial(corp, 2026, 2, "CFS", 150, 20, true);
        financial(corp, 2026, 3, "CFS", 150, 20, true);

        String body = body(detail(corp));

        assertThat(JsonPath.<List<Integer>>read(body, "$.data.financials[*].quarter")).containsExactly(3, 2, 1, 3, 2, 1);
        assertThat(JsonPath.<Object>read(body, "$.data.financials[0].revenueYoy")).isNull();
        assertThat(JsonPath.<Double>read(body, "$.data.financials[1].revenueYoy")).isEqualTo(50.0);
        assertThat(JsonPath.<Object>read(body, "$.data.financials[1].operatingIncomeYoy")).isNull();
        assertThat(JsonPath.<Double>read(body, "$.data.financials[2].revenueYoy")).isEqualTo(-20.0);
        assertThat(JsonPath.<Double>read(body, "$.data.financials[2].operatingIncomeYoy")).isEqualTo(20.0);
    }

    @Test
    void timelineHidesReplacedAndUnreviewedEvents() throws Exception {
        String corp = company("D0000004", true, null);
        event(corp, "20260101900401", "CAPITAL_INCREASE", "CORRECTED", LocalDate.of(2026, 1, 1), "주요사항보고서(유상증자결정)");
        event(corp, "20260105900402", "CAPITAL_INCREASE", "ACTIVE", LocalDate.of(2026, 1, 1), "[기재정정]주요사항보고서(유상증자결정)");
        event(corp, "20260201900403", "CONVERTIBLE_BOND", "WITHDRAWN", LocalDate.of(2026, 2, 1), "주요사항보고서(전환사채권발행결정)");
        event(corp, "20260301900404", "TRADING_HALT", "NEEDS_REVIEW", LocalDate.of(2026, 3, 1), "주권매매거래정지");

        String body = body(detail(corp));

        assertThat(JsonPath.<List<String>>read(body, "$.data.events[*].rceptNo"))
                .containsExactly("20260201900403", "20260105900402");
        assertThat(JsonPath.<String>read(body, "$.data.events[0].status")).isEqualTo("WITHDRAWN");
        assertThat(JsonPath.<String>read(body, "$.data.events[1].title")).startsWith("[기재정정]");
    }

    @Test
    void trendEndsAtDelistedDate() throws Exception {
        LocalDate delisted = LocalDate.of(2024, 6, 28);
        String corp = company("D0000005", true, delisted);
        score(corp, delisted.minusDays(1), 70);
        score(corp, delisted.minusDays(10), 30);
        score(corp, delisted.minusMonths(2), 10);   // 기간 밖
        jdbc.update("INSERT INTO stock_price_daily (corp_code, trade_date, close_price) VALUES (?, ?, 1500)", corp,
                delisted.minusDays(3));

        String body = body(trend(corp, 1));

        assertThat(JsonPath.<String>read(body, "$.data.to")).isEqualTo("2024-06-28");
        assertThat(JsonPath.<List<Integer>>read(body, "$.data.scores[*].score")).containsExactly(30, 70);
        assertThat(JsonPath.<List<Integer>>read(body, "$.data.prices[*].closePrice")).containsExactly(1500);
    }

    @Test
    void rejectsUnknownOrNonTargetCompanyAndBadMonths() throws Exception {
        String notTarget = company("D0000006", false, null);
        String target = company("D0000007", true, null);

        for (String corp : List.of(notTarget, "D9999999")) {
            detail(corp).andExpect(status().isNotFound()).andExpect(jsonPath("$.error.code").value("COMPANY_NOT_FOUND"));
            trend(corp, 3).andExpect(status().isNotFound());
        }
        trend(target, 0).andExpect(status().isBadRequest());
        trend(target, 85).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/companies/" + target)).andExpect(status().isUnauthorized());
    }

    // ---------- helpers ----------

    private ResultActions detail(String corp) throws Exception {
        return mockMvc.perform(get("/api/companies/" + corp).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private ResultActions trend(String corp, int months) throws Exception {
        return mockMvc.perform(get("/api/companies/" + corp + "/trend").param("months", String.valueOf(months))
                .header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static String body(ResultActions actions) throws Exception {
        return actions.andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private String company(String corp, boolean target, LocalDate delisted) {
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, listing_status, delisted_date, is_target, updated_at)
                VALUES (?, ?, ?, 'KOSDAQ', ?, ?, ?, NOW())
                """, corp, "8" + corp.substring(3), "상세" + corp, delisted == null ? "LISTED" : "DELISTED", delisted, target);
        return corp;
    }

    private void latestScore(String corp, int score) {
        jdbc.update("""
                INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, updated_at)
                VALUES (?, ?, ?, 'WATCH', NOW())
                """, corp, BASE, score);
    }

    private void score(String corp, LocalDate date, int score) {
        jdbc.update("""
                INSERT INTO risk_score (corp_code, base_date, total_score, grade, grade_changed, rule_version, calculated_at)
                VALUES (?, ?, ?, 'WATCH', FALSE, 'test', NOW())
                """, corp, date, score);
    }

    private void reason(String corp, LocalDate date, String code, int score, boolean applied, String rceptNo) {
        jdbc.update("""
                INSERT INTO risk_score_reason (corp_code, base_date, reason_type, reason_code, risk_group, base_score, score,
                                               applied, ref_rcept_no)
                VALUES (?, ?, 'EVENT', ?, 'TEST', ?, ?, ?, ?)
                """, corp, date, code, score, score, applied, rceptNo);
    }

    private void event(String corp, String rceptNo, String type, String status, LocalDate eventDate, String title) {
        LocalDate disclosed = LocalDate.parse(rceptNo.substring(0, 8), java.time.format.DateTimeFormatter.BASIC_ISO_DATE);
        jdbc.update("""
                INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                                rcept_date, collected_at, classified_at)
                VALUES (?, ?, ?, ?, '테스트', FALSE, ?, NOW(), NOW())
                """, rceptNo, corp, title, title, disclosed);
        jdbc.update("""
                INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                                        created_at, updated_at)
                VALUES (?, ?, ?, 'MEDIUM', ?, ?, ?, NOW(), NOW())
                """, corp, rceptNo, type, eventDate, disclosed, status);
    }

    private void financial(String corp, int year, int quarter, String fsDiv, long revenue, long operating, boolean latest) {
        String rceptNo = "%d%02d15%d00000".formatted(year, quarter * 3, latest ? 8 : 7);
        jdbc.update("""
                INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest,
                                             fs_div, q4_derived, revenue, operating_income)
                VALUES (?, ?, ?, ?, ?, ?, ?, FALSE, ?, ?)
                """, corp, year, quarter, rceptNo, LocalDate.of(year, quarter * 3, 15), latest, fsDiv, revenue, operating);
    }
}
