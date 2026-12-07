package com.riskradar.admin.rule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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

/**
 * 분류 규칙 관리·검수·재분류 (F214)를 실제 MySQL로 확인한다.
 * 다른 테스트와 DB를 같이 쓰므로 만든 규칙은 끝나면 지우고, 공시는 테스트마다 다른 기업코드로 넣는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ClassificationAdminIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    /** 미리 보기가 최근 365일을 보므로 오늘 근처 날짜를 쓴다 */
    private static final LocalDate DAY = LocalDate.now().minusDays(10);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    String admin;
    long adminId;
    String corp;

    @BeforeEach
    void adminAndCompany() throws Exception {
        adminId = member("ADMIN");
        admin = login(adminId);
        corp = "R%07d".formatted(SEQ.incrementAndGet() + 100);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM event_review WHERE rcept_no IN (SELECT rcept_no FROM disclosure_staging WHERE corp_code = ?)",
                corp);
        jdbc.update("DELETE FROM risk_event WHERE corp_code = ?", corp);
        jdbc.update("DELETE FROM disclosure_staging WHERE corp_code = ?", corp);
        jdbc.update("DELETE FROM classification_rule WHERE name LIKE '테스트규칙%'");
    }

    @Test
    void createsNormalizedRuleListsItAndUpdatesIt() throws Exception {
        String created = body(perform(post("/api/admin/rules"), admin, rule("테스트규칙 추가", "[\"횡령 ㆍ 배임\", \"횡령·배임\", \" \"]",
                "[\"종속 회사\"]", 77, true)).andExpect(status().isOk()));
        long id = ((Number) JsonPath.read(created, "$.data.id")).longValue();

        assertThat(JsonPath.<List<String>>read(created, "$.data.includeKeywords")).containsExactly("횡령배임");
        assertThat(JsonPath.<List<String>>read(created, "$.data.excludeKeywords")).containsExactly("종속회사");
        assertThat(jdbc.queryForObject("SELECT updated_by FROM classification_rule WHERE id = ?", Long.class, id))
                .isEqualTo(adminId);

        String list = body(perform(get("/api/admin/rules"), admin, null).andExpect(status().isOk()));
        List<Integer> priorities = JsonPath.read(list, "$.data[*].priority");
        assertThat(priorities).isSortedAccordingTo((a, b) -> b - a);
        assertThat(JsonPath.<List<Object>>read(list, "$.data[?(@.id == " + id + ")]")).hasSize(1);

        perform(put("/api/admin/rules/" + id), admin, rule("테스트규칙 끔", "[\"횡령\"]", null, 10, false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false))
                .andExpect(jsonPath("$.data.excludeKeywords.length()").value(0));
        perform(put("/api/admin/rules/999999"), admin, rule("테스트규칙", "[\"횡령\"]", null, 10, true))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("CLASSIFICATION_RULE_NOT_FOUND"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE member_id = ? AND action = 'ADMIN_RULE_UPDATE'",
                Integer.class, adminId)).isEqualTo(2);
    }

    @Test
    void rejectsBadRulesAndNonAdmins() throws Exception {
        perform(post("/api/admin/rules"), admin, rule("테스트규칙", "[\" ·\"]", null, 10, true))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        perform(post("/api/admin/rules"), admin, rule("테스트규칙", "[\"횡령\"]", null, 1001, true))
                .andExpect(status().isBadRequest());
        perform(post("/api/admin/rules"), admin, rule(" ", "[\"횡령\"]", null, 10, true))
                .andExpect(status().isBadRequest());
        perform(post("/api/admin/rules"), admin, """
                {"name":"테스트규칙","includeKeywords":["횡령"],"filerCondition":"ANY","eventType":"없는유형",
                 "severity":"HIGH","priority":10,"enabled":true}""").andExpect(status().isBadRequest());

        String user = login(member("USER"));
        perform(get("/api/admin/rules"), user, null).andExpect(status().isForbidden());
        perform(post("/api/admin/reclassify"), user, "{\"from\":\"2026-01-01\",\"to\":\"2026-01-02\"}")
                .andExpect(status().isForbidden());
    }

    @Test
    void previewShowsMatchingRecentDisclosuresWithoutSaving() throws Exception {
        String hit = disclosure(DAY, "테스트특이사건 발생", false);
        disclosure(DAY, "테스트특이사건 발생(종속회사)", false);                // 제외 키워드
        disclosure(DAY, "기타주요경영사항(테스트특이사건 발생 철회)", false);  // 철회 공시는 분류기가 따로 처리
        disclosure(DAY.minusDays(400), "테스트특이사건 발생", false);          // 365일 밖
        Integer before = jdbc.queryForObject("SELECT COUNT(*) FROM classification_rule", Integer.class);

        String body = body(perform(post("/api/admin/rules/preview"), admin,
                rule("테스트규칙 미리보기", "[\"테스트특이사건\"]", "[\"종속회사\"]", 10, true)).andExpect(status().isOk()));

        assertThat(JsonPath.<Integer>read(body, "$.data.matched")).isEqualTo(1);
        assertThat(JsonPath.<List<String>>read(body, "$.data.samples[*].rceptNo")).containsExactly(hit);
        assertThat(JsonPath.<String>read(body, "$.data.samples[0].title")).isEqualTo("테스트특이사건 발생");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM classification_rule", Integer.class)).isEqualTo(before);
    }

    @Test
    void reviewDecisionsSurviveReclassify() throws Exception {
        LocalDate day = LocalDate.of(2025, 6, 2);
        String orphanCorrection = disclosure(day, "[기재정정]횡령ㆍ배임혐의발생", false);
        String orphanCorrection2 = disclosure(day, "[기재정정]주요사항보고서(유상증자결정)", false);
        String orphanWithdrawal = disclosure(day, "기타주요경영사항(유상증자결정철회)", false);
        reclassify(day, day);
        assertThat(eventStatus(orphanCorrection)).isEqualTo("NEEDS_REVIEW");
        assertThat(eventStatus(orphanWithdrawal)).isEqualTo("NEEDS_REVIEW");

        String list = body(perform(get("/api/admin/disclosures/needs-review").param("size", "100"), admin, null)
                .andExpect(status().isOk()));
        assertThat(JsonPath.<List<String>>read(list, "$.data.content[?(@.rceptNo == '" + orphanWithdrawal + "')].kind"))
                .containsExactly("WITHDRAWAL");
        assertThat(JsonPath.<List<String>>read(list, "$.data.content[?(@.rceptNo == '" + orphanCorrection + "')].kind"))
                .containsExactly("CORRECTION");

        review(orphanWithdrawal, "ACTIVATE").andExpect(status().isBadRequest());
        review(orphanCorrection, "ACTIVATE").andExpect(status().isOk());
        review(orphanCorrection2, "DISMISS").andExpect(status().isOk());
        review(orphanWithdrawal, "DISMISS").andExpect(status().isOk());
        review(orphanWithdrawal, "DISMISS").andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("REVIEW_EVENT_NOT_FOUND"));

        assertThat(eventStatus(orphanCorrection)).isEqualTo("ACTIVE");
        assertThat(eventStatus(orphanCorrection2)).isNull();
        assertThat(eventStatus(orphanWithdrawal)).isNull();

        // 재분류해도 결정이 유지된다
        reclassify(day, day);
        assertThat(eventStatus(orphanCorrection)).isEqualTo("ACTIVE");
        assertThat(eventStatus(orphanCorrection2)).isNull();
        assertThat(eventStatus(orphanWithdrawal)).isNull();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE member_id = ? AND action = 'ADMIN_EVENT_REVIEW'",
                Integer.class, adminId)).isEqualTo(5);
    }

    @Test
    void reclassifyValidatesPeriod() throws Exception {
        perform(post("/api/admin/reclassify"), admin, "{\"from\":\"2026-01-02\",\"to\":\"2026-01-01\"}")
                .andExpect(status().isBadRequest());
        perform(post("/api/admin/reclassify"), admin, "{\"from\":\"2025-01-01\",\"to\":\"2026-01-02\"}")
                .andExpect(status().isBadRequest());
    }

    // ---------- helpers ----------

    private void reclassify(LocalDate from, LocalDate to) throws Exception {
        perform(post("/api/admin/reclassify"), admin, "{\"from\":\"" + from + "\",\"to\":\"" + to + "\"}")
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.total").isNumber());
    }

    private ResultActions review(String rcept, String decision) throws Exception {
        return perform(post("/api/admin/disclosures/" + rcept + "/review"), admin, "{\"decision\":\"" + decision + "\"}");
    }

    private String eventStatus(String rcept) {
        return jdbc.queryForList("SELECT status FROM risk_event WHERE rcept_no = ?", String.class, rcept).stream()
                .findFirst().orElse(null);
    }

    private static String rule(String name, String include, String exclude, int priority, boolean enabled) {
        return """
                {"name":"%s","includeKeywords":%s,"excludeKeywords":%s,"filerCondition":"ANY","eventType":"EMBEZZLEMENT",
                 "severity":"HIGH","priority":%d,"enabled":%s}""".formatted(name, include, exclude, priority, enabled);
    }

    private String disclosure(LocalDate date, String title, boolean exchange) {
        String rcept = date.format(DateTimeFormatter.BASIC_ISO_DATE) + "5" + "%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name, is_exchange,
                                                rcept_date, collected_at, classified_at)
                VALUES (?, ?, ?, ?, '테스트회사', ?, ?, ?, ?)
                """, rcept, corp, title, title, exchange, date, LocalDateTime.now(), LocalDateTime.now());
        return rcept;
    }

    private long member(String role) {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES (?, 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """, role);
        return jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    }

    private String login(long member) throws Exception {
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + member + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.data.accessToken");
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token, String json) throws Exception {
        request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token);
        if (json != null) {
            request.contentType(MediaType.APPLICATION_JSON).content(json);
        }
        return mockMvc.perform(request);
    }

    private static String body(ResultActions result) throws Exception {
        return result.andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }
}
