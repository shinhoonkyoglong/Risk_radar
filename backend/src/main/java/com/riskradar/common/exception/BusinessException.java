package com.riskradar.common.exception;

/** 업무 규칙 위반. {@link GlobalExceptionHandler}가 공통 응답 형식으로 바꾼다. */
public class BusinessException extends RuntimeException {

    private final ErrorCode errorCode;

    public BusinessException(ErrorCode errorCode) {
        super(errorCode.message());
        this.errorCode = errorCode;
    }

    /** 기본 메시지 대신 구체적인 메시지를 내보낼 때. */
    public BusinessException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    public ErrorCode errorCode() {
        return errorCode;
    }
}
