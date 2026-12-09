package com.riskradar.auth.token;

import java.time.Instant;

import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import com.riskradar.auth.AuthProperties;

/**
 * Access 토큰 발급. 토큰에는 회원 id({@code sub})만 넣는다.
 * 권한·상태는 요청마다 DB에서 확인하므로 토큰에 담지 않는다 (docs/service-design.md 2-2).
 */
@Component
public class AccessTokenIssuer {

    private final JwtEncoder encoder;
    private final AuthProperties.Jwt jwt;

    public AccessTokenIssuer(JwtEncoder encoder, AuthProperties properties) {
        this.encoder = encoder;
        this.jwt = properties.jwt();
    }

    public AccessToken issue(long memberId) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(jwt.accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(jwt.issuer())
                .subject(Long.toString(memberId))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        JwsHeader header = JwsHeader.with(MacAlgorithm.HS256).build();
        String value = encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
        return new AccessToken(value, jwt.accessTokenTtl().toSeconds());
    }

    /** @param expiresIn 초 단위 */
    public record AccessToken(String value, long expiresIn) {
    }
}
