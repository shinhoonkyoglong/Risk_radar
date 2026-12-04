package com.riskradar.pipeline.freshness;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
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
     * 주가 수집이 끝났다고 보는 시각. 금융위 API는 기준일 다음 영업일 13시 이후 갱신되고 수집은 평일 13:30이라,
     * 영업일 14시가 지나야 전 영업일 주가가 있어야 한다
     */
    static final LocalTime PRICE_READY_AT = LocalTime.of(14, 0);

    /**
     * 지금 있어야 할 가장 최근 주가 거래일. 영업일 14시 이후면 전 영업일, 그 전(새벽·주말 포함)이면 그보다 하루 더 앞 영업일.
     * 예) 화 15시 → 월, 화 09시 → 지난 금, 토요일 → 목
     *
     * @param previousBusinessDay date보다 앞선 가장 가까운 영업일
     */
    static LocalDate expectedPriceDate(LocalDateTime now, java.util.function.Predicate<LocalDate> isBusinessDay,
            java.util.function.UnaryOperator<LocalDate> previousBusinessDay) {
        LocalDate today = now.toLocalDate();
        LocalDate lastCollect = isBusinessDay.test(today) && !now.toLocalTime().isBefore(PRICE_READY_AT)
                ? today : previousBusinessDay.apply(today);
        return previousBusinessDay.apply(lastCollect);
    }

    /**
     * 지연 판단 (10장 초안 기준). 순수 함수라 단위 테스트 대상.
     *
     * @param priceLagDays      {@link #expectedPriceDate}와 실제 priceBaseDate 사이 영업일 수
     * @param heldJobs          가장 최근 실행이 HELD인 Job 이름들
     */
    static DataFreshness judge(LocalDateTime now, LocalDate scoreBaseDate, LocalDate priceBaseDate, String financialBase,
            Map<String, LocalDateTime> lastSuccessAt, int priceLagDays, List<String> heldJobs) {
        List<String> reasons = new ArrayList<>();
        LocalDateTime disclosure = lastSuccessAt.get("DISCLOSURE_COLLECT");
        if (disclosure == null || Duration.between(disclosure, now).compareTo(DISCLOSURE_MAX_AGE) > 0) {
            reasons.add("공시 수집 6시간 넘게 성공 없음");
        }
        if (priceBaseDate == null) {
            reasons.add("주가 데이터 없음");
        } else if (priceLagDays >= PRICE_MAX_LAG_BUSINESS_DAYS) {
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
