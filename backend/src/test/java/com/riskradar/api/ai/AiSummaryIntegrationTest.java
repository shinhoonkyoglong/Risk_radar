package com.riskradar.api.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasSize;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * AI 리스크 요약 (F217, docs/service-design.md 5-6). AI 호출은 Mock으로 바꾼다 (비용·네트워크 없이).
 * 테스트마다 새 회원과 A17로 시작하는 새 기업을 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AiSummaryIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final LocalDate BASE = LocalDate.of(2026, 12, 1);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @MockitoBean
    AiSummaryClient client;

    long memberId;
    String token;

    @BeforeEach
    void login() throws Exception {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES ('USER', 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """);
        memberId = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + memberId + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        token = JsonPath.read(body, "$.data.accessToken");
    }

    /** 다른 테스트가 대상 기업 수를 세므로 남기지 않는다 */
    @AfterEach
    void cleanUp() {
        for (String table : List.of("company", "company_risk_latest", "risk_score_reason", "risk_event",
                "disclosure_staging", "financial_ratio", "company_memo", "company_ai_summary")) {
            jdbc.update("DELETE FROM " + table + " WHERE corp_code LIKE 'A17%'");
        }
    }

    @Test
    void createsOnceAndReusesForTheSameBaseDate() throws Exception {
        String corp = scoredCompany("요약건설", 45, "CAUTION");
        reason(corp, "FINANCIAL", "DEBT_RATIO_OVER", "LEVERAGE", 15, true, null, "312.50", "200.00", "2026Q3");
        String rceptNo = "20261102" + corp.substring(3) + "1";   // 14자리
        reason(corp, "EVENT", "EVENT_CAPITAL_INCREASE", "CAPITAL_INCREASE", 20, true, rceptNo, null, null, null);
        event(corp, rceptNo, LocalDate.of(2026, 11, 2), "CAPITAL_INCREASE", "유상증자결정(제3자배정)");
        financial(corp, 2026, 3, "312.50");
        jdbc.update("INSERT INTO company_memo (member_id, corp_code, content, created_at, updated_at)"
                + " VALUES (?, ?, '담당자 비밀 메모', NOW(), NOW())", memberId, corp);
        when(client.complete(anyString(), anyString())).thenReturn(new AiSummaryClient.Completion(
                "- 유상증자 결정 공시로 20점이 반영됨\n\n- 부채비율 312.5%로 기준을 넘음\n", "gpt-5-mini", 3000L, 120L));

        // 만들기 전 조회는 null이고 AI를 부르지 않는다
        summary(fetch(corp)).andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());
        verify(client, never()).complete(anyString(), anyString());

        summary(create(corp)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseDate").value(BASE.toString()))
                .andExpect(jsonPath("$.data.lines", contains("유상증자 결정 공시로 20점이 반영됨", "부채비율 312.5%로 기준을 넘음")))
                .andExpect(jsonPath("$.data.evidence", hasSize(1)))
                .andExpect(jsonPath("$.data.evidence[0].rceptNo").value(rceptNo))
                .andExpect(jsonPath("$.data.evidence[0].title").value("유상증자결정(제3자배정)"))
                .andExpect(jsonPath("$.data.model").value("gpt-5-mini"));

        // 다시 만들기·조회는 저장된 것을 준다 (다른 회원도)
        summary(create(corp)).andExpect(status().isOk()).andExpect(jsonPath("$.data.lines", hasSize(2)));
        summary(fetch(corp)).andExpect(status().isOk()).andExpect(jsonPath("$.data.lines", hasSize(2)));
        ArgumentCaptor<String> prompt = ArgumentCaptor.forClass(String.class);
        verify(client, times(1)).complete(anyString(), prompt.capture());

        assertThat(prompt.getValue())
                .contains("요약건설", "총점 45점, 등급 주의", "부채비율 312.5% (기준 200% 초과) (2026Q3): 15점, 총점에 반영",
                        "유상증자 결정 공시", "2026-11-02 유상증자 결정 (심각도 보통): 유상증자결정(제3자배정)",
                        "2026년 3분기(연결)", "부채비율 312.5%")
                .doesNotContain("비밀 메모");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM company_ai_summary WHERE corp_code = ?", Long.class, corp))
                .isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE member_id = ? AND action = 'AI_SUMMARY_CREATE'"
                + " AND target_id = ?", Long.class, memberId, corp)).isEqualTo(2);
    }

    @Test
    void newBaseDateMakesANewSummary() throws Exception {
        String corp = scoredCompany("기준일전자", 25, "WATCH");
        when(client.complete(anyString(), anyString()))
                .thenReturn(new AiSummaryClient.Completion("- 첫 요약", "gpt-5-mini", 1L, 1L))
                .thenReturn(new AiSummaryClient.Completion("- 새 요약", "gpt-5-mini", 1L, 1L));
        summary(create(corp)).andExpect(jsonPath("$.data.lines[0]").value("첫 요약"));

        jdbc.update("UPDATE company_risk_latest SET base_date = ? WHERE corp_code = ?", BASE.plusDays(1), corp);
        summary(create(corp)).andExpect(jsonPath("$.data.lines[0]").value("새 요약"))
                .andExpect(jsonPath("$.data.baseDate").value(BASE.plusDays(1).toString()));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM company_ai_summary WHERE corp_code = ?", Long.class, corp))
                .isEqualTo(2);
    }

    @Test
    void unscoredCompanyIsNotReady() throws Exception {
        String corp = company("미계산제약");
        summary(create(corp)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("AI_SUMMARY_NOT_READY"));
        summary(fetch(corp)).andExpect(status().isOk()).andExpect(jsonPath("$.data").doesNotExist());
        verify(client, never()).complete(anyString(), anyString());
    }

    @Test
    void failuresAreNotStored() throws Exception {
        String corp = scoredCompany("실패화학", 10, "NORMAL");
        when(client.complete(anyString(), anyString())).thenThrow(new BusinessException(ErrorCode.AI_NOT_CONFIGURED));
        summary(create(corp)).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.error.code").value("AI_NOT_CONFIGURED"));

        doReturn(new AiSummaryClient.Completion("  " + System.lineSeparator() + " ", "gpt-5-mini", 1L, 0L))
                .when(client).complete(anyString(), anyString());
        summary(create(corp)).andExpect(status().isBadGateway())
                .andExpect(jsonPath("$.error.code").value("AI_SUMMARY_FAILED"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM company_ai_summary WHERE corp_code = ?", Long.class, corp))
                .isZero();
    }

    @Test
    void nonTargetCompanyIsNotFound() throws Exception {
        String corp = company("비대상");
        jdbc.update("UPDATE company SET is_target = FALSE WHERE corp_code = ?", corp);
        summary(create(corp)).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMPANY_NOT_FOUND"));
    }

    @Test
    void smallAmountsKeepOneDecimalInEok() {
        assertThat(AiSummaryPrompt.eok(new BigDecimal("1545000000"))).isEqualTo("15.5억원");
        assertThat(AiSummaryPrompt.eok(new BigDecimal("-618000000"))).isEqualTo("-6.2억원");
        assertThat(AiSummaryPrompt.eok(new BigDecimal("1000000000"))).isEqualTo("10억원");
        assertThat(AiSummaryPrompt.eok(new BigDecimal("463500000000"))).isEqualTo("4635억원");
        assertThat(AiSummaryPrompt.eok(null)).isEqualTo("-");
    }

    @Test
    void linesKeepOnlyBulletsWhenPresent() {
        assertThat(AiSummaryPrompt.lines("요약입니다.\n- 하나\n• 둘\n-\n")).containsExactly("하나", "둘");
        assertThat(AiSummaryPrompt.lines("하나\n\n둘")).containsExactly("하나", "둘");
        assertThat(AiSummaryPrompt.lines(null)).isEmpty();
    }

    // ---------- helpers ----------

    private ResultActions summary(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder fetch(String corp) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url(corp));
    }

    private static org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder create(String corp) {
        return org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url(corp));
    }

    private static String url(String corp) {
        return "/api/companies/" + corp + "/ai-summary";
    }

    private String company(String name) {
        String corp = "A17%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, listing_status, is_target, updated_at)
                VALUES (?, ?, ?, 'KOSPI', 'LISTED', TRUE, NOW())
                """, corp, "7" + corp.substring(3), name);
        return corp;
    }

    private String scoredCompany(String name, int score, String grade) {
        String corp = company(name);
        jdbc.update("""
                INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, updated_at)
                VALUES (?, ?, ?, ?, NOW())
                """, corp, BASE, score, grade);
        return corp;
    }

    private void reason(String corp, String type, String code, String group, int score, boolean applied,
            String rceptNo, String measured, String threshold, String refKey) {
        jdbc.update("""
                INSERT INTO risk_score_reason (corp_code, base_date, reason_type, reason_code, risk_group, measured_value,
                    threshold_value, base_score, decay_factor, score, applied, ref_rcept_no, ref_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 1.00, ?, ?, ?, ?)
                """, corp, BASE, type, code, group, measured == null ? null : new BigDecimal(measured),
                threshold == null ? null : new BigDecimal(threshold), score, score, applied, rceptNo, refKey);
    }

    private void event(String corp, String rceptNo, LocalDate date, String type, String title) {
        jdbc.update("""
                INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                                rcept_date, collected_at, classified_at)
                VALUES (?, ?, ?, ?, '테스트', FALSE, ?, NOW(), NOW())
                """, rceptNo, corp, title, title, date);
        jdbc.update("""
                INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                                        created_at, updated_at)
                VALUES (?, ?, ?, 'MEDIUM', ?, ?, 'ACTIVE', NOW(), NOW())
                """, corp, rceptNo, type, date, date);
    }

    private void financial(String corp, int year, int quarter, String debtRatio) {
        jdbc.update("""
                INSERT INTO financial_ratio (corp_code, fiscal_year, quarter, source_rcept_no, disclosed_date, is_latest,
                                             fs_div, q4_derived, revenue, operating_income, debt_ratio)
                VALUES (?, ?, ?, ?, ?, TRUE, 'CFS', FALSE, 120000000000, -3000000000, ?)
                """, corp, year, quarter, "20261114" + corp.substring(3) + "8", LocalDate.of(year, 11, 14),
                new BigDecimal(debtRatio));
    }
}
