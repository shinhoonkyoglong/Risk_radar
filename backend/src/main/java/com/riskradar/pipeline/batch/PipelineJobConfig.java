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

import com.riskradar.pipeline.JobResult;
import com.riskradar.pipeline.PipelineProperties;
import com.riskradar.pipeline.company.CompanyMasterService;
import com.riskradar.pipeline.stock.StockPriceCollectService;

/**
 * 파이프라인 Job 정의. Job 이름 = {@code batch_job_log.job_name} (합의서 10장).
 * <p>Step은 Tasklet 하나. 서비스가 자연 키 upsert로 자기 단위마다 바로 커밋하므로 Step을 DB 트랜잭션으로 감싸지 않는다
 * ({@link ResourcelessTransactionManager}). 백필처럼 오래 걸리는 실행이 거대한 트랜잭션 하나가 되지 않도록.
 * <p>Job 파라미터 (모두 선택, 문자열 yyyy-MM-dd): {@code from}, {@code to}. 실행마다 {@code runAt}이 붙어 새 JobInstance가 된다.
 */
@Configuration
@EnableConfigurationProperties(PipelineProperties.class)
public class PipelineJobConfig {

    public static final String COMPANY_MASTER = "COMPANY_MASTER";
    public static final String STOCK_PRICE_COLLECT = "STOCK_PRICE_COLLECT";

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

    private Job job(String name, Function<Map<String, Object>, JobResult> body) {
        Step step = new StepBuilder(name + "_STEP", jobRepository)
                .tasklet((contribution, chunkContext) -> {
                    JobResult result = body.apply(chunkContext.getStepContext().getJobParameters());
                    record(contribution, result);
                    return RepeatStatus.FINISHED;
                }, new ResourcelessTransactionManager())
                .build();
        return new JobBuilder(name, jobRepository)
                .listener(jobLogListener)
                .start(step)
                .build();
    }

    /** 결과 건수를 Job ExecutionContext에 남긴다. {@link JobLogListener}가 batch_job_log에 옮긴다 */
    static void record(StepContribution contribution, JobResult result) {
        ExecutionContext context = contribution.getStepExecution().getJobExecution().getExecutionContext();
        context.putLong(JobLogListener.READ, result.read());
        context.putLong(JobLogListener.WRITTEN, result.written());
        context.putLong(JobLogListener.FAILED, result.failed());
        if (result.summary() != null) {
            context.putString(JobLogListener.MESSAGE, result.summary());
        }
        contribution.incrementWriteCount(result.written());
    }

    static LocalDate date(Map<String, Object> params, String key) {
        Object value = params.get(key);
        return value == null || value.toString().isBlank() ? null : LocalDate.parse(value.toString());
    }
}
