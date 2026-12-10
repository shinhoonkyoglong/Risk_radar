package com.riskradar.auth;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.riskradar.auth.kakao.KakaoClient;
import com.riskradar.auth.kakao.KakaoUser;
import com.riskradar.auth.member.Member;
import com.riskradar.auth.member.MemberMapper;
import com.riskradar.auth.member.MemberRole;
import com.riskradar.auth.token.AccessTokenIssuer;
import com.riskradar.auth.token.AccessTokenIssuer.AccessToken;
import com.riskradar.auth.token.RefreshTokenService;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import lombok.extern.slf4j.Slf4j;

/** 로그인·토큰 재발급·로그아웃 (docs/service-design.md 2장). */
@Slf4j
@Service
public class AuthService {

    private final KakaoClient kakaoClient;
    private final MemberMapper memberMapper;
    private final AccessTokenIssuer accessTokenIssuer;
    private final RefreshTokenService refreshTokenService;
    private final AuthProperties properties;
    private final TransactionTemplate transactionTemplate;

    public AuthService(KakaoClient kakaoClient, MemberMapper memberMapper,
            AccessTokenIssuer accessTokenIssuer, RefreshTokenService refreshTokenService,
            AuthProperties properties, TransactionTemplate transactionTemplate) {
        this.kakaoClient = kakaoClient;
        this.memberMapper = memberMapper;
        this.accessTokenIssuer = accessTokenIssuer;
        this.refreshTokenService = refreshTokenService;
        this.properties = properties;
        this.transactionTemplate = transactionTemplate;
    }

    /**
     * 카카오 로그인. 처음이면 {@code PENDING} 회원으로 자동 가입한다.
     * 로그인할 때마다 닉네임과 권한(관리자 목록)을 맞춘다.
     */
    public LoginResult loginWithKakao(String authorizationCode) {
        // 카카오 호출은 트랜잭션 밖에서 (외부 응답을 기다리는 동안 DB 커넥션을 잡지 않도록)
        KakaoUser kakaoUser = kakaoClient.fetchUser(authorizationCode);
        MemberRole role = properties.adminKakaoIdSet().contains(kakaoUser.id()) ? MemberRole.ADMIN : MemberRole.USER;

        Member member = transactionTemplate.execute(status -> {
            LocalDateTime now = LocalDateTime.now();
            return memberMapper.findByKakaoId(kakaoUser.id())
                    .map(existing -> {
                        if (existing.syncOnLogin(kakaoUser.nickname(), role, now)) {
                            memberMapper.update(existing);
                        }
                        return existing;
                    })
                    .orElseGet(() -> {
                        log.info("카카오 최초 로그인 → 자동 가입 (role={})", role);
                        Member joined = Member.joinWithKakao(kakaoUser.id(), kakaoUser.nickname(), role, now);
                        memberMapper.insert(joined);
                        return joined;
                    });
        });
        return issueTokens(member);
    }

    /** 로컬 개발용: 카카오 없이 회원 id로 로그인 (docs/service-design.md 2-4). */
    @Transactional
    public LoginResult devLogin(long memberId) {
        Member member = memberMapper.findById(memberId)
                .filter(found -> !found.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        return issueTokens(member);
    }

    /**
     * Refresh 토큰 교체. 트랜잭션을 걸지 않는다:
     * {@link RefreshTokenService#consume}이 재사용 감지 시 폐기를 커밋한 뒤 예외를 던지기 때문.
     */
    public LoginResult refresh(String rawRefreshToken) {
        long memberId = refreshTokenService.consume(rawRefreshToken);
        Member member = memberMapper.findById(memberId)
                .filter(found -> !found.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        return issueTokens(member);
    }

    public void logout(String rawRefreshToken) {
        refreshTokenService.revoke(rawRefreshToken);
    }

    private LoginResult issueTokens(Member member) {
        AccessToken accessToken = accessTokenIssuer.issue(member.getId());
        String refreshToken = refreshTokenService.issue(member.getId());
        return new LoginResult(member, accessToken, refreshToken);
    }

    public record LoginResult(Member member, AccessToken accessToken, String refreshToken) {
    }
}
