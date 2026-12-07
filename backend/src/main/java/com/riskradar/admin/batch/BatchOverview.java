package com.riskradar.admin.batch;

import java.time.LocalDateTime;
import java.util.List;

import com.riskradar.common.code.JobStatus;

/**
 * 배치 모니터링 첫 화면 (F212).
 *
 * @param schedulerEnabled   정기 실행이 켜져 있는지 (dev 프로필만 켜짐. 꺼져 있으면 관리자가 직접 실행해야 함)
 * @param failureWindowDays  {@link JobOverview#recentFailures()}를 세는 기간 (일)
 * @param jobs               실행할 수 있는 Job 전부. 정기 실행 Job 먼저, 그다음 이름순
 * @param alerts             데이터 신선도 판단에서 지연·보류로 걸린 항목 ({@code DataFreshness.reasons}). 없으면 빈 목록
 */
public record BatchOverview(boolean schedulerEnabled, int failureWindowDays, List<JobOverview> jobs,
        List<String> alerts) {

    /**
     * @param schedule       실행 주기 (정기 실행이 없는 Job은 null)
     * @param running        이 서버에서 지금 실행 중인지
     * @param lastRun        마지막 실행 (한 번도 안 돌았으면 null)
     * @param lastSuccessAt  마지막 성공 시작 시각 (없으면 null)
     * @param recentFailures 최근 {@code failureWindowDays}일 실패 횟수
     */
    public record JobOverview(String jobName, String schedule, boolean running, JobRun lastRun,
            LocalDateTime lastSuccessAt, long recentFailures) {
    }

    /**
     * {@code batch_job_log} 한 행.
     *
     * @param durationSeconds 걸린 시간 (실행 중이면 null)
     * @param message         결과 요약·실패 사유·품질 게이트 보류 사유
     */
    public record JobRun(long id, String jobName, JobStatus status, LocalDateTime startedAt, LocalDateTime endedAt,
            Long durationSeconds, long readCount, long writeCount, long failCount, String message) {
    }
}
