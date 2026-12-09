package com.riskradar.auth.member;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;

import com.riskradar.common.code.IndustryGroup;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * 회원 (docs/service-design.md 1장). 저장은 {@link MemberMapper}가 한다 (MyBatis).
 * 값을 바꾸는 메서드는 객체만 바꾸므로 부른 쪽에서 매퍼로 저장해야 한다.
 */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    private Long id;

    private Long kakaoId;

    private String nickname;

    private String department;

    private MemberRole role;

    private MemberStatus status;

    private LocalDateTime privacyAgreedAt;

    /** 담당 업종 (member_industry). 회원을 읽을 때 함께 읽는다 */
    private Set<IndustryGroup> industryGroups = new HashSet<>();

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;

    private LocalDateTime withdrawnAt;

    /** 카카오 최초 로그인 시 자동 가입. 추가 정보 입력 전까지 {@link MemberStatus#PENDING}. */
    public static Member joinWithKakao(long kakaoId, String nickname, MemberRole role, LocalDateTime now) {
        Member member = new Member();
        member.kakaoId = kakaoId;
        member.nickname = nickname;
        member.role = role;
        member.status = MemberStatus.PENDING;
        member.createdAt = now;
        member.updatedAt = now;
        return member;
    }

    /**
     * 로그인할 때마다 카카오 닉네임과 권한(환경변수 관리자 목록)을 맞춘다.
     *
     * @return 바뀐 값이 있는지 (없으면 저장하지 않아도 된다)
     */
    public boolean syncOnLogin(String nickname, MemberRole role, LocalDateTime now) {
        String newNickname = nickname != null && !nickname.isBlank() ? nickname : this.nickname;
        if (Objects.equals(newNickname, this.nickname) && role == this.role) {
            return false;
        }
        this.nickname = newNickname;
        this.role = role;
        this.updatedAt = now;
        return true;
    }

    /** 추가 정보 입력 → {@link MemberStatus#ACTIVE}. */
    public void completeOnboarding(String department, Set<IndustryGroup> industryGroups, LocalDateTime agreedAt) {
        this.department = department;
        replaceIndustryGroups(industryGroups);
        this.privacyAgreedAt = agreedAt;
        this.status = MemberStatus.ACTIVE;
        this.updatedAt = agreedAt;
    }

    public void updateProfile(String department, Set<IndustryGroup> industryGroups, LocalDateTime now) {
        this.department = department;
        replaceIndustryGroups(industryGroups);
        this.updatedAt = now;
    }

    /**
     * 탈퇴: 개인을 알아볼 수 있는 값을 지우고 행은 남긴다 (감사 로그 연결 유지, docs/service-design.md 3장).
     * 담당 업종(member_industry)도 같이 지워진다.
     */
    public void withdraw(LocalDateTime now) {
        this.kakaoId = null;
        this.nickname = null;
        this.department = null;
        this.industryGroups.clear();
        this.status = MemberStatus.WITHDRAWN;
        this.withdrawnAt = now;
        this.updatedAt = now;
    }

    public boolean isActive() {
        return status == MemberStatus.ACTIVE;
    }

    public boolean isWithdrawn() {
        return status == MemberStatus.WITHDRAWN;
    }

    private void replaceIndustryGroups(Set<IndustryGroup> groups) {
        this.industryGroups.clear();
        if (groups != null) {
            this.industryGroups.addAll(groups);
        }
    }
}
