package com.riskradar.pipeline;

import java.util.ArrayList;
import java.util.List;

/**
 * Job 한 번의 처리 결과. batch_job_log의 건수·메시지로 남는다.
 *
 * @param read     읽은 건수 (API 응답·대상 기업 수)
 * @param written  DB에 쓴 건수
 * @param failed   처리하지 못한 건수
 * @param warnings 실패는 아니지만 확인이 필요한 것 (매핑 없음 등)
 * @param heldReason 품질 게이트가 반영을 멈췄으면 그 이유 (batch_job_log.status = HELD). 정상이면 null
 */
public record JobResult(long read, long written, long failed, List<String> warnings, String heldReason) {

    private static final int MESSAGE_MAX = 500;

    /** batch_job_log.message (VARCHAR(500)) 에 들어갈 요약 */
    public String summary() {
        if (warnings.isEmpty()) {
            return null;
        }
        String joined = warnings.size() + "건 확인 필요: " + String.join(" / ", warnings);
        return joined.length() <= MESSAGE_MAX ? joined : joined.substring(0, MESSAGE_MAX - 3) + "...";
    }

    /** 처리 중 건수를 모은다 */
    public static class Builder {
        private long read;
        private long written;
        private long failed;
        private final List<String> warnings = new ArrayList<>();
        private String heldReason;

        public Builder read(long n) {
            read += n;
            return this;
        }

        public Builder written(long n) {
            written += n;
            return this;
        }

        public Builder failed(String warning) {
            failed++;
            warnings.add(warning);
            return this;
        }

        public Builder warn(String warning) {
            warnings.add(warning);
            return this;
        }

        /** 품질 게이트 보류. 첫 이유만 남긴다 */
        public Builder hold(String reason) {
            if (heldReason == null) {
                heldReason = reason;
            }
            return this;
        }

        public boolean held() {
            return heldReason != null;
        }

        public JobResult build() {
            return new JobResult(read, written, failed, List.copyOf(warnings), heldReason);
        }
    }
}
