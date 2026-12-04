package com.riskradar.pipeline.batch;

import java.time.LocalDate;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import lombok.extern.slf4j.Slf4j;

/**
 * 서버를 띄우면서 Job 하나를 바로 실행한다 (로컬 확인·백필용).
 * <pre>
 * ./gradlew bootRun --args='--riskradar.job.run=COMPANY_MASTER'
 * ./gradlew bootRun --args='--riskradar.job.run=STOCK_PRICE_COLLECT --riskradar.job.from=2020-01-02'
 * ./gradlew bootRun --args='--riskradar.job.run=DISCLOSURE_COLLECT --riskradar.job.from=2019-01-01'
 * ./gradlew bootRun --args='--riskradar.job.run=FINANCIAL_COLLECT --riskradar.job.from=2019-01-01'
 * ./gradlew bootRun --args='--riskradar.job.run=RISK_SCORE --riskradar.job.from=2025-12-01'
 * ./gradlew bootRun --args='--riskradar.job.run=BACKTEST'
 * 끝나면 종료: --riskradar.job.exit=true 를 붙인다 (예: 백필 → 점수 → 백테스트를 한 줄로 이어 돌릴 때)
 * 품질 게이트를 확인 후 그대로 반영: --riskradar.quality.force=true
 * 종료 코드: 0 성공, 1 실패, 2 품질 게이트 보류(HELD). 보류면 뒤에 이어진 Job은 실행하지 않는다
 * </pre>
 * 실행이 끝나도 서버는 계속 떠 있다.
 */
@Slf4j
@Component
public class PipelineCommandLineRunner implements ApplicationRunner {

    private final PipelineJobRunner runner;
    private final Environment environment;
    private final ApplicationContext context;
    private final JdbcTemplate jdbc;

    public PipelineCommandLineRunner(PipelineJobRunner runner, Environment environment, ApplicationContext context,
            JdbcTemplate jdbc) {
        this.runner = runner;
        this.environment = environment;
        this.context = context;
        this.jdbc = jdbc;
    }

    @Override
    public void run(ApplicationArguments args) {
        String jobs = environment.getProperty("riskradar.job.run");
        if (!StringUtils.hasText(jobs)) {
            return;
        }
        LocalDate from = date("riskradar.job.from");
        LocalDate to = date("riskradar.job.to");
        // 쉼표로 여러 개: COMPANY_MASTER,STOCK_PRICE_COLLECT (앞이 실패하거나 보류되면 멈춤)
        int code = 0;
        for (String job : jobs.split(",")) {
            log.info("명령줄 실행: {} (from={}, to={})", job.trim(), from, to);
            if (!runner.run(job.trim(), from, to)) {
                log.warn("{} 실패. batch_job_log를 확인하세요", job.trim());
                code = 1;
                break;
            }
            if (lastHeld(job.trim())) {
                log.warn("{} 품질 게이트 보류. 이어지는 Job은 실행하지 않습니다 (확인 후 반영: --riskradar.quality.force=true)",
                        job.trim());
                code = 2;
                break;
            }
        }
        // --riskradar.job.exit=true: 실행이 끝나면 서버를 띄워 두지 않고 종료 (명령 여러 개를 이어 붙여 돌릴 때)
        if (environment.getProperty("riskradar.job.exit", Boolean.class, false)) {
            log.info("명령줄 실행 끝, 종료 (exit {})", code);
            int exitCode = code;
            System.exit(SpringApplication.exit(context, () -> exitCode));
        }
    }

    /** 방금 끝난 실행이 품질 게이트 보류였나 (batch_job_log) */
    private boolean lastHeld(String job) {
        java.util.List<String> status = jdbc.queryForList(
                "SELECT status FROM batch_job_log WHERE job_name = ? ORDER BY id DESC LIMIT 1", String.class, job);
        return !status.isEmpty() && "HELD".equals(status.get(0));
    }

    private LocalDate date(String key) {
        String value = environment.getProperty(key);
        return StringUtils.hasText(value) ? LocalDate.parse(value) : null;
    }
}
