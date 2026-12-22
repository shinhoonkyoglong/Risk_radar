package com.riskradar.auth.token;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Refresh 토큰. 원문은 저장하지 않고 SHA-256 해시만 저장한다. 저장은 {@link RefreshTokenMapper} (MyBatis). */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class RefreshToken {

    private Long id;

    private Long memberId;

    private String tokenHash;

    private LocalDateTime expiresAt;

    private LocalDateTime revokedAt;

    private LocalDateTime createdAt;

    static RefreshToken create(long memberId, String tokenHash, LocalDateTime now, LocalDateTime expiresAt) {
        RefreshToken token = new RefreshToken();
        token.memberId = memberId;
        token.tokenHash = tokenHash;
        token.createdAt = now;
        token.expiresAt = expiresAt;
        return token;
    }

    boolean isRevoked() {
        return revokedAt != null;
    }

    boolean isExpired(LocalDateTime now) {
        return !expiresAt.isAfter(now);
    }

    /** @return 이번에 폐기했는지 (이미 폐기됐으면 false라 저장할 필요 없음) */
    boolean revoke(LocalDateTime now) {
        if (revokedAt != null) {
            return false;
        }
        revokedAt = now;
        return true;
    }
}
