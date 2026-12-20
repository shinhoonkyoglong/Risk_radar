package com.riskradar.common.exception;

import org.springframework.http.HttpStatus;

/**
 * 공통 에러 코드. 응답의 {@code error.code}로 나간다.
 * <p>영역별 코드는 여기에 추가한다 (추가는 자유, 이름 변경·삭제는 합의).
 */
public enum ErrorCode {
    // 공통
    INVALID_REQUEST(HttpStatus.BAD_REQUEST, "요청 값이 올바르지 않습니다."),
    UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다."),
    FORBIDDEN(HttpStatus.FORBIDDEN, "권한이 없습니다."),
    NOT_FOUND(HttpStatus.NOT_FOUND, "요청한 대상을 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 방식입니다."),
    CONFLICT(HttpStatus.CONFLICT, "현재 상태에서는 처리할 수 없습니다."),
    INTERNAL_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "서버 오류가 발생했습니다."),

    // 기업
    COMPANY_NOT_FOUND(HttpStatus.NOT_FOUND, "기업을 찾을 수 없습니다."),
    PORTFOLIO_LIMIT_EXCEEDED(HttpStatus.CONFLICT, "담당 기업은 50곳까지 등록할 수 있습니다."),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "알림을 찾을 수 없습니다."),
    MEMO_NOT_FOUND(HttpStatus.NOT_FOUND, "메모를 찾을 수 없습니다."),

    // AI 요약 (docs/service-design.md 5-6)
    AI_SUMMARY_NOT_READY(HttpStatus.CONFLICT, "점수 계산 전인 기업은 요약할 수 없습니다."),
    AI_NOT_CONFIGURED(HttpStatus.SERVICE_UNAVAILABLE, "AI 기능이 설정되지 않았습니다. 관리자에게 문의해 주세요."),
    AI_SUMMARY_FAILED(HttpStatus.BAD_GATEWAY, "AI 요약을 만들지 못했습니다. 잠시 뒤 다시 시도해 주세요."),

    // AI 챗봇 (docs/service-design.md 5-7)
    AI_CHAT_FAILED(HttpStatus.BAD_GATEWAY, "답변을 만들지 못했습니다. 잠시 뒤 다시 시도해 주세요."),
    CHAT_LIMIT_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "오늘 할 수 있는 질문을 모두 썼습니다. 내일 다시 이용해 주세요."),

    // 관리자: 분류 규칙·검수 (F214)
    CLASSIFICATION_RULE_NOT_FOUND(HttpStatus.NOT_FOUND, "분류 규칙을 찾을 수 없습니다."),
    REVIEW_EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "확인이 필요한 이벤트를 찾을 수 없습니다. 이미 처리됐을 수 있습니다."),
    CLASSIFICATION_RUNNING(HttpStatus.CONFLICT, "공시 분류가 실행 중입니다. 잠시 뒤 다시 시도해 주세요."),

    // 인증·회원 (docs/service-design.md)
    KAKAO_AUTH_FAILED(HttpStatus.UNAUTHORIZED, "카카오 로그인에 실패했습니다. 다시 시도해 주세요."),
    INVALID_REFRESH_TOKEN(HttpStatus.UNAUTHORIZED, "로그인이 만료되었습니다. 다시 로그인해 주세요."),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "회원을 찾을 수 없습니다."),
    ONBOARDING_REQUIRED(HttpStatus.FORBIDDEN, "추가 정보 입력이 필요합니다."),
    LAST_ADMIN(HttpStatus.CONFLICT, "마지막 관리자는 탈퇴할 수 없습니다.");

    private final HttpStatus status;
    private final String message;

    ErrorCode(HttpStatus status, String message) {
        this.status = status;
        this.message = message;
    }

    public HttpStatus status() {
        return status;
    }

    public String message() {
        return message;
    }
}
