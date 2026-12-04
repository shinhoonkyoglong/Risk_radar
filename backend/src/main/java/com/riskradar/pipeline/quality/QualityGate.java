package com.riskradar.pipeline.quality;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * 품질 게이트 (F208). 외부 데이터를 반영하기 <b>전에</b> 건수·누락값·값 범위를 검사하고, 이상하면 그 묶음을 반영하지 않는다.
 * 반영하지 않으면 직전 데이터가 그대로 남고, Job은 HELD로 기록된다 (화면: "검증 실패로 이전 데이터를 표시 중").
 * <p>검사는 DB를 쓰지 않는 순수 함수다. 기준값(직전 건수 등)은 호출하는 쪽이 SQL로 구해 넘긴다.
 * <table>
 *   <tr><th>데이터</th><th>검사</th><th>기준</th></tr>
 *   <tr><td>주가 (하루치)</td><td>건수 급감</td><td>직전 5거래일 건수 중앙값의 70% 미만 (중앙값 50건 이상일 때)</td></tr>
 *   <tr><td></td><td>값 범위</td><td>종가 0 이하가 있거나, 전일 대비 ±30%(가격제한폭)를 넘는 종목이 5% 초과</td></tr>
 *   <tr><td>주가 (최근 400일)</td><td>날짜 공백</td><td>영업일인데 행이 없거나 기간 중앙값의 70% 미만인 날 (경고, 반영은 막지 않음)</td></tr>
 *   <tr><td>재무 (연도별 최신 행)</td><td>건수 급감</td><td>이미 저장된 최신 행 수의 70% 미만 (기존 100행 이상일 때)</td></tr>
 *   <tr><td></td><td>누락값</td><td>자산총계 NULL 비율 20% 초과</td></tr>
 *   <tr><td>점수 (기준일 하루)</td><td>등급 급변</td><td>직전 계산 대비 등급이 바뀐 기업 15% 초과 (평소 하루 0.2% 안팎).
 *       직전 정기 실행도 보류였으면 실제 변화로 보고 반영</td></tr>
 * </table>
 * 사람이 확인한 뒤 그대로 반영하려면 명령줄에 {@code --riskradar.quality.force=true}를 붙인다 (보류 대신 경고로 남김).
 */
public final class QualityGate {

    static final double COUNT_DROP_RATIO = 0.7;
    public static final int STOCK_MIN_BASELINE = 50;
    static final BigDecimal PRICE_LIMIT_PERCENT = new BigDecimal("30");
    static final double PRICE_JUMP_MAX_SHARE = 0.05;
    public static final int FINANCIAL_MIN_BASELINE = 100;
    static final double NULL_MAX_SHARE = 0.20;
    static final double GRADE_CHANGE_MAX_SHARE = 0.15;
    static final int GRADE_CHANGE_MIN_COMPANIES = 20;

    private QualityGate() {
    }

    /** 건수 급감. 기준이 너무 작으면(처음 실행·테스트 데이터) 검사하지 않는다 */
    public static Optional<String> countDrop(String what, long baseline, long current, long minBaseline) {
        if (baseline < minBaseline || current >= baseline * COUNT_DROP_RATIO) {
            return Optional.empty();
        }
        return Optional.of(what + " 건수 급감 (" + baseline + " → " + current + ")");
    }

    /** 중앙값 (직전 며칠 건수의 기준값) */
    public static long median(Collection<Long> counts) {
        List<Long> sorted = new ArrayList<>(counts);
        if (sorted.isEmpty()) {
            return 0;
        }
        sorted.sort(null);
        return sorted.get(sorted.size() / 2);
    }

    /**
     * 주가 값 범위. 종가가 0 이하이거나, 전일 종가가 있는 종목 중 가격제한폭(±30%)을 넘게 움직인 종목이 많으면 단위·기준일 오류로 본다.
     *
     * @param today    corp_code → 오늘 종가
     * @param previous corp_code → 직전 거래일 종가
     */
    public static Optional<String> priceRange(String what, Map<String, BigDecimal> today, Map<String, BigDecimal> previous) {
        long nonPositive = today.values().stream().filter(Objects::nonNull).filter(p -> p.signum() <= 0).count();
        if (nonPositive > 0) {
            return Optional.of(what + " 종가 0 이하 " + nonPositive + "건");
        }
        int compared = 0;
        int jumps = 0;
        for (Map.Entry<String, BigDecimal> e : today.entrySet()) {
            BigDecimal before = previous.get(e.getKey());
            if (before == null || before.signum() <= 0 || e.getValue() == null) {
                continue;
            }
            compared++;
            BigDecimal change = e.getValue().subtract(before).multiply(BigDecimal.valueOf(100))
                    .divide(before, 2, java.math.RoundingMode.HALF_UP).abs();
            if (change.compareTo(PRICE_LIMIT_PERCENT) > 0) {
                jumps++;
            }
        }
        if (compared >= STOCK_MIN_BASELINE && jumps > compared * PRICE_JUMP_MAX_SHARE) {
            return Optional.of(what + " 가격제한폭(±30%) 초과 종목 " + jumps + "/" + compared);
        }
        return Optional.empty();
    }

    /** 누락값 비율 */
    public static Optional<String> nullShare(String what, long nulls, long total) {
        if (total == 0 || nulls <= total * NULL_MAX_SHARE) {
            return Optional.empty();
        }
        return Optional.of(what + " 누락 " + nulls + "/" + total);
    }

    /**
     * 날짜 공백: 영업일인데 행이 없거나 기간 중앙값의 70% 미만인 날. 하루치 건수 급감 검사는 "받은 날"만 보므로
     * 수집이 며칠·몇 달을 통째로 건너뛰면 잡지 못한다 (2025-05 ~ 2026-11 주가 18개월 공백을 놓친 사례)
     *
     * @param businessDays 검사할 영업일
     * @param counts       날짜 → 저장된 행 수
     */
    public static List<LocalDate> missingDays(List<LocalDate> businessDays, Map<LocalDate, Long> counts) {
        long baseline = median(counts.values());
        List<LocalDate> missing = new ArrayList<>();
        for (LocalDate day : businessDays) {
            if (counts.getOrDefault(day, 0L) < baseline * COUNT_DROP_RATIO) {
                missing.add(day);
            }
        }
        return missing;
    }

    /** 공백 날짜 요약 (경고 메시지) */
    public static Optional<String> describeMissing(String what, List<LocalDate> missing) {
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        String range = missing.size() == 1 ? missing.get(0).toString()
                : missing.get(0) + " ~ " + missing.get(missing.size() - 1);
        return Optional.of(what + " 빈 영업일 " + missing.size() + "일 (" + range + "), from을 넘겨 다시 수집 필요");
    }

    /** 하루 사이 등급이 바뀐 기업이 너무 많으면 입력 데이터 이상으로 본다 */
    public static Optional<String> gradeSwing(String what, long changed, long compared) {
        if (compared < GRADE_CHANGE_MIN_COMPANIES || changed <= compared * GRADE_CHANGE_MAX_SHARE) {
            return Optional.empty();
        }
        return Optional.of(what + " 등급 변동 " + changed + "/" + compared + "곳");
    }
}
