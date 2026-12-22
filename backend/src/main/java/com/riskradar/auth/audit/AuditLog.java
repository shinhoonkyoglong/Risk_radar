package com.riskradar.auth.audit;

import java.time.LocalDateTime;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 감사 로그 한 건. 개인정보(닉네임·IP·요청 본문)는 넣지 않는다. 저장은 {@link AuditLogMapper} (MyBatis). */
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    static final int REQUEST_URI_MAX = 300;
    static final int TARGET_ID_MAX = 40;

    private Long id;

    private Long memberId;

    private AuditAction action;

    private String httpMethod;

    private String requestUri;

    private String targetId;

    private int resultStatus;

    private LocalDateTime createdAt;

    public static AuditLog of(Long memberId, AuditAction action, String httpMethod, String requestUri,
            String targetId, int resultStatus, LocalDateTime createdAt) {
        AuditLog log = new AuditLog();
        log.memberId = memberId;
        log.action = action;
        log.httpMethod = httpMethod;
        log.requestUri = truncate(requestUri, REQUEST_URI_MAX);
        log.targetId = truncate(targetId, TARGET_ID_MAX);
        log.resultStatus = resultStatus;
        log.createdAt = createdAt;
        return log;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
