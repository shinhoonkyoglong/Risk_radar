package com.riskradar.admin.batch;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.admin.batch.BatchOverview.JobRun;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.common.code.JobStatus;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.ApiResponse;
import com.riskradar.common.response.PageResponse;
import com.riskradar.pipeline.batch.PipelineJobRunner;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 관리자 배치 모니터링·실행 (F212, 합의서 9장). {@code /api/admin/**}는 ADMIN만, 요청은 감사 로그에 자동 기록된다.
 */
@Tag(name = "관리자 - 배치")
@RestController
@RequestMapping("/api/admin/batch/jobs")
public class BatchAdminController {

    private final PipelineJobRunner runner;
    private final BatchMonitorService monitor;

    public BatchAdminController(PipelineJobRunner runner, BatchMonitorService monitor) {
        this.runner = runner;
        this.monitor = monitor;
    }

    @Operation(summary = "Job 현황", description = """
            Job마다 실행 주기, 실행 중 여부, 마지막 실행(상태·처리·실패 건수·메시지), 마지막 성공 시각, 최근 7일 실패 수.
            정기 실행 Job 먼저. 데이터 신선도에서 지연·보류로 걸린 항목은 alerts.""")
    @GetMapping
    public ApiResponse<BatchOverview> jobs() {
        return ApiResponse.ok(monitor.overview());
    }

    @Operation(summary = "실행 이력", description = "batch_job_log를 최근 실행부터. jobName·status로 거를 수 있다. size는 1~100.")
    @GetMapping("/runs")
    public ApiResponse<PageResponse<JobRun>> runs(@RequestParam(required = false) String jobName,
            @RequestParam(required = false) JobStatus status,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(monitor.runs(jobName, status, page, size));
    }

    @Operation(summary = "Job 실행", description = "백그라운드에서 실행하고 바로 202를 돌려준다. 결과는 batch_job_log. "
            + "from·to(yyyy-MM-dd)는 선택: 주가 수집은 기본 '마지막 저장일 다음 날 ~ 어제', 백필은 from=2020-01-02. "
            + "같은 Job이 이미 실행 중이면 409.")
    @Audited(action = AuditAction.ADMIN_JOB_RUN, target = "jobName")
    @PostMapping("/{jobName}/runs")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public ApiResponse<JobSummary> run(@PathVariable String jobName,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
        if (!runner.exists(jobName)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "없는 Job입니다: " + jobName);
        }
        if (from != null && to != null && from.isAfter(to)) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "from이 to보다 늦습니다.");
        }
        if (!runner.runAsync(jobName, from, to)) {
            throw new BusinessException(ErrorCode.CONFLICT, jobName + "이(가) 이미 실행 중입니다.");
        }
        return ApiResponse.ok(new JobSummary(jobName, true));
    }

    public record JobSummary(String jobName, boolean running) {
    }
}
