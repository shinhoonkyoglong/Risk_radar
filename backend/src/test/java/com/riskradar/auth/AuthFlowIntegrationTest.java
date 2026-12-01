package com.riskradar.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import jakarta.servlet.http.Cookie;

/**
 * 로그인부터 토큰 재발급·로그아웃·권한까지 실제 MySQL(Testcontainers)과 보안 필터로 확인한다.
 * 카카오 호출만 가짜로 바꾼다. 테스트마다 다른 카카오 회원번호를 써서 서로 영향을 주지 않는다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class AuthFlowIntegrationTest {

    /** application-test.yml 의 admin-kakao-ids */
    private static final long ADMIN_KAKAO_ID = 9000L;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbcTemplate;

    @MockitoBean
    KakaoClient kakaoClient;

    // ---------- 로그인·가입 ----------

    @Test
    void firstKakaoLoginCreatesPendingMemberAndSetsRefreshCookie() throws Exception {
        MvcResult result = kakaoLogin(1001L, "신규회원");

        assertThat(json(result, "$.data.member.status")).isEqualTo("PENDING");
        assertThat(json(result, "$.data.member.role")).isEqualTo("USER");
        assertThat(json(result, "$.data.tokenType")).isEqualTo("Bearer");
        assertThat(JsonPath.<Integer>read(body(result), "$.data.expiresIn")).isEqualTo(1800);

        String setCookie = result.getResponse().getHeader(HttpHeaders.SET_COOKIE);
        assertThat(setCookie).startsWith("refresh_token=")
                .contains("HttpOnly", "Path=/api/auth", "SameSite=Lax", "Max-Age=1209600");
        assertThat(body(result)).doesNotContain(refreshCookie(result).getValue());  // 본문에는 Refresh 토큰 없음
    }

    @Test
    void secondLoginReusesMemberAndUpdatesNickname() throws Exception {
        String firstId = json(kakaoLogin(1002L, "처음닉"), "$.data.member.id").toString();
        MvcResult second = kakaoLogin(1002L, "바뀐닉");

        assertThat(json(second, "$.data.member.id").toString()).isEqualTo(firstId);
        assertThat(json(second, "$.data.member.nickname")).isEqualTo("바뀐닉");
    }

    @Test
    void adminKakaoIdBecomesAdmin() throws Exception {
        String token = accessToken(kakaoLogin(ADMIN_KAKAO_ID, "관리자"));
        onboard(token);

        // 보안을 통과하면 없는 경로라 404, 막히면 403
        mockMvc.perform(get("/api/admin/anything").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
    }

    @Test
    void invalidKakaoCodeIs401() throws Exception {
        given(kakaoClient.fetchUser(eq("bad-code"))).willThrow(new BusinessException(ErrorCode.KAKAO_AUTH_FAILED));

        mockMvc.perform(post("/api/auth/kakao").contentType(MediaType.APPLICATION_JSON).content("{\"code\":\"bad-code\"}"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("KAKAO_AUTH_FAILED"));
    }

    // ---------- PENDING → 추가 정보 입력 → ACTIVE ----------

    @Test
    void pendingMemberCanOnlySeeMeAndOnboard() throws Exception {
        String token = accessToken(kakaoLogin(1003L, "대기회원"));

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PENDING"));
        mockMvc.perform(get("/api/companies").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("ONBOARDING_REQUIRED"));
    }

    @Test
    void onboardingActivatesMemberWithIndustries() throws Exception {
        String token = accessToken(kakaoLogin(1004L, "온보딩"));

        mockMvc.perform(post("/api/members/me/onboarding").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\" 여신관리부 \",\"industryGroups\":[\"AUTO_PARTS\",\"BIO_PHARMA\"],"
                                + "\"privacyAgreed\":true}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACTIVE"))
                .andExpect(jsonPath("$.data.department").value("여신관리부"))
                .andExpect(jsonPath("$.data.industryGroups.length()").value(2));

        // ACTIVE가 되면 같은 토큰으로 일반 API 통과 (회원 상태를 요청마다 DB에서 읽기 때문)
        mockMvc.perform(get("/api/companies").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
        // 두 번째 추가 정보 입력은 막힘
        mockMvc.perform(post("/api/members/me/onboarding").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"x\",\"industryGroups\":[],\"privacyAgreed\":true}"))
                .andExpect(status().isForbidden());
        // 일반 회원은 관리자 API 불가
        mockMvc.perform(get("/api/admin/anything").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    void onboardingRequiresPrivacyAgreement() throws Exception {
        String token = accessToken(kakaoLogin(1005L, "미동의"));

        mockMvc.perform(post("/api/members/me/onboarding").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"여신관리부\",\"industryGroups\":[],\"privacyAgreed\":false}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    void activeMemberCanUpdateProfile() throws Exception {
        String token = accessToken(kakaoLogin(1006L, "수정"));
        onboard(token);

        mockMvc.perform(patch("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"department\":\"심사부\",\"industryGroups\":[\"HOLDING\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.department").value("심사부"))
                .andExpect(jsonPath("$.data.industryGroups[0]").value("HOLDING"));
    }

    // ---------- 토큰 ----------

    @Test
    void refreshRotatesTokenAndDetectsReuse() throws Exception {
        MvcResult login = kakaoLogin(1007L, "재발급");
        Cookie original = refreshCookie(login);

        MvcResult refreshed = mockMvc.perform(post("/api/auth/refresh").cookie(original))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.accessToken").isNotEmpty())
                .andReturn();
        Cookie rotated = refreshCookie(refreshed);
        assertThat(rotated.getValue()).isNotEqualTo(original.getValue());

        // 이미 쓴 토큰을 다시 쓰면 탈취로 보고 401 + 그 회원의 토큰 전부 폐기
        mockMvc.perform(post("/api/auth/refresh").cookie(original))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_REFRESH_TOKEN"));
        mockMvc.perform(post("/api/auth/refresh").cookie(rotated))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void refreshWithoutCookieIs401() throws Exception {
        mockMvc.perform(post("/api/auth/refresh"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("INVALID_REFRESH_TOKEN"));
    }

    @Test
    void logoutRevokesRefreshTokenAndClearsCookie() throws Exception {
        Cookie cookie = refreshCookie(kakaoLogin(1008L, "로그아웃"));

        MvcResult logout = mockMvc.perform(post("/api/auth/logout").cookie(cookie))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(logout.getResponse().getHeader(HttpHeaders.SET_COOKIE)).contains("Max-Age=0");

        mockMvc.perform(post("/api/auth/refresh").cookie(cookie))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void missingOrBrokenAccessTokenIs401InCommonFormat() throws Exception {
        mockMvc.perform(get("/api/members/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, "Bearer not-a-jwt"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    void withdrawnMemberTokenStopsWorkingImmediately() throws Exception {
        MvcResult login = kakaoLogin(1009L, "탈퇴예정");
        String token = accessToken(login);
        long memberId = ((Number) JsonPath.read(body(login), "$.data.member.id")).longValue();

        jdbcTemplate.update("UPDATE member SET status = 'WITHDRAWN', kakao_id = NULL WHERE id = ?", memberId);

        mockMvc.perform(get("/api/members/me").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").cookie(refreshCookie(login)))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void devLoginWorksOnlyForExistingMember() throws Exception {
        long memberId = ((Number) JsonPath.read(body(kakaoLogin(1010L, "개발")), "$.data.member.id")).longValue();

        mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + memberId + "}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.member.id").value(memberId));
        mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":999999}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("MEMBER_NOT_FOUND"));
    }

    // ---------- helpers ----------

    private MvcResult kakaoLogin(long kakaoId, String nickname) throws Exception {
        String code = "code-" + kakaoId + "-" + nickname;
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
        return result.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static Object json(MvcResult result, String path) throws Exception {
        return JsonPath.read(body(result), path);
    }

    private static String accessToken(MvcResult result) throws Exception {
        return (String) json(result, "$.data.accessToken");
    }

    private static Cookie refreshCookie(MvcResult result) {
        Cookie cookie = result.getResponse().getCookie("refresh_token");
        assertThat(cookie).isNotNull();
        return cookie;
    }

    private static String bearer(String token) {
        return "Bearer " + token;
    }

}
