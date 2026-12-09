package com.riskradar.auth;

import java.util.List;

import org.springframework.core.convert.converter.Converter;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.stereotype.Component;

import com.riskradar.auth.member.Member;
import com.riskradar.auth.member.MemberRepository;
import com.riskradar.auth.member.MemberRole;
import com.riskradar.auth.member.MemberStatus;

/**
 * 검증된 JWT → 로그인 회원. 요청마다 {@code member}의 상태·권한을 조회한다 (docs/service-design.md 2-2).
 * <ul>
 *   <li>없는 회원·탈퇴 회원 → 401 (Access 토큰 만료를 기다리지 않고 바로 막힘)</li>
 *   <li>{@code PENDING} → {@code ROLE_PENDING}만 (추가 정보 입력 API만 허용)</li>
 *   <li>{@code ACTIVE} → {@code ROLE_USER}, 관리자는 {@code ROLE_ADMIN} 추가</li>
 * </ul>
 */
@Component
public class MemberAuthenticationConverter implements Converter<Jwt, AbstractAuthenticationToken> {

    public static final String ROLE_PENDING = "ROLE_PENDING";

    private final MemberRepository memberRepository;

    public MemberAuthenticationConverter(MemberRepository memberRepository) {
        this.memberRepository = memberRepository;
    }

    @Override
    public AbstractAuthenticationToken convert(Jwt jwt) {
        long memberId;
        try {
            memberId = Long.parseLong(jwt.getSubject());
        } catch (NumberFormatException e) {
            throw new InvalidBearerTokenException("토큰의 회원 정보가 올바르지 않습니다");
        }
        Member member = memberRepository.findById(memberId)
                .filter(found -> !found.isWithdrawn())
                .orElseThrow(() -> new InvalidBearerTokenException("탈퇴했거나 없는 회원입니다"));

        AuthMember principal = new AuthMember(member.getId(), member.getRole(), member.getStatus());
        return new MemberAuthentication(principal, jwt, authoritiesOf(member));
    }

    static List<GrantedAuthority> authoritiesOf(Member member) {
        if (member.getStatus() == MemberStatus.PENDING) {
            return List.of(new SimpleGrantedAuthority(ROLE_PENDING));
        }
        if (member.getRole() == MemberRole.ADMIN) {
            return List.of(new SimpleGrantedAuthority("ROLE_USER"), new SimpleGrantedAuthority("ROLE_ADMIN"));
        }
        return List.of(new SimpleGrantedAuthority("ROLE_USER"));
    }

    /** principal이 {@link AuthMember}인 인증 객체. */
    public static class MemberAuthentication extends AbstractAuthenticationToken {

        private final AuthMember principal;
        private final transient Jwt jwt;

        MemberAuthentication(AuthMember principal, Jwt jwt, List<GrantedAuthority> authorities) {
            super(authorities);
            this.principal = principal;
            this.jwt = jwt;
            setAuthenticated(true);
        }

        @Override
        public Object getCredentials() {
            return jwt.getTokenValue();
        }

        @Override
        public AuthMember getPrincipal() {
            return principal;
        }

        @Override
        public String getName() {
            return Long.toString(principal.id());
        }
    }
}
