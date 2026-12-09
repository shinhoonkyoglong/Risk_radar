package com.riskradar.auth.audit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;
import com.riskradar.auth.kakao.KakaoClient;
import com.riskradar.auth.kakao.KakaoUser;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * 감사 로그(docs/service-design.md 4장)를 실제 MySQL과 보안 필터로 확인한다.
 * 다른 테스트와 DB를 같이 쓰므로 카카오 회원번호는 3000번대를 쓰고, 회원 id로 행을 찾는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AuditLogIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    KakaoClient kakaoClient;

    @MockitoSpyBean
    AuditLogRepository auditLogRepository;

    @Test
    void loginIsRecordedWithMemberId() throws Exception {
        long memberId = memberId(kakaoLogin(3001L, "로그인기록"));

        assertThat(logsOf(memberId)).singleElement().satisfies(row -> {
            assertThat(row.get("action")).isEqualTo("LOGIN");
            assertThat(row.get("http_method")).isEqualTo("POST");
            assertThat(row.get("request_uri")).isEqualTo("/api/auth/kakao");
            assertThat(row.get("result_status")).isEqualTo(200);
        });
    }

    @Test
    void failedLoginIsRecordedWithoutMember() throws Exception {
        given(kakaoClient.fetchUser(eq("audit-bad-code"))).willThrow(new BusinessException(ErrorCode.KAKAO_AUTH_FAILED));
        long before = countNullMember("LOGIN", 401);

        mockMvc.perform(post("/api/auth/kakao").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"audit-bad-code\"}"))
                .andExpect(status().isUnauthorized());

        assertThat(countNullMember("LOGIN", 401)).isEqualTo(before + 1);
    }

    @Test
    void successAndFailureAreBothRecordedWithoutQueryString() throws Exception {
        MvcResult login = kakaoLogin(3002L, "수정기록");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token);

        mockMvc.perform(patch("/api/members/me?from=mypage").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"심사부\",\"industryGroups\":[]}"))
                .andExpect(status().isOk());
        mockMvc.perform(patch("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"\",\"industryGroups\":[]}"))
                .andExpect(status().isBadRequest());
        // 기록 대상이 아닌 조회
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());

        List<Map<String, Object>> logs = logsOf(memberId);
        assertThat(logs).extracting(row -> row.get("action"))
                .containsExactly("LOGIN", "MEMBER_UPDATE", "MEMBER_UPDATE", "MEMBER_UPDATE");  // 로그인, 추가 정보, 수정 2번
        assertThat(logs.get(2).get("request_uri")).isEqualTo("/api/members/me");
        assertThat(logs.get(2).get("result_status")).isEqualTo(200);
        assertThat(logs.get(3).get("result_status")).isEqualTo(400);
    }

    @Test
    void recordSurvivesBusinessRollback() throws Exception {
        // 탈퇴가 LAST_ADMIN으로 롤백돼도 기록은 남는다 (별도 트랜잭션)
        jdbcTemplate.update("UPDATE member SET role = 'USER' WHERE role = 'ADMIN'");
        MvcResult login = kakaoLogin(3003L, "롤백기록");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token);
        jdbcTemplate.update("UPDATE member SET role = 'ADMIN' WHERE id = ?", memberId);

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isConflict());

        assertThat(logsOf(memberId)).last().satisfies(row -> {
            assertThat(row.get("action")).isEqualTo("WITHDRAW");
            assertThat(row.get("result_status")).isEqualTo(409);
        });
        jdbcTemplate.update("UPDATE member SET role = 'USER' WHERE id = ?", memberId);
    }

    @Test
    void adminChangesAndDenialsAreRecordedButAdminReadsAreNot() throws Exception {
        MvcResult login = kakaoLogin(3004L, "일반회원");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token);

        // 일반 회원: 보안 필터에서 403
        mockMvc.perform(get("/api/admin/rules").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden());
        // 관리자: 컨트롤러가 없는 경로라 404지만 기록은 남는다
        jdbcTemplate.update("UPDATE member SET role = 'ADMIN' WHERE id = ?", memberId);
        mockMvc.perform(post("/api/admin/jobs/run").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
        // 관리자 조회: 화면이 주기적으로 다시 읽으므로 남기지 않는다
        mockMvc.perform(get("/api/admin/batch/jobs").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
        jdbcTemplate.update("UPDATE member SET role = 'USER' WHERE id = ?", memberId);

        List<Map<String, Object>> adminLogs = logsOf(memberId).stream()
                .filter(row -> "ADMIN_REQUEST".equals(row.get("action")))
                .toList();
        assertThat(adminLogs).extracting(row -> row.get("request_uri"))
                .containsExactly("/api/admin/rules", "/api/admin/jobs/run");
        assertThat(adminLogs).extracting(row -> row.get("result_status")).containsExactly(403, 404);
    }

    @Test
    void recordFailureDoesNotFailTheRequest() throws Exception {
        MvcResult login = kakaoLogin(3005L, "기록실패");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token);

        doThrow(new DataAccessResourceFailureException("audit db down")).when(auditLogRepository).save(any());
        try {
            mockMvc.perform(patch("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"department\":\"기록실패부\",\"industryGroups\":[]}"))
                    .andExpect(status().isOk());
        } finally {
            reset(auditLogRepository);  // 실제 저장으로 되돌림
        }

        assertThat(jdbcTemplate.queryForObject("SELECT department FROM member WHERE id = ?", String.class, memberId))
                .isEqualTo("기록실패부");
    }

    // ---------- helpers ----------

    private List<Map<String, Object>> logsOf(long memberId) {
        return jdbcTemplate.queryForList(
                "SELECT action, http_method, request_uri, target_id, result_status FROM audit_log"
                        + " WHERE member_id = ? ORDER BY id", memberId);
    }

    private long countNullMember(String action, int status) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_log WHERE member_id IS NULL AND action = ? AND result_status = ?",
                Long.class, action, status);
        return count == null ? 0 : count;
    }

    private MvcResult kakaoLogin(long kakaoId, String nickname) throws Exception {
        String code = "audit-" + kakaoId + "-" + System.nanoTime();
        given(kakaoClient.fetchUser(eq(code))).willReturn(new KakaoUser(kakaoId, nickname));
        return mockMvc.perform(post("/api/auth/kakao").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private void onboard(String token) throws Exception {
        mockMvc.perform(post("/api/members/me/onboarding").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"여신관리부\",\"industryGroups\":[],\"privacyAgreed\":true}"))
                .andExpect(status().isOk());
    }

    private static String body(MvcResult result) throws Exception {
        return result.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static long memberId(MvcResult result) throws Exception {
        return JsonPath.<Number>read(body(result), "$.data.member.id").longValue();
    }

    private static String accessToken(MvcResult result) throws Exception {
        return JsonPath.read(body(result), "$.data.accessToken");
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }
}
