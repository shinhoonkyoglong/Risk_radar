package com.riskradar.auth.audit;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** 감사 로그 한 건. 개인정보(닉네임·IP·요청 본문)는 넣지 않는다. */
@Entity
@Table(name = "audit_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AuditLog {

    static final int REQUEST_URI_MAX = 300;
    static final int TARGET_ID_MAX = 40;

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long memberId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private AuditAction action;

    @Column(nullable = false)
    private String httpMethod;

    @Column(nullable = false)
    private String requestUri;

    private String targetId;

    @Column(nullable = false)
    private int resultStatus;

    @Column(nullable = false)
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
