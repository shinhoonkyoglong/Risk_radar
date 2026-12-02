package com.riskradar.api.member;

import java.time.LocalDateTime;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.auth.member.Member;
import com.riskradar.auth.member.MemberRepository;
import com.riskradar.auth.member.MemberStatus;
import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/** 내 정보 조회·추가 정보 입력·수정 (F103, F104). 탈퇴는 {@link MemberWithdrawalService}. */
@Service
public class MemberService {

    private final MemberRepository memberRepository;

    public MemberService(MemberRepository memberRepository) {
        this.memberRepository = memberRepository;
    }

    @Transactional(readOnly = true)
    public Member getMe(long memberId) {
        return find(memberId);
    }

    /** 최초 로그인 후 추가 정보 입력 → {@code ACTIVE}. 이미 끝난 회원이면 409. */
    @Transactional
    public Member completeOnboarding(long memberId, String department, Set<IndustryGroup> industryGroups) {
        Member member = find(memberId);
        if (member.getStatus() != MemberStatus.PENDING) {
            throw new BusinessException(ErrorCode.CONFLICT, "이미 추가 정보를 입력했습니다.");
        }
        member.completeOnboarding(department.strip(), industryGroups, LocalDateTime.now());
        return member;
    }

    @Transactional
    public Member updateProfile(long memberId, String department, Set<IndustryGroup> industryGroups) {
        Member member = find(memberId);
        member.updateProfile(department.strip(), industryGroups);
        return member;
    }

    private Member find(long memberId) {
        return memberRepository.findById(memberId)
                .filter(member -> !member.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
    }
}
