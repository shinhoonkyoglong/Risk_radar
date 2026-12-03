package com.riskradar.pipeline.batch;

import java.time.LocalDate;

import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.context.ApplicationContext;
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
 * 끝나면 종료: --riskradar.job.exit=true 를 붙인다 (예: 백필 → 점수 → 백테스트를 한 줄로 이어 돌릴 때)
 * </pre>
 * 실행이 끝나도 서버는 계속 떠 있다.
 */
@Slf4j
@Component
public class PipelineCommandLineRunner implements ApplicationRunner {

    private final PipelineJobRunner runner;
    private final Environment environment;
    private final ApplicationContext context;

    public PipelineCommandLineRunner(PipelineJobRunner runner, Environment environment, ApplicationContext context) {
        this.runner = runner;
        this.environment = environment;
        this.context = context;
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
        boolean ok = true;
        for (String job : jobs.split(",")) {
            log.info("명령줄 실행: {} (from={}, to={})", job.trim(), from, to);
            if (!runner.run(job.trim(), from, to)) {
                log.warn("{} 실패. batch_job_log를 확인하세요", job.trim());
                ok = false;
                break;
            }
        }
        // --riskradar.job.exit=true: 실행이 끝나면 서버를 띄워 두지 않고 종료 (명령 여러 개를 이어 붙여 돌릴 때)
        if (environment.getProperty("riskradar.job.exit", Boolean.class, false)) {
            int code = ok ? 0 : 1;
            log.info("명령줄 실행 끝, 종료 (exit {})", code);
            System.exit(SpringApplication.exit(context, () -> code));
        }
    }

    private LocalDate date(String key) {
        String value = environment.getProperty(key);
        return StringUtils.hasText(value) ? LocalDate.parse(value) : null;
    }
}
