package com.riskradar.auth.member;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import jakarta.persistence.LockModeType;

public interface MemberRepository extends JpaRepository<Member, Long> {

    Optional<Member> findByKakaoId(Long kakaoId);

    /**
     * 활동 중인 관리자 목록을 행 잠금과 함께 읽는다.
     * 관리자 두 명이 동시에 탈퇴해 관리자가 0명이 되는 것을 막는다 (마지막 관리자 확인).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT m FROM Member m WHERE m.role = com.riskradar.auth.member.MemberRole.ADMIN"
            + " AND m.status = com.riskradar.auth.member.MemberStatus.ACTIVE")
    List<Member> findActiveAdminsForUpdate();
}
