package com.riskradar.pipeline.batch;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Component;

import com.riskradar.common.code.JobStatus;

/**
 * 모든 파이프라인 Job의 실행 이력을 {@code batch_job_log}에 남긴다 (F212, 10장 데이터 신선도).
 * 시작할 때 RUNNING 행을 만들고, 끝나면 상태·건수·메시지를 채운다.
 * 건수는 Tasklet이 Job ExecutionContext에 넣은 값({@link PipelineJobConfig#record})을 쓴다.
 */
@Component
public class JobLogListener implements JobExecutionListener {

    static final String LOG_ID = "batchJobLogId";
    static final String READ = "readCount";
    static final String WRITTEN = "writeCount";
    static final String FAILED = "failCount";
    static final String MESSAGE = "message";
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
        String message = success ? context.getString(MESSAGE, null) : failureMessage(jobExecution.getAllFailureExceptions());
        jdbc.update("""
                UPDATE batch_job_log
                SET status = ?, ended_at = ?, read_count = ?, write_count = ?, fail_count = ?, message = ?
                WHERE id = ?
                """,
                (success ? JobStatus.SUCCESS : JobStatus.FAILED).name(),
                LocalDateTime.now(),
                context.getLong(READ, 0L),
                context.getLong(WRITTEN, 0L),
                context.getLong(FAILED, 0L),
                truncate(message),
                context.getLong(LOG_ID));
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
