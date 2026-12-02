package com.riskradar.api.member;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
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
import org.springframework.test.web.servlet.MvcResult;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;
import com.riskradar.auth.kakao.KakaoClient;
import com.riskradar.auth.kakao.KakaoUser;

import jakarta.servlet.http.Cookie;

/**
 * 탈퇴(docs/service-design.md 3장)를 실제 MySQL과 보안 필터로 확인한다. 카카오 호출만 가짜로 바꾼다.
 * 다른 테스트와 DB를 같이 쓰므로 카카오 회원번호는 2000번대를 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class MemberWithdrawalIntegrationTest {

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    KakaoClient kakaoClient;

    @Test
    void withdrawalErasesPersonalDataAndUnlinksKakao() throws Exception {
        MvcResult login = kakaoLogin(2001L, "탈퇴회원");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token, "[\"BIO_PHARMA\",\"CONSTRUCTION\"]");
        given(kakaoClient.unlink(2001L)).willReturn(true);

        MvcResult result = mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andReturn();

        // 쿠키 삭제
        assertThat(result.getResponse().getHeader(HttpHeaders.SET_COOKIE))
                .startsWith("refresh_token=;").contains("Max-Age=0", "Path=/api/auth");

        // 회원 행은 남고 개인정보만 지워짐
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT kakao_id, nickname, department, status, withdrawn_at FROM member WHERE id = ?", memberId);
        assertThat(row.get("kakao_id")).isNull();
        assertThat(row.get("nickname")).isNull();
        assertThat(row.get("department")).isNull();
        assertThat(row.get("status")).isEqualTo("WITHDRAWN");
        assertThat(row.get("withdrawn_at")).isNotNull();
        assertThat(count("SELECT COUNT(*) FROM member_industry WHERE member_id = ?", memberId)).isZero();
        assertThat(count("SELECT COUNT(*) FROM refresh_token WHERE member_id = ?", memberId)).isZero();

        verify(kakaoClient).unlink(2001L);
    }

    @Test
    void withdrawnMemberCannotUseTokensAndRejoinsAsNewMember() throws Exception {
        MvcResult login = kakaoLogin(2002L, "재가입");
        String token = accessToken(login);
        Cookie refresh = login.getResponse().getCookie("refresh_token");
        long oldId = memberId(login);
        onboard(token, "[]");

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());

        // Access 토큰은 만료 전이라도 바로 막힘, Refresh 토큰은 지워져서 재발급 불가
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").cookie(refresh))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_REFRESH_TOKEN"));

        // 같은 카카오 계정으로 다시 로그인하면 새 회원 (이전 정보는 복구되지 않음)
        MvcResult again = kakaoLogin(2002L, "재가입");
        assertThat(memberId(again)).isNotEqualTo(oldId);
        assertThat(JsonPath.<String>read(body(again), "$.data.member.status")).isEqualTo("PENDING");
    }

    @Test
    void lastActiveAdminCannotWithdraw() throws Exception {
        // 같은 DB를 쓰는 다른 테스트가 만든 관리자를 일반 회원으로 내려, 이 회원만 관리자로 남긴다
        jdbcTemplate.update("UPDATE member SET role = 'USER' WHERE role = 'ADMIN'");
        MvcResult login = kakaoLogin(2003L, "유일관리자");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token, "[]");
        jdbcTemplate.update("UPDATE member SET role = 'ADMIN' WHERE id = ?", memberId);

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("LAST_ADMIN"));

        // 아무것도 바뀌지 않음 (토큰 삭제도 롤백)
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM member WHERE id = ?", String.class, memberId))
                .isEqualTo("ACTIVE");
        assertThat(count("SELECT COUNT(*) FROM refresh_token WHERE member_id = ?", memberId)).isPositive();
        verify(kakaoClient, never()).unlink(anyLong());

        // 다른 관리자가 생기면 탈퇴할 수 있다
        long otherAdminId = memberId(kakaoLogin(2004L, "다른관리자"));
        jdbcTemplate.update("UPDATE member SET role = 'ADMIN', status = 'ACTIVE' WHERE id = ?", otherAdminId);
        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
    }

    @Test
    void kakaoUnlinkFailureStillCompletesWithdrawal() throws Exception {
        MvcResult login = kakaoLogin(2005L, "연결끊기실패");
        String token = accessToken(login);
        long memberId = memberId(login);
        onboard(token, "[]");
        given(kakaoClient.unlink(2005L)).willReturn(false);

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM member WHERE id = ?", String.class, memberId))
                .isEqualTo("WITHDRAWN");
    }

    @Test
    void pendingMemberCannotWithdraw() throws Exception {
        String token = accessToken(kakaoLogin(2006L, "대기중"));

        mockMvc.perform(delete("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ONBOARDING_REQUIRED"));
    }

    // ---------- helpers ----------

    private MvcResult kakaoLogin(long kakaoId, String nickname) throws Exception {
        String code = "withdrawal-" + kakaoId + "-" + System.nanoTime();
        given(kakaoClient.fetchUser(eq(code))).willReturn(new KakaoUser(kakaoId, nickname));
        return mockMvc.perform(post("/api/auth/kakao").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
    }

    private void onboard(String token, String industryGroupsJson) throws Exception {
        mockMvc.perform(post("/api/members/me/onboarding").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"여신관리부\",\"industryGroups\":" + industryGroupsJson
                                + ",\"privacyAgreed\":true}"))
                .andExpect(status().isOk());
    }

    private long count(String sql, long memberId) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class, memberId);
        return value == null ? 0 : value;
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
