package com.riskradar.pipeline;

/** 수집·가공 중 Job을 실패로 끝내야 하는 오류. 메시지는 batch_job_log.message에 남는다. */
public class PipelineException extends RuntimeException {

    public PipelineException(String message) {
        super(message);
    }

    public PipelineException(String message, Throwable cause) {
        super(message, cause);
    }
}
