package com.riskradar.auth.kakao;

import java.util.Map;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import com.riskradar.auth.AuthProperties;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/**
 * 카카오 REST API 구현.
 * <ul>
 *   <li>토큰: {@code POST https://kauth.kakao.com/oauth/token} (authorization_code)</li>
 *   <li>회원 정보: {@code GET https://kapi.kakao.com/v2/user/me}</li>
 *   <li>연결 끊기: {@code POST https://kapi.kakao.com/v1/user/unlink} (Admin 키)</li>
 * </ul>
 * 카카오 Access 토큰은 회원 정보 조회에만 쓰고 저장하지 않는다.
 */
@Slf4j
@Component
public class KakaoApiClient implements KakaoClient {

    private final AuthProperties.Kakao kakao;
    private final RestClient authClient;
    private final RestClient apiClient;

    public KakaoApiClient(AuthProperties properties) {
        this.kakao = properties.kakao();
        this.authClient = RestClient.builder().baseUrl(kakao.authBaseUrl()).build();
        this.apiClient = RestClient.builder().baseUrl(kakao.apiBaseUrl()).build();
    }

    @Override
    public KakaoUser fetchUser(String authorizationCode) {
        if (!StringUtils.hasText(kakao.restApiKey()) || !StringUtils.hasText(kakao.redirectUri())) {
            log.error("카카오 설정이 비어 있음: KAKAO_REST_API_KEY, KAKAO_REDIRECT_URI 를 확인하세요");
            throw new BusinessException(ErrorCode.KAKAO_AUTH_FAILED);
        }
        try {
            String kakaoAccessToken = requestAccessToken(authorizationCode);
            return requestUser(kakaoAccessToken);
        } catch (RestClientException e) {
            log.warn("카카오 로그인 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.KAKAO_AUTH_FAILED);
        }
    }

    @Override
    public boolean unlink(long kakaoId) {
        if (!StringUtils.hasText(kakao.adminKey())) {
            log.warn("KAKAO_ADMIN_KEY가 비어 있어 카카오 연결 끊기를 건너뜀 (member kakao_id 는 이미 파기됨)");
            return false;
        }
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("target_id_type", "user_id");
        form.add("target_id", Long.toString(kakaoId));
        try {
            apiClient.post()
                    .uri("/v1/user/unlink")
                    .header(HttpHeaders.AUTHORIZATION, "KakaoAK " + kakao.adminKey())
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form)
                    .retrieve()
                    .toBodilessEntity();
            return true;
        } catch (RestClientException e) {
            // 회원번호는 로그에 남기지 않는다 (탈퇴 회원 개인정보)
            log.warn("카카오 연결 끊기 실패: {}", e.getMessage());
            return false;
        }
    }

    @SuppressWarnings("unchecked")
    private String requestAccessToken(String code) {
        MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
        form.add("grant_type", "authorization_code");
        form.add("client_id", kakao.restApiKey());
        form.add("redirect_uri", kakao.redirectUri());
        form.add("code", code);
        if (StringUtils.hasText(kakao.clientSecret())) {
            form.add("client_secret", kakao.clientSecret());
        }
        Map<String, Object> body = authClient.post()
                .uri("/oauth/token")
                .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .body(form)
                .retrieve()
                .body(Map.class);
        Object token = body == null ? null : body.get("access_token");
        if (!(token instanceof String accessToken)) {
            throw new BusinessException(ErrorCode.KAKAO_AUTH_FAILED);
        }
        return accessToken;
    }

    @SuppressWarnings("unchecked")
    private KakaoUser requestUser(String kakaoAccessToken) {
        Map<String, Object> body = apiClient.get()
                .uri("/v2/user/me")
                .headers(headers -> headers.setBearerAuth(kakaoAccessToken))
                .retrieve()
                .body(Map.class);
        if (body == null || !(body.get("id") instanceof Number id)) {
            throw new BusinessException(ErrorCode.KAKAO_AUTH_FAILED);
        }
        return new KakaoUser(id.longValue(), extractNickname(body));
    }

    @SuppressWarnings("unchecked")
    private static String extractNickname(Map<String, Object> body) {
        if (body.get("kakao_account") instanceof Map<?, ?> account
                && account.get("profile") instanceof Map<?, ?> profile
                && profile.get("nickname") instanceof String nickname) {
            return nickname;
        }
        if (body.get("properties") instanceof Map<?, ?> properties
                && properties.get("nickname") instanceof String nickname) {
            return nickname;
        }
        return null;
    }
}
