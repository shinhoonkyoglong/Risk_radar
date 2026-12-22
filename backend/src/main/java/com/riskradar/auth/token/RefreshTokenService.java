package com.riskradar.auth.token;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.HexFormat;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.auth.AuthProperties;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/**
 * Refresh 토큰 발급·교체·폐기 (docs/service-design.md 2-2).
 * <ul>
 *   <li>재발급할 때마다 이전 토큰은 폐기하고 새 토큰을 준다 (rotation)</li>
 *   <li>이미 폐기된 토큰이 다시 오면 탈취로 보고 그 회원의 토큰을 모두 폐기한다</li>
 * </ul>
 */
@Slf4j
@Service
public class RefreshTokenService {

    private static final int TOKEN_BYTES = 32;

    private final RefreshTokenMapper repository;
    private final AuthProperties.Refresh refresh;
    private final SecureRandom random = new SecureRandom();

    public RefreshTokenService(RefreshTokenMapper repository, AuthProperties properties) {
        this.repository = repository;
        this.refresh = properties.refresh();
    }

    /** 새 Refresh 토큰을 만들고 원문을 돌려준다 (원문은 쿠키로만 나간다). */
    @Transactional
    public String issue(long memberId) {
        byte[] bytes = new byte[TOKEN_BYTES];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        LocalDateTime now = LocalDateTime.now();
        repository.insert(RefreshToken.create(memberId, hash(raw), now, now.plus(refresh.ttl())));
        return raw;
    }

    /**
     * 유효한 토큰이면 폐기하고 그 회원 id를 돌려준다. 호출한 쪽에서 새 토큰을 발급한다.
     * <p>재사용 감지 시 "모두 폐기"는 예외를 던져도 남아야 하므로 {@code noRollbackFor}로 커밋한다.
     * 그래서 이 메서드를 다른 트랜잭션 안에서 부르면 안 된다 (바깥 트랜잭션이 롤백하면 폐기도 사라짐).
     */
    @Transactional(noRollbackFor = BusinessException.class)
    public long consume(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        LocalDateTime now = LocalDateTime.now();
        RefreshToken token = repository.findByTokenHash(hash(raw))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        if (token.isRevoked()) {
            log.warn("폐기된 Refresh 토큰 재사용 감지: memberId={} → 모든 Refresh 토큰 폐기", token.getMemberId());
            repository.revokeAllByMemberId(token.getMemberId(), now);
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        if (token.isExpired(now)) {
            revoke(token, now);
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        revoke(token, now);
        return token.getMemberId();
    }

    /** 로그아웃: 토큰이 없거나 이미 폐기됐어도 조용히 끝낸다. */
    @Transactional
    public void revoke(String raw) {
        if (raw == null || raw.isBlank()) {
            return;
        }
        repository.findByTokenHash(hash(raw)).ifPresent(token -> revoke(token, LocalDateTime.now()));
    }

    private void revoke(RefreshToken token, LocalDateTime now) {
        if (token.revoke(now)) {
            repository.revoke(token.getId(), now);
        }
    }

    /** 탈퇴 등으로 회원의 모든 토큰을 폐기한다. */
    @Transactional
    public void revokeAll(long memberId) {
        repository.revokeAllByMemberId(memberId, LocalDateTime.now());
    }

    static String hash(String raw) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256을 사용할 수 없습니다", e);
        }
    }
}
