package com.riskradar.pipeline.batch;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;

/**
 * 파이프라인 Job 실행 창구. 스케줄러·관리자 API·명령줄 실행이 모두 이걸 쓴다.
 * <ul>
 *   <li>같은 Job은 동시에 하나만 (이미 돌고 있으면 거절)</li>
 *   <li>비동기 실행은 전용 스레드 하나에서 차례로 (외부 API 한도를 나눠 쓰지 않도록)</li>
 * </ul>
 */
@Slf4j
@Component
public class PipelineJobRunner {

    private final Map<String, Job> jobs;
    private final JobOperator jobOperator;
    private final Set<String> running = ConcurrentHashMap.newKeySet();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread thread = new Thread(r, "pipeline-job");
        thread.setDaemon(true);
        return thread;
    });

    public PipelineJobRunner(List<Job> jobs, JobOperator jobOperator) {
        this.jobs = jobs.stream().collect(Collectors.toMap(Job::getName, Function.identity()));
        this.jobOperator = jobOperator;
    }

    public Set<String> jobNames() {
        return jobs.keySet();
    }

    public boolean exists(String jobName) {
        return jobs.containsKey(jobName);
    }

    public boolean isRunning(String jobName) {
        return running.contains(jobName);
    }

    /** 지금 스레드에서 끝날 때까지 실행. 성공이면 true */
    public boolean run(String jobName, LocalDate from, LocalDate to) {
        Job job = jobs.get(jobName);
        if (job == null) {
            throw new IllegalArgumentException("없는 Job: " + jobName + " (있는 Job: " + jobs.keySet() + ")");
        }
        if (!running.add(jobName)) {
            log.warn("{} 이미 실행 중이라 건너뜀", jobName);
            return false;
        }
        try {
            JobExecution execution = jobOperator.start(job, parameters(from, to));
            boolean success = execution.getStatus() == BatchStatus.COMPLETED;
            log.info("{} 종료: {}", jobName, execution.getStatus());
            return success;
        } catch (Exception e) {
            log.error("{} 실행 실패", jobName, e);
            return false;
        } finally {
            running.remove(jobName);
        }
    }

    /** 백그라운드에서 실행 (관리자 API). 접수됐으면 true, 이미 실행 중이면 false */
    public boolean runAsync(String jobName, LocalDate from, LocalDate to) {
        if (!exists(jobName)) {
            throw new IllegalArgumentException("없는 Job: " + jobName);
        }
        if (isRunning(jobName)) {
            return false;
        }
        executor.submit(() -> run(jobName, from, to));
        return true;
    }

    static JobParameters parameters(LocalDate from, LocalDate to) {
        JobParametersBuilder builder = new JobParametersBuilder()
                .addLocalDateTime(PipelineJobConfig.PARAM_RUN_AT, LocalDateTime.now());
        if (from != null) {
            builder.addString(PipelineJobConfig.PARAM_FROM, from.toString(), false);
        }
        if (to != null) {
            builder.addString(PipelineJobConfig.PARAM_TO, to.toString(), false);
        }
        return builder.toJobParameters();
    }

    @PreDestroy
    void shutdown() {
        executor.shutdownNow();
    }
}
