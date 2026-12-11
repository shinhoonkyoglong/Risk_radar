package com.riskradar.api.member;

import java.time.LocalDateTime;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.riskradar.api.chat.ChatService;
import com.riskradar.api.memo.MemoService;
import com.riskradar.api.notification.NotificationService;
import com.riskradar.api.notification.NotificationSettingService;
import com.riskradar.api.portfolio.PortfolioService;
import com.riskradar.auth.kakao.KakaoClient;
import com.riskradar.auth.member.Member;
import com.riskradar.auth.member.MemberMapper;
import com.riskradar.auth.member.MemberRole;
import com.riskradar.auth.token.RefreshTokenMapper;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * 회원 탈퇴 (개인정보 즉시 파기, docs/service-design.md 3장).
 * <ol>
 *   <li>DB 처리를 한 트랜잭션으로 커밋: 회원 익명화, 담당 업종·담당 기업·메모·챗봇 기록·알림·알림 설정·Refresh 토큰 삭제</li>
 *   <li>커밋 뒤 트랜잭션 밖에서 카카오 연결 끊기 (외부 호출 중 DB 커넥션을 잡지 않도록). 실패해도 탈퇴는 완료</li>
 * </ol>
 * 감사 로그는 지우지 않는다 (개인정보 없이 익명 회원 id만 남음).
 */
@Service
public class MemberWithdrawalService {

    private final MemberMapper memberMapper;
    private final RefreshTokenMapper refreshTokenMapper;
    private final PortfolioService portfolioService;
    private final MemoService memoService;
    private final ChatService chatService;
    private final NotificationService notificationService;
    private final NotificationSettingService notificationSettingService;
    private final KakaoClient kakaoClient;
    private final TransactionTemplate transactionTemplate;

    public MemberWithdrawalService(MemberMapper memberMapper, RefreshTokenMapper refreshTokenMapper,
            PortfolioService portfolioService, MemoService memoService, ChatService chatService,
            NotificationService notificationService,
            NotificationSettingService notificationSettingService, KakaoClient kakaoClient,
            TransactionTemplate transactionTemplate) {
        this.memberMapper = memberMapper;
        this.refreshTokenMapper = refreshTokenMapper;
        this.portfolioService = portfolioService;
        this.memoService = memoService;
        this.chatService = chatService;
        this.notificationService = notificationService;
        this.notificationSettingService = notificationSettingService;
        this.kakaoClient = kakaoClient;
        this.transactionTemplate = transactionTemplate;
    }

    public void withdraw(long memberId) {
        Long kakaoId = transactionTemplate.execute(status -> withdrawInDatabase(memberId));
        if (kakaoId != null) {
            kakaoClient.unlink(kakaoId);
        }
    }

    /** @return 연결을 끊을 카카오 회원번호 (DB에서는 이미 지움) */
    private Long withdrawInDatabase(long memberId) {
        // 아래에서 예외가 나면 같이 롤백된다
        refreshTokenMapper.deleteAllByMemberId(memberId);

        Member member = memberMapper.findById(memberId)
                .filter(found -> !found.isWithdrawn())
                .orElseThrow(() -> new BusinessException(ErrorCode.MEMBER_NOT_FOUND));
        if (member.getRole() == MemberRole.ADMIN && isLastActiveAdmin(memberId)) {
            throw new BusinessException(ErrorCode.LAST_ADMIN);
        }

        Long kakaoId = member.getKakaoId();
        member.withdraw(LocalDateTime.now());
        memberMapper.save(member);   // 담당 업종도 같이 지워진다
        portfolioService.removeAll(memberId);
        memoService.removeAll(memberId);
        chatService.removeAll(memberId);
        notificationService.removeAll(memberId);
        notificationSettingService.remove(memberId);
        return kakaoId;
    }

    private boolean isLastActiveAdmin(long memberId) {
        return memberMapper.findActiveAdminsForUpdate().stream()
                .noneMatch(admin -> admin.getId() != memberId);
    }
}
