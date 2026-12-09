package com.riskradar.pipeline.batch;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.boot.context.event.ApplicationStartedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import com.riskradar.common.code.JobStatus;

import lombok.extern.slf4j.Slf4j;

/**
 * 모든 파이프라인 Job의 실행 이력을 {@code batch_job_log}에 남긴다 (F212, 10장 데이터 신선도).
 * 시작할 때 RUNNING 행을 만들고, 끝나면 상태·건수·메시지를 채운다.
 * 건수는 Tasklet이 Job ExecutionContext에 넣은 값({@link PipelineJobConfig#record})을 쓴다.
 * <p>실행 중에 서버가 꺼지면 RUNNING 행이 남는다. 서버가 뜰 때(명령줄·스케줄 실행 전) 이런 행을 FAILED로 정리한다
 * (서버는 한 대이고 Job은 이 서버 안에서만 돌기 때문에, 시작 시점의 RUNNING은 모두 끊긴 실행이다).
 * <p>품질 게이트가 반영을 멈췄으면({@link com.riskradar.pipeline.quality.QualityGate}) Job은 끝까지 돌았어도 HELD로 남긴다
 * (10장: 화면에 "검증 실패로 이전 데이터를 표시 중"). 메시지 앞에 보류 이유를 붙인다.
 */
@Slf4j
@Component
public class JobLogListener implements JobExecutionListener {

    static final String LOG_ID = "batchJobLogId";
    static final String READ = "readCount";
    static final String WRITTEN = "writeCount";
    static final String FAILED = "failCount";
    static final String MESSAGE = "message";
    static final String HELD = "heldReason";
    static final String INTERRUPTED = "서버가 종료되어 실행이 중단됨";
    private static final int MESSAGE_MAX = 500;

    private final JdbcTemplate jdbc;

    public JobLogListener(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void beforeJob(JobExecution jobExecution) {
        String jobName = jobExecution.getJobInstance().getJobName();
        GeneratedKeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO batch_job_log (job_name, status, started_at) VALUES (?, ?, ?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, jobName);
            ps.setString(2, JobStatus.RUNNING.name());
            ps.setObject(3, LocalDateTime.now());
            return ps;
        }, key);
        jobExecution.getExecutionContext().putLong(LOG_ID, key.getKey().longValue());
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        ExecutionContext context = jobExecution.getExecutionContext();
        if (!context.containsKey(LOG_ID)) {
            return;
        }
        boolean success = jobExecution.getStatus() == BatchStatus.COMPLETED;
        String held = success ? context.getString(HELD, null) : null;
        String message = success ? context.getString(MESSAGE, null) : failureMessage(jobExecution.getAllFailureExceptions());
        if (held != null) {
            message = "품질 게이트: " + held + ". 반영 중단, 직전 데이터 유지" + (message == null ? "" : " / " + message);
        }
        JobStatus status = !success ? JobStatus.FAILED : held != null ? JobStatus.HELD : JobStatus.SUCCESS;
        jdbc.update("""
                UPDATE batch_job_log
                SET status = ?, ended_at = ?, read_count = ?, write_count = ?, fail_count = ?, message = ?
                WHERE id = ?
                """,
                status.name(),
                LocalDateTime.now(),
                context.getLong(READ, 0L),
                context.getLong(WRITTEN, 0L),
                context.getLong(FAILED, 0L),
                truncate(message),
                context.getLong(LOG_ID));
    }

    @EventListener(ApplicationStartedEvent.class)
    public void closeInterruptedRuns() {
        int closed = jdbc.update("UPDATE batch_job_log SET status = ?, ended_at = ?, message = ? WHERE status = ?",
                JobStatus.FAILED.name(), LocalDateTime.now(), INTERRUPTED, JobStatus.RUNNING.name());
        if (closed > 0) {
            log.warn("중단된 Job 실행 기록 {}건을 FAILED로 정리", closed);
        }
    }

    private static String failureMessage(List<Throwable> failures) {
        if (failures.isEmpty()) {
            return "실패 (원인 미상)";
        }
        Throwable root = failures.get(0);
        return root.getClass().getSimpleName() + ": " + root.getMessage();
    }

    static String truncate(String message) {
        if (message == null || message.length() <= MESSAGE_MAX) {
            return message;
        }
        return message.substring(0, MESSAGE_MAX - 3) + "...";
    }
}
