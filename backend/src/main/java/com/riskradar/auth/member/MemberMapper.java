package com.riskradar.auth.member;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import com.riskradar.common.code.IndustryGroup;

/** 회원 매퍼 (MyBatis, SQL은 resources/mapper/auth/MemberMapper.xml). 회원을 읽을 때 담당 업종도 함께 읽는다 */
@Mapper
public interface MemberMapper {

    Optional<Member> findById(long id);

    Optional<Member> findByKakaoId(long kakaoId);

    /**
     * 활동 중인 관리자 목록을 행 잠금과 함께 읽는다 ({@code FOR UPDATE}).
     * 관리자 두 명이 동시에 탈퇴해 관리자가 0명이 되는 것을 막는다 (마지막 관리자 확인).
     */
    List<Member> findActiveAdminsForUpdate();

    /** 새 회원. 만든 id를 {@code member.id}에 채운다 */
    int insert(Member member);

    /** 회원 행만 저장한다 (담당 업종은 {@link #save}) */
    int update(Member member);

    int deleteIndustryGroups(long memberId);

    int insertIndustryGroups(@Param("memberId") long memberId, @Param("groups") Set<IndustryGroup> groups);

    /** 회원 행과 담당 업종을 함께 저장한다. 담당 업종은 지우고 다시 넣는다 (몇 개뿐) */
    default void save(Member member) {
        update(member);
        deleteIndustryGroups(member.getId());
        if (!member.getIndustryGroups().isEmpty()) {
            insertIndustryGroups(member.getId(), member.getIndustryGroups());
        }
    }
}
