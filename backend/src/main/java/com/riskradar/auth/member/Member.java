package com.riskradar.auth.member;

import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Set;

import com.riskradar.common.code.IndustryGroup;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 회원 (docs/service-design.md 1장). */
@Entity
@Table(name = "member")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Member {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long kakaoId;

    private String nickname;

    private String department;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MemberRole role;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MemberStatus status;

    private LocalDateTime privacyAgreedAt;

    @ElementCollection(fetch = FetchType.EAGER)  // 몇 개뿐이고 회원 응답마다 필요 (open-in-view 꺼짐)
    @CollectionTable(name = "member_industry", joinColumns = @JoinColumn(name = "member_id"))
    @Enumerated(EnumType.STRING)
    @Column(name = "industry_group", nullable = false)
    private Set<IndustryGroup> industryGroups = new HashSet<>();

    @Column(nullable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime updatedAt;

    private LocalDateTime withdrawnAt;

    /** 카카오 최초 로그인 시 자동 가입. 추가 정보 입력 전까지 {@link MemberStatus#PENDING}. */
    public static Member joinWithKakao(long kakaoId, String nickname, MemberRole role) {
        Member member = new Member();
        member.kakaoId = kakaoId;
        member.nickname = nickname;
        member.role = role;
        member.status = MemberStatus.PENDING;
        return member;
    }

    /** 로그인할 때마다 카카오 닉네임과 권한(환경변수 관리자 목록)을 맞춘다. */
    public void syncOnLogin(String nickname, MemberRole role) {
        if (nickname != null && !nickname.isBlank()) {
            this.nickname = nickname;
        }
        this.role = role;
    }

    /** 추가 정보 입력 → {@link MemberStatus#ACTIVE}. */
    public void completeOnboarding(String department, Set<IndustryGroup> industryGroups, LocalDateTime agreedAt) {
        this.department = department;
        replaceIndustryGroups(industryGroups);
        this.privacyAgreedAt = agreedAt;
        this.status = MemberStatus.ACTIVE;
    }

    public void updateProfile(String department, Set<IndustryGroup> industryGroups) {
        this.department = department;
        replaceIndustryGroups(industryGroups);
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

    @PrePersist
    void onCreate() {
        LocalDateTime now = LocalDateTime.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = LocalDateTime.now();
    }
}
