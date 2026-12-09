package com.riskradar.pipeline.batch;

import java.time.LocalDate;
import java.util.Map;
import java.util.function.Function;

import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.Step;
import org.springframework.batch.core.step.StepContribution;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.batch.infrastructure.repeat.RepeatStatus;
import org.springframework.batch.infrastructure.support.transaction.ResourcelessTransactionManager;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import lombok.extern.slf4j.Slf4j;

import com.riskradar.common.classification.ClassificationSummary;
import com.riskradar.common.classification.EventClassificationService;
import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineProperties;
import com.riskradar.pipeline.company.CompanyMasterService;
import com.riskradar.pipeline.disclosure.DisclosureCollectService;
import com.riskradar.pipeline.financial.FinancialCollectService;
import com.riskradar.pipeline.backtest.BacktestService;
import com.riskradar.pipeline.score.RiskScoreService;
import com.riskradar.pipeline.stock.StockPriceCollectService;

/**
 * 파이프라인 Job 정의. Job 이름 = {@code batch_job_log.job_name} (합의서 10장).
 * <p>Step은 Tasklet 하나. 서비스가 자연 키 upsert로 자기 단위마다 바로 커밋하므로 Step을 DB 트랜잭션으로 감싸지 않는다
 * ({@link ResourcelessTransactionManager}). 백필처럼 오래 걸리는 실행이 거대한 트랜잭션 하나가 되지 않도록.
 * <p>공시 수집은 Step이 둘: 수집 → 분류. 분류를 수집과 다른 Step에서 부르는 이유는 합의서 4-4 (수집이 커밋된 뒤 분류).
 * <p>Job 파라미터 (모두 선택, 문자열 yyyy-MM-dd): {@code from}, {@code to}. 실행마다 {@code runAt}이 붙어 새 JobInstance가 된다.
 */
@Slf4j
@Configuration
@EnableConfigurationProperties(PipelineProperties.class)
public class PipelineJobConfig {

    public static final String COMPANY_MASTER = "COMPANY_MASTER";
    public static final String STOCK_PRICE_COLLECT = "STOCK_PRICE_COLLECT";
    public static final String DISCLOSURE_COLLECT = "DISCLOSURE_COLLECT";
    public static final String FINANCIAL_COLLECT = "FINANCIAL_COLLECT";
    public static final String RISK_SCORE = "RISK_SCORE";
    public static final String BACKTEST = "BACKTEST";

    static final String PARAM_FROM = "from";
    static final String PARAM_TO = "to";
    static final String PARAM_RUN_AT = "runAt";

    private final JobRepository jobRepository;
    private final JobLogListener jobLogListener;

    public PipelineJobConfig(JobRepository jobRepository, JobLogListener jobLogListener) {
        this.jobRepository = jobRepository;
        this.jobLogListener = jobLogListener;
    }

    @Bean
    public Job companyMasterJob(CompanyMasterService service) {
        return job(COMPANY_MASTER, params -> service.run());
    }

    @Bean
    public Job stockPriceCollectJob(StockPriceCollectService service) {
        return job(STOCK_PRICE_COLLECT, params -> service.collect(date(params, PARAM_FROM), date(params, PARAM_TO)));
    }

    @Bean
    public Job financialCollectJob(FinancialCollectService service) {
        return job(FINANCIAL_COLLECT, params -> service.collect(date(params, PARAM_FROM), date(params, PARAM_TO)));
    }

    /** 백테스트: 관리자가 필요할 때 실행 (스케줄 없음) */
    @Bean
    public Job backtestJob(BacktestService service) {
        return job(BACKTEST, params -> service.run(date(params, PARAM_FROM), date(params, PARAM_TO)));
    }

    /** 점수: 1) 남은 미분류 공시 분류 2) 점수 계산 (4-4). 분류 Step은 공시 수집 Job과 같은 것 */
    @Bean
    public Job riskScoreJob(RiskScoreService service, EventClassificationService classifier) {
        return new JobBuilder(RISK_SCORE, jobRepository)
                .listener(jobLogListener)
                .start(classifyStep(RISK_SCORE + "_CLASSIFY_STEP", classifier))
                .next(step(RISK_SCORE + "_STEP",
                        params -> service.calculate(date(params, PARAM_FROM), date(params, PARAM_TO))))
                .build();
    }

