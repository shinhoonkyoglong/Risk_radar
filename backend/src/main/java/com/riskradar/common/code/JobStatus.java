package com.riskradar.common.code;

public enum JobStatus {
    RUNNING,
    SUCCESS,
    FAILED,
    /** 품질 게이트로 반영 보류 */
    HELD
}
