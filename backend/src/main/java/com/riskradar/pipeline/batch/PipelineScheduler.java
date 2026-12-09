package com.riskradar.pipeline.batch;

import java.util.Map;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 정기 실행 (README 6장 배치 스케줄). {@code riskradar.scheduler.enabled=true}인 dev 프로필에서만 동작한다
 * ({@code SchedulingConfig}가 켜질 때만 {@code @Scheduled}가 등록됨).
 */
@Component
public class PipelineScheduler {

    private static final String ZONE = "Asia/Seoul";

    /**
     * 배치 모니터링 화면(F212)에 보여 줄 실행 주기. 아래 {@code @Scheduled}의 cron을 바꾸면 여기도 같이 바꾼다.
     * 여기에 없는 Job(백테스트)은 관리자가 필요할 때만 실행한다.
     */
    public static final Map<String, String> SCHEDULES = Map.of(
            PipelineJobConfig.DISCLOSURE_COLLECT, "3시간마다 (00:05, 03:05, … 21:05)",
            PipelineJobConfig.FINANCIAL_COLLECT, "매일 06:40",
            PipelineJobConfig.RISK_SCORE, "매일 08:10",
            PipelineJobConfig.STOCK_PRICE_COLLECT, "평일 13:30",
            PipelineJobConfig.COMPANY_MASTER, "매주 월요일 06:00");

    private final PipelineJobRunner runner;

    public PipelineScheduler(PipelineJobRunner runner) {
        this.runner = runner;
    }

    /** 기업 마스터: 매주 월요일 06:00 (상장 상태·업종 변경 반영) */
    @Scheduled(cron = "0 0 6 * * MON", zone = ZONE)
    public void companyMaster() {
        runner.run(PipelineJobConfig.COMPANY_MASTER, null, null);
    }

    /**
     * 주가: 평일 13:30, 마지막 저장일 다음 날 ~ 어제. 금융위 API는 기준일 다음 영업일 13시 이후에 갱신되므로
     * (공공데이터포털 주식시세정보) 아침에 받으면 전 영업일 주가가 아직 없다
     */
    @Scheduled(cron = "0 30 13 * * MON-FRI", zone = ZONE)
    public void stockPrice() {
        runner.run(PipelineJobConfig.STOCK_PRICE_COLLECT, null, null);
    }

    /** 재무·감사의견: 매일 06:40, 작년~올해 사업연도. 새 보고서·정정 보고서가 보이면 반영 */
    @Scheduled(cron = "0 40 6 * * *", zone = ZONE)
    public void financial() {
        runner.run(PipelineJobConfig.FINANCIAL_COLLECT, null, null);
    }

    /** 점수: 매일 08:10 (재무 06:40 뒤, 주가는 전날 13:30 수집분까지). 오늘 기준일 하나 */
    @Scheduled(cron = "0 10 8 * * *", zone = ZONE)
    public void riskScore() {
        runner.run(PipelineJobConfig.RISK_SCORE, null, null);
    }

    /** 공시: 3시간마다 (00:05, 03:05, …, 21:05). 마지막 접수일 하루 전 ~ 오늘을 다시 받아 새 공시만 쌓고, 바로 분류 */
    @Scheduled(cron = "0 5 0/3 * * *", zone = ZONE)
    public void disclosure() {
        runner.run(PipelineJobConfig.DISCLOSURE_COLLECT, null, null);
    }
}
