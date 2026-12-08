package com.riskradar.admin.batch;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.riskradar.admin.batch.BatchOverview.JobOverview;
import com.riskradar.admin.batch.BatchOverview.JobRun;
import com.riskradar.common.code.JobStatus;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.riskradar.common.response.PageResponse;
import com.riskradar.pipeline.batch.PipelineJobRunner;
import com.riskradar.pipeline.batch.PipelineScheduler;
import com.riskradar.pipeline.freshness.DataFreshnessService;

/**
 * 배치 모니터링 (F212, 합의서 9장). {@code batch_job_log}를 읽기만 한다. 기록은 {@code JobLogListener}가 남긴다.
 */
@Service
public class BatchMonitorService {

    /** 최근 실패 수를 세는 기간 */
    static final int FAILURE_WINDOW_DAYS = 7;
    static final int MAX_SIZE = 100;

    private static final String COLUMNS = """
            id, job_name, status, started_at, ended_at, read_count, write_count, fail_count, message
            """;

    private static final RowMapper<JobRun> RUN = BatchMonitorService::run;

    private final NamedParameterJdbcTemplate jdbc;
    private final PipelineJobRunner runner;
    private final DataFreshnessService freshnessService;
    private final boolean schedulerEnabled;

    public BatchMonitorService(NamedParameterJdbcTemplate jdbc, PipelineJobRunner runner,
            DataFreshnessService freshnessService,
            @Value("${riskradar.scheduler.enabled:false}") boolean schedulerEnabled) {
        this.jdbc = jdbc;
        this.runner = runner;
        this.freshnessService = freshnessService;
        this.schedulerEnabled = schedulerEnabled;
    }

    /** Job마다 마지막 실행·마지막 성공·최근 실패 수. 정기 실행 Job을 먼저, 그다음 이름순 */
    @Transactional(readOnly = true)
    public BatchOverview overview() {
        Map<String, JobRun> lastRuns = new HashMap<>();
        // Job별 마지막 실행. 상관 서브쿼리(WHERE l.id = (SELECT MAX(id) ... WHERE job_name = l.job_name))는
        // 행마다 서브쿼리를 돌아 실행 기록 3,650행에서 약 1초 → Job별 MAX(id)를 먼저 구해 JOIN (1.3ms, docs/performance.md 5장)
        jdbc.query("""
                SELECT l.id, l.job_name, l.status, l.started_at, l.ended_at, l.read_count, l.write_count, l.fail_count,
                       l.message
                FROM batch_job_log l
                JOIN (SELECT job_name, MAX(id) AS id FROM batch_job_log GROUP BY job_name) last ON last.id = l.id
                """, rs -> {
                    JobRun run = run(rs, 0);
                    lastRuns.put(run.jobName(), run);
                });

        Map<String, LocalDateTime> lastSuccess = new HashMap<>();
        Map<String, Long> recentFailures = new HashMap<>();
        jdbc.query("""
                SELECT job_name,
                       MAX(CASE WHEN status = 'SUCCESS' THEN started_at END) AS last_success_at,
                       SUM(status = 'FAILED' AND started_at >= :since) AS recent_failures
                FROM batch_job_log
                GROUP BY job_name
                """, new MapSqlParameterSource("since", LocalDateTime.now().minusDays(FAILURE_WINDOW_DAYS)), rs -> {
                    String job = rs.getString("job_name");
                    lastSuccess.put(job, rs.getObject("last_success_at", LocalDateTime.class));
                    recentFailures.put(job, rs.getLong("recent_failures"));
                });

        List<JobOverview> jobs = new ArrayList<>();
        for (String job : runner.jobNames()) {
            jobs.add(new JobOverview(job, PipelineScheduler.SCHEDULES.get(job), runner.isRunning(job),
                    lastRuns.get(job), lastSuccess.get(job), recentFailures.getOrDefault(job, 0L)));
        }
        jobs.sort(Comparator.comparing((JobOverview j) -> j.schedule() == null).thenComparing(JobOverview::jobName));
        return new BatchOverview(schedulerEnabled, FAILURE_WINDOW_DAYS, jobs, freshnessService.current().reasons());
    }

    /** 실행 이력. 최근 실행부터, Job·상태로 거를 수 있다 */
    @Transactional(readOnly = true)
    public PageResponse<JobRun> runs(String jobName, JobStatus status, int page, int size) {
        if (page < 0 || size < 1 || size > MAX_SIZE) {
            throw new BusinessException(ErrorCode.INVALID_REQUEST, "page는 0 이상, size는 1~" + MAX_SIZE + "입니다.");
        }
        List<String> conditions = new ArrayList<>();
        MapSqlParameterSource params = new MapSqlParameterSource()
                .addValue("limit", size).addValue("offset", (long) page * size);
        if (jobName != null && !jobName.isBlank()) {
            conditions.add("job_name = :jobName");
            params.addValue("jobName", jobName);
        }
        if (status != null) {
            conditions.add("status = :status");
            params.addValue("status", status.name());
        }
        String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM batch_job_log" + where, params, Long.class);
        List<JobRun> content = jdbc.query("SELECT " + COLUMNS + " FROM batch_job_log" + where
                + " ORDER BY started_at DESC, id DESC LIMIT :limit OFFSET :offset", params, RUN);
        return new PageResponse<>(content, page, size, total == null ? 0 : total);
    }

    private static JobRun run(ResultSet rs, int rowNum) throws SQLException {
        LocalDateTime startedAt = rs.getObject("started_at", LocalDateTime.class);
        LocalDateTime endedAt = rs.getObject("ended_at", LocalDateTime.class);
        return new JobRun(rs.getLong("id"), rs.getString("job_name"), JobStatus.valueOf(rs.getString("status")),
                startedAt, endedAt,
                endedAt == null ? null : Duration.between(startedAt, endedAt).toSeconds(),
                rs.getLong("read_count"), rs.getLong("write_count"), rs.getLong("fail_count"),
                rs.getString("message"));
    }
}
