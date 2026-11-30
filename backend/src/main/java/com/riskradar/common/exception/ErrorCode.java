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

    // 회원 (docs/service-design.md)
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
