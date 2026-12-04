package com.riskradar.pipeline.backtest;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.riskradar.common.code.RiskGrade;
import com.riskradar.pipeline.company.TargetCompanies.TargetCompany;

/**
 * 백테스트 지표 (합의서 6-4, 13장). DB를 쓰지 않는 순수 계산.
 * <ul>
 *   <li><b>정답</b>: 대상 기업 목록의 note. "부실: 2025-04-10 …"이면 그 날짜가 부실 발생일(첫 신호일), "정상: …"이면 정상</li>
 *   <li><b>탐지</b>: 부실 기업이 발생일 전 {@value #LOOKBACK_DAYS}일 안의 기준일에 기준 등급 이상이었으면 탐지.
 *       평가 기간에 그만큼의 기준일이 없는(발생일이 너무 이른·늦은) 기업은 뺀다</li>
 *   <li><b>선행 일수</b>: 발생일 − 그 창 안에서 처음 기준 등급 이상이 된 날</li>
 *   <li><b>오경보</b>: 정상 기업이 평가 기간 중 한 번이라도 기준 등급 이상이었으면 오경보</li>
 * </ul>
 */
public final class BacktestMetrics {

    /** 부실 발생 전 몇 일 안에 잡았는지 본다 */
    static final int LOOKBACK_DAYS = 365;
    private static final Pattern DISTRESS = Pattern.compile("^부실:\\s*(\\d{4}-\\d{2}-\\d{2})");

    private BacktestMetrics() {
    }

    public record Label(String corpCode, String corpName, LocalDate distressDate) {

        boolean distressed() {
            return distressDate != null;
        }
    }

    /** note가 "부실: 날짜" 또는 "정상"으로 시작하는 기업만 정답으로 쓴다 */
    public static List<Label> labels(List<TargetCompany> targets) {
        List<Label> labels = new ArrayList<>();
        for (TargetCompany t : targets) {
            String note = t.note() == null ? "" : t.note().strip();
            Matcher m = DISTRESS.matcher(note);
            if (m.find()) {
                labels.add(new Label(t.corpCode(), t.corpName(), LocalDate.parse(m.group(1))));
            } else if (note.startsWith("정상")) {
                labels.add(new Label(t.corpCode(), t.corpName(), null));
            }
        }
        return labels;
    }

    /**
     * @param grades  기업 → (기준일 → 등급)
     * @param from    평가 기간 시작 (첫 기준일)
     * @param to      평가 기간 끝
     */
    public static Result evaluate(List<Label> labels, Map<String, NavigableMap<LocalDate, RiskGrade>> grades,
            LocalDate from, LocalDate to, RiskGrade threshold) {
        int distressed = 0;
        int detected = 0;
        long leadSum = 0;
        int normal = 0;
        int falseAlarms = 0;
        List<String> missed = new ArrayList<>();
        for (Label label : labels) {
            NavigableMap<LocalDate, RiskGrade> series = grades.get(label.corpCode());
            if (label.distressed()) {
                LocalDate windowStart = label.distressDate().minusDays(LOOKBACK_DAYS);
                if (windowStart.isBefore(from) || label.distressDate().isAfter(to)) {
                    continue;                         // 발생 전 1년을 평가 기간 안에서 볼 수 없음
                }
                distressed++;
                Optional<LocalDate> first = firstAtLeast(series, windowStart, label.distressDate(), threshold);
                if (first.isPresent()) {
                    detected++;
                    leadSum += ChronoUnit.DAYS.between(first.get(), label.distressDate());
                } else {
                    missed.add(label.corpName());
                }
            } else {
                normal++;
                if (firstAtLeast(series, from, to.plusDays(1), threshold).isPresent()) {
                    falseAlarms++;
                }
            }
        }
        return new Result(threshold, distressed, detected, normal, falseAlarms,
                detected == 0 ? null : (int) Math.round((double) leadSum / detected), missed);
    }

    /** [start, endExclusive) 기준일 중 처음으로 기준 등급 이상인 날 */
    static Optional<LocalDate> firstAtLeast(NavigableMap<LocalDate, RiskGrade> series, LocalDate start,
            LocalDate endExclusive, RiskGrade threshold) {
        if (series == null) {
            return Optional.empty();
        }
        return series.subMap(start, true, endExclusive, false).entrySet().stream()
                .filter(e -> e.getValue().compareTo(threshold) >= 0)
                .map(Map.Entry::getKey)
                .findFirst();
    }

    public record Result(RiskGrade threshold, int distressed, int detected, int normal, int falseAlarms,
            Integer avgLeadDays, List<String> missed) {

        public BigDecimal detectionRate() {
            return rate(detected, distressed);
        }

        public BigDecimal falseAlarmRate() {
            return rate(falseAlarms, normal);
        }

        private static BigDecimal rate(int n, int total) {
            return total == 0 ? null : BigDecimal.valueOf(n * 100.0 / total).setScale(2, RoundingMode.HALF_UP);
        }

        public String summary() {
            return "%s 이상: 탐지 %d/%d (%s%%), 오경보 %d/%d (%s%%), 평균 %s일 전".formatted(threshold, detected, distressed,
                    detectionRate(), falseAlarms, normal, falseAlarmRate(), avgLeadDays);
        }
    }
}
