package com.riskradar.pipeline.freshness;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 데이터 신선도 (합의서 10장 {@code GET /api/system/status}의 내용). 기준일 산출과 지연 판단은 파이프라인(신훈교),
 * API는 서비스(이승엽)가 {@link DataFreshnessService#current()}를 불러 그대로 내려준다.
 *
 * @param scoreBaseDate  가장 최근 점수 기준일
 * @param priceBaseDate  가장 최근 주가 거래일 (당일 데이터가 없어 항상 전 영업일 이전, 근거 C)
 * @param financialBase  가장 최근 공시된 분기 (예: "2026Q3")
 * @param lastSuccessAt  Job 이름 → 마지막 성공 시각 (수집한 시각)
 * @param delayed        지연 기준을 넘긴 데이터가 있음
 * @param held           가장 최근 실행이 품질 게이트로 보류된 Job이 있음
 * @param message        화면 상단 안내 문구 (문제 없으면 null)
 * @param reasons        지연·보류된 항목 (관리자 화면·로그용)
 */
public record DataFreshness(LocalDate scoreBaseDate, LocalDate priceBaseDate, String financialBase,
        Map<String, LocalDateTime> lastSuccessAt, boolean delayed, boolean held, String message, List<String> reasons) {

    static final String DELAYED_MESSAGE = "일부 데이터 수집이 지연되고 있어요";
    static final String HELD_MESSAGE = "검증 실패로 이전 데이터를 표시 중이에요";
    /** 공시: 마지막 성공 후 6시간 */
    static final Duration DISCLOSURE_MAX_AGE = Duration.ofHours(6);
    /** 점수: 마지막 성공 후 1일 (+ 실행 여유 2시간) */
    static final Duration SCORE_MAX_AGE = Duration.ofHours(26);
    /** 주가: 기대 거래일보다 이만큼 영업일이 밀리면 지연 */
    static final int PRICE_MAX_LAG_BUSINESS_DAYS = 2;

    /**
     * 지연 판단 (10장 초안 기준). 순수 함수라 단위 테스트 대상.
     *
     * @param expectedPriceDate 지금 있어야 할 가장 최근 거래일 (오늘 기준 전 영업일)
     * @param priceLagDays      expectedPriceDate와 실제 priceBaseDate 사이 영업일 수
     * @param heldJobs          가장 최근 실행이 HELD인 Job 이름들
     */
    static DataFreshness judge(LocalDateTime now, LocalDate scoreBaseDate, LocalDate priceBaseDate, String financialBase,
            Map<String, LocalDateTime> lastSuccessAt, int priceLagDays, List<String> heldJobs) {
        List<String> reasons = new ArrayList<>();
        LocalDateTime disclosure = lastSuccessAt.get("DISCLOSURE_COLLECT");
        if (disclosure == null || Duration.between(disclosure, now).compareTo(DISCLOSURE_MAX_AGE) > 0) {
            reasons.add("공시 수집 6시간 넘게 성공 없음");
        }
        if (priceBaseDate == null || priceLagDays >= PRICE_MAX_LAG_BUSINESS_DAYS) {
            reasons.add("주가 " + priceLagDays + "영업일 지연");
        }
        LocalDateTime score = lastSuccessAt.get("RISK_SCORE");
        if (score == null || Duration.between(score, now).compareTo(SCORE_MAX_AGE) > 0) {
            reasons.add("점수 1일 넘게 성공 없음");
        }
        boolean delayed = !reasons.isEmpty();
        heldJobs.forEach(job -> reasons.add(job + " 품질 게이트 보류"));
        boolean held = !heldJobs.isEmpty();
        String message = held ? HELD_MESSAGE : delayed ? DELAYED_MESSAGE : null;
        return new DataFreshness(scoreBaseDate, priceBaseDate, financialBase, Map.copyOf(lastSuccessAt), delayed, held,
                message, List.copyOf(reasons));
    }
}
