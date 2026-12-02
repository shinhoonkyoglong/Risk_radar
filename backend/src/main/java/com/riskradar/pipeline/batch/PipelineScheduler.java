package com.riskradar.pipeline.batch;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 정기 실행 (README 6장 배치 스케줄). {@code riskradar.scheduler.enabled=true}인 dev 프로필에서만 동작한다
 * ({@code SchedulingConfig}가 켜질 때만 {@code @Scheduled}가 등록됨).
 */
@Component
public class PipelineScheduler {

    private static final String ZONE = "Asia/Seoul";

    private final PipelineJobRunner runner;

    public PipelineScheduler(PipelineJobRunner runner) {
        this.runner = runner;
    }

    /** 기업 마스터: 매주 월요일 06:00 (상장 상태·업종 변경 반영) */
    @Scheduled(cron = "0 0 6 * * MON", zone = ZONE)
    public void companyMaster() {
        runner.run(PipelineJobConfig.COMPANY_MASTER, null, null);
    }

    /** 주가: 평일 07:30, 마지막 저장일 다음 날 ~ 어제 */
    @Scheduled(cron = "0 30 7 * * MON-FRI", zone = ZONE)
    public void stockPrice() {
        runner.run(PipelineJobConfig.STOCK_PRICE_COLLECT, null, null);
    }
}
