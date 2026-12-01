package com.riskradar.auth;

import com.riskradar.auth.member.MemberRole;
import com.riskradar.auth.member.MemberStatus;

/**
 * 로그인한 회원 정보. 컨트롤러에서 {@code @AuthenticationPrincipal AuthMember me}로 받는다.
 * <p>요청마다 DB에서 읽은 값이라 권한·상태 변경이 바로 반영된다.
 */
public record AuthMember(long id, MemberRole role, MemberStatus status) {
}
