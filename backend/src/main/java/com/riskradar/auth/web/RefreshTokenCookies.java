package com.riskradar.auth.web;

import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import com.riskradar.auth.AuthProperties;

/**
 * Refresh 토큰 쿠키: httpOnly, {@code Path=/api/auth}, {@code SameSite=Lax}, dev는 Secure (docs/service-design.md 2-2).
 * <p>프런트엔드와 API를 같은 출처로 운영하므로(local: Vite 프록시, dev: nginx) Lax로 충분하다.
 */
@Component
public class RefreshTokenCookies {

    private final AuthProperties.Refresh refresh;

    public RefreshTokenCookies(AuthProperties properties) {
        this.refresh = properties.refresh();
    }

    public String name() {
        return refresh.cookieName();
    }

    public ResponseCookie create(String rawToken) {
        return base(rawToken).maxAge(refresh.ttl()).build();
    }

    public ResponseCookie clear() {
        return base("").maxAge(0).build();
    }

    private ResponseCookie.ResponseCookieBuilder base(String value) {
        return ResponseCookie.from(refresh.cookieName(), value)
                .httpOnly(true)
                .secure(refresh.cookieSecure())
                .path(refresh.cookiePath())
                .sameSite("Lax");
    }
}
