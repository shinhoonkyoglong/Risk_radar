package com.riskradar.auth;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 인증 설정 ({@code riskradar.auth.*}). 비밀 값은 모두 환경변수(.env)로 받는다.
 *
 * @param jwt            Access 토큰 (JWT)
 * @param refresh        Refresh 토큰 (httpOnly 쿠키)
 * @param kakao          카카오 앱 정보
 * @param adminKakaoIds  관리자로 맞출 카카오 회원번호 (docs/service-design.md 2-3)
 * @param devLogin       로컬 개발 로그인 (2-4). local 프로필에서만 켠다
 */
@ConfigurationProperties(prefix = "riskradar.auth")
public record AuthProperties(
        Jwt jwt,
        Refresh refresh,
        Kakao kakao,
        @DefaultValue List<Long> adminKakaoIds,
        @DefaultValue DevLogin devLogin) {

    public Set<Long> adminKakaoIdSet() {
        return Set.copyOf(adminKakaoIds);
    }

    /**
     * @param secret         HS256 서명 키. 32바이트 이상
     * @param accessTokenTtl Access 토큰 유효 기간
     */
    public record Jwt(
            String secret,
            @DefaultValue("30m") Duration accessTokenTtl,
            @DefaultValue("riskradar") String issuer) {
    }

    /**
     * @param ttl          Refresh 토큰 유효 기간
     * @param cookieSecure 쿠키 Secure 속성 (HTTPS인 dev에서 켬)
     */
    public record Refresh(
            @DefaultValue("14d") Duration ttl,
            @DefaultValue("refresh_token") String cookieName,
            @DefaultValue("/api/auth") String cookiePath,
            @DefaultValue("false") boolean cookieSecure) {
    }

    /**
     * @param restApiKey   REST API 키 (client_id)
     * @param clientSecret 콘솔에서 Client Secret을 켰을 때만
     * @param redirectUri  인가 코드를 받는 프런트엔드 주소. 요청 값이 아니라 이 설정값만 쓴다
     * @param adminKey     Admin 키 (탈퇴 시 연결 끊기)
     */
    public record Kakao(
            String restApiKey,
            String clientSecret,
            String redirectUri,
            String adminKey,
            @DefaultValue("https://kauth.kakao.com") String authBaseUrl,
            @DefaultValue("https://kapi.kakao.com") String apiBaseUrl) {
    }

    public record DevLogin(@DefaultValue("false") boolean enabled) {
    }
}
