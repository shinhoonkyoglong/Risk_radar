package com.riskradar.pipeline.batch;

import java.time.LocalDate;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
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
 * </pre>
 * 실행이 끝나도 서버는 계속 떠 있다.
 */
@Slf4j
@Component
public class PipelineCommandLineRunner implements ApplicationRunner {

    private final PipelineJobRunner runner;
    private final Environment environment;

    public PipelineCommandLineRunner(PipelineJobRunner runner, Environment environment) {
        this.runner = runner;
        this.environment = environment;
    }

    @Override
    public void run(ApplicationArguments args) {
        String jobs = environment.getProperty("riskradar.job.run");
        if (!StringUtils.hasText(jobs)) {
            return;
        }
        LocalDate from = date("riskradar.job.from");
        LocalDate to = date("riskradar.job.to");
        // 쉼표로 여러 개: COMPANY_MASTER,STOCK_PRICE_COLLECT (앞이 실패하면 멈춤)
        for (String job : jobs.split(",")) {
            log.info("명령줄 실행: {} (from={}, to={})", job.trim(), from, to);
            if (!runner.run(job.trim(), from, to)) {
                log.warn("{} 실패. batch_job_log를 확인하세요", job.trim());
                return;
            }
        }
    }

    private LocalDate date(String key) {
        String value = environment.getProperty(key);
        return StringUtils.hasText(value) ? LocalDate.parse(value) : null;
    }
}
