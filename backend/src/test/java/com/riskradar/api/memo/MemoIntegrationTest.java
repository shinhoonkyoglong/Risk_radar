package com.riskradar.api.memo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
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

/** 기업 메모 API (F215, docs/service-design.md 5-4)를 실제 MySQL과 보안 필터로 확인한다. 테스트마다 새 회원·새 기업을 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class MemoIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    String corp;
    long memberId;
    String token;

    @BeforeEach
    void memberAndCompany() throws Exception {
        corp = company(true);
        memberId = member();
        token = login(memberId);
    }

    /** 다른 테스트가 대상 기업 수를 세므로 남기지 않는다 */
    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM company_memo WHERE corp_code LIKE 'M15%'");
        jdbc.update("DELETE FROM company WHERE corp_code LIKE 'M15%'");
    }

    @Test
    void writeEditAndDeleteOwnMemo() throws Exception {
        long first = create(token, corp, "  1차 확인: 유동성 문제 없음  ");
        long second = create(token, corp, "전환사채 발행 공시 확인 필요");

        // 최근 작성부터, 앞뒤 공백은 지우고 저장
        perform(get(memos(corp)), token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.content[0].id").value(second))
                .andExpect(jsonPath("$.data.content[1].content").value("1차 확인: 유동성 문제 없음"))
                .andExpect(jsonPath("$.data.content[1].corpCode").value(corp));

        perform(put("/api/memos/" + first).contentType(MediaType.APPLICATION_JSON).content(body("담당 심사역 통화 완료")),
                token).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(first))
                .andExpect(jsonPath("$.data.content").value("담당 심사역 통화 완료"));

        perform(delete("/api/memos/" + second), token).andExpect(status().isOk());

        assertThat(jdbc.queryForList("SELECT content FROM company_memo WHERE member_id = ?", String.class, memberId))
                .containsExactly("담당 심사역 통화 완료");
    }

    @Test
    void otherMembersMemosAreHiddenAndUntouchable() throws Exception {
        long mine = create(token, corp, "내 메모");
        String other = login(member());

        perform(get(memos(corp)), other).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        perform(put("/api/memos/" + mine).contentType(MediaType.APPLICATION_JSON).content(body("가로채기")), other)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("MEMO_NOT_FOUND"));
        perform(delete("/api/memos/" + mine), other).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("MEMO_NOT_FOUND"));
        perform(delete("/api/memos/" + (mine + 100000)), token).andExpect(status().isNotFound());

        assertThat(jdbc.queryForObject("SELECT content FROM company_memo WHERE id = ?", String.class, mine))
                .isEqualTo("내 메모");
    }

    @Test
    void rejectsBlankTooLongAndNonTargetCompany() throws Exception {
        String max = "가".repeat(MemoService.MAX_LENGTH);

        perform(post(memos(corp)).contentType(MediaType.APPLICATION_JSON).content(body("   ")), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        perform(post(memos(corp)).contentType(MediaType.APPLICATION_JSON).content("{}"), token)
                .andExpect(status().isBadRequest());
        perform(post(memos(corp)).contentType(MediaType.APPLICATION_JSON).content(body(max + "가")), token)
                .andExpect(status().isBadRequest());
        create(token, corp, max);

        String nonTarget = company(false);
        perform(post(memos(nonTarget)).contentType(MediaType.APPLICATION_JSON).content(body("메모")), token)
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMPANY_NOT_FOUND"));
        perform(get(memos(nonTarget)), token).andExpect(status().isNotFound());
        perform(get(memos(corp)).param("size", "101"), token).andExpect(status().isBadRequest());
    }

    @Test
    void changesAreAuditedWithoutContent() throws Exception {
        long id = create(token, corp, "감사 로그 확인");
        perform(delete("/api/memos/" + id), token).andExpect(status().isOk());

        List<Map<String, Object>> logs = jdbc.queryForList(
                "SELECT action, target_id FROM audit_log WHERE member_id = ? AND action LIKE 'MEMO_%' ORDER BY id",
                memberId);
        assertThat(logs).extracting(row -> row.get("action"), row -> row.get("target_id"))
                .containsExactly(org.assertj.core.groups.Tuple.tuple("MEMO_CREATE", corp),
                        org.assertj.core.groups.Tuple.tuple("MEMO_DELETE", String.valueOf(id)));
    }

    @Test
    void withdrawalDeletesMemos() throws Exception {
        create(token, corp, "탈퇴하면 지워질 메모");

        perform(delete("/api/members/me"), token).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM company_memo WHERE member_id = ?", Integer.class,
                memberId)).isZero();
    }

    private long create(String bearer, String corpCode, String content) throws Exception {
        String response = perform(post(memos(corpCode)).contentType(MediaType.APPLICATION_JSON).content(body(content)),
                bearer).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
        return ((Number) JsonPath.read(response, "$.data.id")).longValue();
    }

    private String company(boolean target) {
        String code = "M15%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, listing_status, is_target, updated_at)
                VALUES (?, ?, '메모전자', 'KOSPI', 'LISTED', ?, NOW())
                """, code, code.substring(2), target);
        return code;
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

    private ResultActions perform(MockHttpServletRequestBuilder request, String bearer) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + bearer));
    }

    private static String memos(String corpCode) {
        return "/api/companies/" + corpCode + "/memos";
    }

    /** 테스트 내용에는 따옴표·역슬래시만 이스케이프하면 된다 */
    private static String body(String content) {
        return "{\"content\":\"" + content.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
    }
}