    @Bean
    public Job disclosureCollectJob(DisclosureCollectService service, EventClassificationService classifier) {
        Step collect = step(DISCLOSURE_COLLECT + "_STEP",
                params -> service.collect(date(params, PARAM_FROM), date(params, PARAM_TO)));
        Step classify = classifyStep(DISCLOSURE_COLLECT + "_CLASSIFY_STEP", classifier);
        return new JobBuilder(DISCLOSURE_COLLECT, jobRepository)
                .listener(jobLogListener)
                .start(collect)
                .next(classify)
                .build();
    }

    private Step classifyStep(String name, EventClassificationService classifier) {
        return new StepBuilder(name, jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    appendMessage(contribution, classify(classifier));
                    return RepeatStatus.FINISHED;
                }, new ResourcelessTransactionManager())
                .build();
    }

    /**
     * 미분류 공시 분류. 실패해도 수집 Job은 성공으로 둔다 (4-4 예외 격리: 남은 공시는 다음 호출이 처리).
     * 분류기는 자기 REQUIRES_NEW 트랜잭션을 쓰고, 이 Step은 DB 트랜잭션이 없어 바깥 트랜잭션에 합쳐지지 않는다.
     */
    static String classify(EventClassificationService classifier) {
        try {
            ClassificationSummary s = classifier.classifyPending();
            return "분류: 대상 %d / 이벤트 %d / 검토 필요 %d / 규칙 미해당 %d"
                    .formatted(s.total(), s.classified(), s.needsReview(), s.skipped());
        } catch (RuntimeException e) {
            log.warn("공시 분류 실패 (다음 실행에서 다시 시도)", e);
            return "분류 실패 (다음 실행에서 다시 시도): " + e.getClass().getSimpleName() + " " + e.getMessage();
        }
    }

    private Job job(String name, Function<Map<String, Object>, JobResult> body) {
        return new JobBuilder(name, jobRepository)
                .listener(jobLogListener)
                .start(step(name + "_STEP", body))
                .build();
    }

    private Step step(String name, Function<Map<String, Object>, JobResult> body) {
        return new StepBuilder(name, jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    JobResult result = body.apply(chunkContext.getStepContext().getJobParameters());
                    record(contribution, result);
                    return RepeatStatus.FINISHED;
                }, new ResourcelessTransactionManager())
                .build();
    }

    /** 결과 건수를 Job ExecutionContext에 남긴다. {@link JobLogListener}가 batch_job_log에 옮긴다 */
    static void record(StepContribution contribution, JobResult result) {
        ExecutionContext context = contribution.getStepExecution().getJobExecution().getExecutionContext();
        context.putLong(JobLogListener.READ, result.read());
        context.putLong(JobLogListener.WRITTEN, result.written());
        context.putLong(JobLogListener.FAILED, result.failed());
        if (result.heldReason() != null) {
            context.putString(JobLogListener.HELD, result.heldReason());
        }
        if (result.summary() != null) {
            appendMessage(contribution, result.summary());   // 앞 Step(분류)이 남긴 메시지가 있으면 이어 붙인다
        }
        contribution.incrementWriteCount(result.written());
    }

    /** 앞 Step이 남긴 메시지 뒤에 이어 붙인다 (길이는 {@link JobLogListener}가 자름) */
    static void appendMessage(StepContribution contribution, String text) {
        ExecutionContext context = contribution.getStepExecution().getJobExecution().getExecutionContext();
        String before = context.getString(JobLogListener.MESSAGE, null);
        context.putString(JobLogListener.MESSAGE, before == null ? text : before + " / " + text);
    }

    static LocalDate date(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value == null || value.toString().isBlank() ? null : LocalDate.parse(value.toString());
    }
}
