package com.riskradar.auth.audit;

import java.time.LocalDateTime;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import com.riskradar.auth.AuthMember;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;

/**
 * 감사 로그 저장 (docs/service-design.md 4장).
 * <ul>
 *   <li>별도 트랜잭션(REQUIRES_NEW): 업무 트랜잭션이 롤백돼도 기록은 남는다</li>
 *   <li>저장이 실패해도 예외를 밖으로 던지지 않는다: 기록 실패가 업무 요청을 실패시키지 않는다</li>
 * </ul>
 */
@Slf4j
@Component
public class AuditLogRecorder {

    private static final String MEMBER_ID_ATTRIBUTE = AuditLogRecorder.class.getName() + ".memberId";

    private final AuditLogRepository auditLogRepository;
    private final TransactionTemplate requiresNew;

    public AuditLogRecorder(AuditLogRepository auditLogRepository, PlatformTransactionManager transactionManager) {
        this.auditLogRepository = auditLogRepository;
        this.requiresNew = new TransactionTemplate(transactionManager);
        this.requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    /**
     * 로그인처럼 요청 시점에는 인증 정보가 없는 요청에서, 누가 했는지 컨트롤러가 알려 준다.
     * 같은 요청이 끝날 때 기록에 쓰인다.
     */
    public static void setMemberId(long memberId) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(MEMBER_ID_ATTRIBUTE, memberId, RequestAttributes.SCOPE_REQUEST);
        }
    }

    public void record(HttpServletRequest request, AuditAction action, String targetId, int status) {
        try {
            AuditLog entry = AuditLog.of(memberId(request), action, request.getMethod(), request.getRequestURI(),
                    targetId, status, LocalDateTime.now());
            requiresNew.executeWithoutResult(tx -> auditLogRepository.save(entry));
        } catch (RuntimeException e) {
            log.warn("감사 로그 저장 실패: action={}, uri={}, status={}: {}",
                    action, request.getRequestURI(), status, e.getMessage());
        }
    }

    private static Long memberId(HttpServletRequest request) {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof AuthMember member) {
            return member.id();
        }
        return request.getAttribute(MEMBER_ID_ATTRIBUTE) instanceof Long id ? id : null;
    }
}
