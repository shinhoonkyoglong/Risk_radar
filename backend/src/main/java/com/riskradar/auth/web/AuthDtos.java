package com.riskradar.auth.web;

import java.util.Set;

import com.riskradar.auth.AuthService.LoginResult;
import com.riskradar.auth.member.Member;
import com.riskradar.auth.member.MemberRole;
import com.riskradar.auth.member.MemberStatus;
import com.riskradar.common.code.IndustryGroup;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/** 인증 API 요청·응답. */
public final class AuthDtos {

    private AuthDtos() {
    }

    public record KakaoLoginRequest(@NotBlank String code) {
    }

    public record DevLoginRequest(@NotNull Long memberId) {
    }

    /**
     * 로그인·재발급 응답. Refresh 토큰은 본문이 아니라 httpOnly 쿠키로만 나간다.
     *
     * @param expiresIn Access 토큰 유효 시간(초)
     */
    public record TokenResponse(String accessToken, String tokenType, long expiresIn, MemberResponse member) {

        public static TokenResponse from(LoginResult result) {
            return new TokenResponse(result.accessToken().value(), "Bearer", result.accessToken().expiresIn(),
                    MemberResponse.from(result.member()));
        }
    }

    /** 회원 정보. {@code status}가 {@code PENDING}이면 프런트엔드가 추가 정보 입력 화면으로 보낸다. */
    public record MemberResponse(
            long id,
            String nickname,
            String department,
            MemberRole role,
            MemberStatus status,
            Set<IndustryGroup> industryGroups) {

        public static MemberResponse from(Member member) {
            return new MemberResponse(member.getId(), member.getNickname(), member.getDepartment(),
                    member.getRole(), member.getStatus(), Set.copyOf(member.getIndustryGroups()));
        }
    }
}
