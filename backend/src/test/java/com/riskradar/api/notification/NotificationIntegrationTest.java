package com.riskradar.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;
import com.riskradar.common.classification.EventClassificationService;
import com.riskradar.common.event.RiskScoreCalculatedEvent;
import com.riskradar.pipeline.batch.PipelineJobConfig;
import com.riskradar.pipeline.batch.PipelineJobRunner;
import com.riskradar.pipeline.score.ScoreRules;

/** 알림 생성(합의서 8장)과 알림 API(F211)를 실제 MySQL로 확인한다. 테스트마다 새 회원·새 기업을 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class NotificationIntegrationTest {

    private static final String URL = "/api/notifications";
    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    ApplicationEventPublisher publisher;

    @Autowired
    EventClassificationService classifier;

    @Autowired
    PipelineJobRunner jobRunner;

    long memberId;
    String corp;

    @BeforeEach
    void memberWithCompany() {
        corp = "N21%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, listing_status, is_target, updated_at)
                VALUES (?, ?, '알림전자', 'KOSPI', 'LISTED', TRUE, NOW())
                """, corp, corp.substring(2));
        memberId = member();
        assign(memberId, TODAY.minusDays(10).atStartOfDay());
    }

    /** 다른 테스트가 대상 기업 수를 세므로 남기지 않는다 */
    @AfterEach
    void cleanUp() {
        for (String table : List.of("company", "risk_score", "risk_score_reason", "company_risk_latest", "risk_event",
                "disclosure_staging", "member_portfolio")) {
            jdbc.update("DELETE FROM " + table + " WHERE corp_code = ?", corp);
        }
    }

    @Test
    void scoreJobNotifiesOwnersOfDowngradedCompanyOnce() {
        score(TODAY.minusDays(1), "NORMAL", null);
        event(TODAY.minusDays(9), "REHABILITATION", "CRITICAL", "ACTIVE", null);   // 50점 → 주의. 9일 전 공시라 이벤트 알림은 없음

        assertThat(jobRunner.run(PipelineJobConfig.RISK_SCORE, TODAY, TODAY)).isTrue();
        assertThat(jobRunner.run(PipelineJobConfig.RISK_SCORE, TODAY, TODAY)).isTrue();

        assertThat(titles(memberId)).containsExactly("알림전자 등급 하락: 정상 → 주의");
    }

    @Test
    void gradeDownSkipsUpgradesDisabledMembersAndLaterOwners() {
        long disabled = member();
        assign(disabled, TODAY.minusDays(10).atStartOfDay());
        setting(disabled, false, false);
        long later = member();
        assign(later, TODAY.atStartOfDay());
        score(TODAY.minusDays(1), "DANGER", "WATCH");
        score(TODAY, "CAUTION", "DANGER");   // 개선

        publisher.publishEvent(new RiskScoreCalculatedEvent(TODAY.minusDays(1), 1));
        publisher.publishEvent(new RiskScoreCalculatedEvent(TODAY, 1));

        assertThat(titles(memberId)).containsExactly("알림전자 등급 하락: 관심 → 위험");
        assertThat(titles(disabled)).isEmpty();
        assertThat(titles(later)).isEmpty();
    }

    @Test
    void classifyingNotifiesCriticalToAllAndHighOnlyToThoseWhoTurnedItOn() {
        long high = member();
        assign(high, TODAY.minusDays(10).atStartOfDay());
        setting(high, true, true);
        disclosure(TODAY, "회생절차개시신청");
        disclosure(TODAY, "횡령ㆍ배임혐의발생");
        disclosure(TODAY.minusDays(30), "회생절차개시신청");   // 백필된 과거 공시

        classifier.classifyPending();

        assertThat(titles(memberId)).containsExactly("알림전자 위험 이벤트: 회생·파산");
        assertThat(titles(high)).containsExactlyInAnyOrder("알림전자 위험 이벤트: 회생·파산", "알림전자 위험 이벤트: 횡령·배임");
    }

    @Test
    void scoreEventRecoversMissedRiskEventsOnly() {
        event(TODAY.minusDays(3), "DEFAULT_ON_DEBT", "CRITICAL", "ACTIVE", null);
        event(TODAY.minusDays(4), "REHABILITATION", "CRITICAL", "ACTIVE", null);
        event(TODAY, "REHABILITATION", "CRITICAL", "NEEDS_REVIEW", null);
        event(TODAY, "REHABILITATION", "CRITICAL", "ACTIVE", "20260101000001");   // 정정
        event(TODAY, "TRADING_HALT", "MEDIUM", "ACTIVE", null);
        long later = member();
        assign(later, LocalDateTime.now().plusMinutes(1));   // 이벤트가 저장된 뒤 담당
        long justTurnedOn = member();
        assign(justTurnedOn, TODAY.minusDays(10).atStartOfDay());
        event(TODAY, "EMBEZZLEMENT", "HIGH", "ACTIVE", null);
        setting(justTurnedOn, true, true);
        jdbc.update("UPDATE notification_setting SET updated_at = NOW() + INTERVAL 1 MINUTE WHERE member_id = ?", justTurnedOn);

        publisher.publishEvent(new RiskScoreCalculatedEvent(TODAY, 0));
        publisher.publishEvent(new RiskScoreCalculatedEvent(TODAY, 0));

        assertThat(titles(memberId)).containsExactly("알림전자 위험 이벤트: 부도·채무 불이행");
        assertThat(titles(justTurnedOn)).containsExactly("알림전자 위험 이벤트: 부도·채무 불이행");
        assertThat(titles(later)).isEmpty();
    }

    @Test
    void listsReadsAndDeletesOnlyOwnNotifications() throws Exception {
        long first = notification(memberId, "2026-12-01");
        long second = notification(memberId, "2026-12-02");
        long other = member();
        long others = notification(other, "2026-12-01");
        String token = login(memberId);

        perform(get(URL).param("size", "1"), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andExpect(jsonPath("$.data.content[0].id").value(second))
                .andExpect(jsonPath("$.data.content[0].type").value("GRADE_DOWN"))
                .andExpect(jsonPath("$.data.content[0].read").value(false));
        unread(token, 2);

        perform(patch(URL + "/" + first + "/read"), token).andExpect(status().isOk());
        perform(patch(URL + "/" + first + "/read"), token).andExpect(status().isOk());
        unread(token, 1);

        perform(patch(URL + "/" + others + "/read"), token).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("NOTIFICATION_NOT_FOUND"));
        perform(get(URL).param("size", "0"), token).andExpect(status().isBadRequest());
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());

        perform(delete("/api/members/me"), token).andExpect(status().isOk());
        assertThat(titles(memberId)).isEmpty();
        assertThat(titles(other)).hasSize(1);
    }

    private void unread(String token, int count) throws Exception {
        perform(get(URL + "/unread-count"), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.count").value(count));
    }

    private long member() {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES ('USER', 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """);
        return jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    }

    private void assign(long member, LocalDateTime at) {
        jdbc.update("INSERT INTO member_portfolio (member_id, corp_code, created_at) VALUES (?, ?, ?)", member, corp, at);
    }

    private void setting(long member, boolean gradeDown, boolean high) {
        jdbc.update("INSERT INTO notification_setting VALUES (?, ?, ?, NOW() - INTERVAL 1 DAY)", member, gradeDown, high);
    }

    private void score(LocalDate date, String grade, String prev) {
        jdbc.update("""
                INSERT INTO risk_score (corp_code, base_date, total_score, grade, prev_grade, grade_changed, rule_version, calculated_at)
                VALUES (?, ?, 0, ?, ?, ?, ?, NOW())
                """, corp, date, grade, prev, prev != null, ScoreRules.VERSION);
    }

    private String rceptNo(LocalDate date) {
        return date.format(DateTimeFormatter.BASIC_ISO_DATE) + "21%04d".formatted(SEQ.incrementAndGet());
    }

    private void event(LocalDate date, String type, String severity, String status, String origin) {
        jdbc.update("""
                INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                    origin_rcept_no, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, NOW(), NOW())
                """, corp, rceptNo(date), type, severity, date, date, status, origin);
    }

    private void disclosure(LocalDate date, String title) {
        jdbc.update("""
                INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                    rcept_date, collected_at)
                VALUES (?, ?, ?, ?, '알림전자', FALSE, ?, NOW())
                """, rceptNo(date), corp, title, title, date);
    }

    private long notification(long member, String refKey) {
        jdbc.update("""
                INSERT INTO notification (member_id, type, corp_code, ref_key, title, created_at)
                VALUES (?, 'GRADE_DOWN', ?, ?, '알림전자 등급 하락', ?)
                """, member, corp, refKey, refKey + " 08:10:00");
        return jdbc.queryForObject("SELECT MAX(id) FROM notification", Long.class);
    }

    private List<String> titles(long member) {
        return jdbc.queryForList("SELECT title FROM notification WHERE member_id = ? ORDER BY id", String.class, member);
    }

    private String login(long member) throws Exception {
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + member + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.data.accessToken");
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
