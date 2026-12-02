package com.riskradar.admin.batch;

import java.time.LocalDate;
import java.util.List;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.ApiResponse;
import com.riskradar.pipeline.batch.PipelineJobRunner;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * 관리자 배치 실행 (F212, 합의서 9장). {@code /api/admin/**}는 ADMIN만, 요청은 감사 로그에 자동 기록된다.
 * 실행 이력 조회 화면은 다음 단계에서 추가한다.
 */
@Tag(name = "관리자 - 배치")
@RestController
@RequestMapping("/api/admin/batch/jobs")
public class BatchAdminController {

    private final PipelineJobRunner runner;

    public BatchAdminController(PipelineJobRunner runner) {
        this.runner = runner;
    }

    @Operation(summary = "Job 목록", description = "실행할 수 있는 Job 이름과 실행 중 여부")
    @GetMapping
    public ApiResponse<List<JobSummary>> jobs() {
        return ApiResponse.ok(runner.jobNames().stream()
                .sorted()
                .map(name -> new JobSummary(name, runner.isRunning(name)))
                .toList());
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
