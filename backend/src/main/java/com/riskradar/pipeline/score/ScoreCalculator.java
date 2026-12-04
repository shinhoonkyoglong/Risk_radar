package com.riskradar.pipeline.score;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.ReasonCode;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.RiskGroup;
import com.riskradar.pipeline.score.ScoreInputs.Audit;
import com.riskradar.pipeline.score.ScoreInputs.Event;
import com.riskradar.pipeline.score.ScoreInputs.Financial;
import com.riskradar.pipeline.score.ScoreInputs.Price;

/**
 * 기준일 D의 리스크 점수 (합의서 6장). DB를 쓰지 않는 순수 계산이라 서비스 점수와 백테스트가 같은 코드를 쓴다.
 * <p>항상 <b>"D에 알 수 있었던 정보"</b>만 쓴다 (6-4). 오늘 날짜로 계산하면 서비스 기준(최신 버전, ACTIVE 이벤트)과 같아진다.
 * <ul>
 *   <li>재무·감사의견: {@code disclosed_date ≤ D} 중 같은 분기·사업연도의 가장 최근 버전</li>
 *   <li>이벤트: {@code disclosed_date ≤ D}, {@code NEEDS_REVIEW} 아님, 상태가 바뀐 날({@code status_effective_date})이 D 이후</li>
 *   <li>위험 그룹마다 가장 큰 점수 하나만 총점에 반영하고, 나머지도 {@code applied = false}로 남긴다 (6-2)</li>
 * </ul>
 */
public final class ScoreCalculator {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private ScoreCalculator() {
    }

    public static CorpScore calculate(ScoreInputs in, LocalDate d) {
        List<Reason> reasons = new ArrayList<>();
        financial(in.financials(), d, reasons);
        Map<Integer, Audit> audits = latestAudits(in.audits(), d);
        audit(audits, d, reasons);
        events(in.events(), audits, d, reasons);
        market(in.prices(), d, reasons);
        return applyGroups(in.corpCode(), d, reasons);
    }

    // ---------------------------------------------------------------- 재무
    private static void financial(List<Financial> rows, LocalDate d, List<Reason> reasons) {
        Map<Integer, Financial> byPeriod = new HashMap<>();
        for (Financial f : rows) {
            if (!f.disclosedDate().isAfter(d)) {
                byPeriod.merge(f.periodIndex(), f, (a, b) -> a.rceptNo().compareTo(b.rceptNo()) >= 0 ? a : b);
            }
        }
        if (byPeriod.isEmpty()) {
            return;
        }
        Financial latest = byPeriod.get(Collections.max(byPeriod.keySet()));
        if (latest.periodEnd().plus(ScoreRules.FINANCIAL_STALE).isBefore(d)) {
            return;                                   // 보고서가 끊겨 오래된 재무
        }
        String ref = latest.refKey();
        if (latest.debtRatio() != null && latest.debtRatio().compareTo(ScoreRules.DEBT_RATIO_THRESHOLD) > 0) {
            reasons.add(Reason.of(ReasonCode.DEBT_RATIO_OVER, latest.debtRatio(), ScoreRules.DEBT_RATIO_THRESHOLD,
                    ScoreRules.DEBT_RATIO_SCORE, latest.rceptNo(), ref));
        }
        int losses = 0;
        for (int p = latest.periodIndex(); byPeriod.containsKey(p); p--) {
            Long op = byPeriod.get(p).operatingIncome();
            if (op == null || op >= 0) {
                break;
            }
            losses++;
        }
        if (losses >= ScoreRules.CONSECUTIVE_LOSS_QUARTERS) {
            reasons.add(Reason.of(ReasonCode.CONSECUTIVE_OPERATING_LOSS, BigDecimal.valueOf(losses),
                    BigDecimal.valueOf(ScoreRules.CONSECUTIVE_LOSS_QUARTERS), ScoreRules.CONSECUTIVE_LOSS_SCORE,
                    latest.rceptNo(), ref));
        }
        if (latest.capitalImpairment() == CapitalImpairment.FULL) {
            reasons.add(Reason.of(ReasonCode.CAPITAL_IMPAIRMENT_FULL, null, null, ScoreRules.CAPITAL_FULL_SCORE,
                    latest.rceptNo(), ref));
        } else if (latest.capitalImpairment() == CapitalImpairment.PARTIAL) {
            reasons.add(Reason.of(ReasonCode.CAPITAL_IMPAIRMENT_PARTIAL, null, null, ScoreRules.CAPITAL_PARTIAL_SCORE,
                    latest.rceptNo(), ref));
        }
    }

    // ---------------------------------------------------------------- 감사의견
    /** 사업연도 → D까지 공시된 가장 최근 버전 */
    static Map<Integer, Audit> latestAudits(List<Audit> rows, LocalDate d) {
        Map<Integer, Audit> byYear = new HashMap<>();
        for (Audit a : rows) {
            if (!a.disclosedDate().isAfter(d)) {
                byYear.merge(a.fiscalYear(), a, (x, y) -> x.rceptNo().compareTo(y.rceptNo()) >= 0 ? x : y);
            }
        }
        return byYear;
    }

    private static void audit(Map<Integer, Audit> audits, LocalDate d, List<Reason> reasons) {
        if (audits.isEmpty()) {
            return;
        }
        Audit latest = audits.get(Collections.max(audits.keySet()));
        if (latest.opinion() == AuditOpinion.CLEAN || latest.disclosedDate().plus(ScoreRules.AUDIT_WINDOW).isBefore(d)) {
            return;
        }
        reasons.add(Reason.of(ReasonCode.AUDIT_NON_CLEAN, null, null, ScoreRules.AUDIT_SCORE.get(latest.opinion()),
                latest.rceptNo(), String.valueOf(latest.fiscalYear())));
    }

    // ---------------------------------------------------------------- 이벤트
    private static void events(List<Event> events, Map<Integer, Audit> audits, LocalDate d, List<Reason> reasons) {
        fundingRepeat(events, d, reasons);
        for (Event e : events) {
            if (!visible(e, d)) {
                continue;
            }
            if (e.eventType() == EventType.AUDIT_RUMOR) {
                // 6-3: 90일 지나면 만료, 가리키는 사업연도(공시일 직전 연도)의 감사의견이 나왔으면 결과와 상관없이 대체
                if (ChronoUnit.DAYS.between(e.disclosedDate(), d) >= ScoreRules.AUDIT_RUMOR_EXPIRE_DAYS
                        || audits.containsKey(e.disclosedDate().getYear() - 1)) {
                    continue;
                }
            } else if (!e.eventDate().plus(ScoreRules.eventWindow(e.eventType())).isAfter(d)) {
                continue;                             // 반영 기간 지남
            }
            int base = ScoreRules.eventScore(e.eventType(), e.severity());
            BigDecimal decay = e.eventDate().plus(ScoreRules.DECAY_AFTER).isAfter(d) ? BigDecimal.ONE.setScale(2)
                    : ScoreRules.DECAY_FACTOR;
            int score = BigDecimal.valueOf(base).multiply(decay).setScale(0, RoundingMode.HALF_UP).intValue();
            reasons.add(new Reason(ReasonCode.ofEvent(e.eventType()), null, null, base, decay, score, false,
                    e.rceptNo(), e.eventDate().toString()));
        }
    }

    /**
     * v2 자금조달 반복: 최근 1년(사건일 기준) 전환사채·유상증자·최대주주 변경이 {@value ScoreRules#FUNDING_REPEAT_MIN}건 이상이면 가산.
     * 개별 이벤트 점수는 같은 유형끼리 한 번만 반영돼 "반복" 자체를 보지 못하므로 따로 센다
     */
    private static void fundingRepeat(List<Event> events, LocalDate d, List<Reason> reasons) {
        LocalDate since = d.minus(ScoreRules.FUNDING_WINDOW);
        long count = events.stream()
                .filter(e -> ScoreRules.FUNDING_EVENTS.contains(e.eventType()) && visible(e, d) && e.eventDate().isAfter(since))
                .count();
        if (count >= ScoreRules.FUNDING_REPEAT_MIN) {
            reasons.add(Reason.of(ReasonCode.FUNDING_REPEAT, BigDecimal.valueOf(count),
                    BigDecimal.valueOf(ScoreRules.FUNDING_REPEAT_MIN), ScoreRules.FUNDING_REPEAT_SCORE, null,
                    since.plusDays(1) + "~" + d));
        }
    }

    /** 6-4: D에 알 수 있었고, D에 아직 유효했던 이벤트 */
    static boolean visible(Event e, LocalDate d) {
        if (e.disclosedDate().isAfter(d) || e.status() == EventStatus.NEEDS_REVIEW) {
            return false;
        }
        return e.status() == EventStatus.ACTIVE || e.statusEffectiveDate() == null || e.statusEffectiveDate().isAfter(d);
    }

    // ---------------------------------------------------------------- 시장
    private static void market(List<Price> prices, LocalDate d, List<Reason> reasons) {
        Optional<Price> now = priceOn(prices, d);
        if (now.isEmpty()) {
            return;
        }
        Optional<Price> before = priceOn(prices, d.minus(ScoreRules.PRICE_PERIOD));
        if (before.isPresent() && before.get().closePrice().signum() > 0) {
            BigDecimal change = change(now.get().closePrice(), adjustedClose(prices, before.get(), now.get()));
            if (change.compareTo(ScoreRules.PRICE_DROP_THRESHOLD) <= 0) {
                reasons.add(Reason.of(ReasonCode.PRICE_DROP_3M, change, ScoreRules.PRICE_DROP_THRESHOLD,
                        ScoreRules.PRICE_DROP_SCORE, null, before.get().tradeDate() + "~" + now.get().tradeDate()));
            }
        }
        Optional<Price> yearAgo = priceOn(prices, d.minus(ScoreRules.MARKET_CAP_PERIOD));
        if (yearAgo.isPresent() && now.get().marketCap() != null && yearAgo.get().marketCap() != null
                && yearAgo.get().marketCap().signum() > 0) {
            BigDecimal change = change(now.get().marketCap(), yearAgo.get().marketCap());
            if (change.compareTo(ScoreRules.MARKET_CAP_DROP_THRESHOLD) <= 0) {
                reasons.add(Reason.of(ReasonCode.MARKET_CAP_DROP, change, ScoreRules.MARKET_CAP_DROP_THRESHOLD,
                        ScoreRules.MARKET_CAP_DROP_SCORE, null, yearAgo.get().tradeDate() + "~" + now.get().tradeDate()));
            }
        }
    }

    /**
     * {@code before}의 종가를 {@code now} 시점 주식 수 기준으로 맞춘 값 (간이 수정주가). 저장된 종가는 수정주가가 아니라서
     * 1:5 액면분할이면 시가총액은 그대로인데 종가만 −80%가 된다. 그 사이 분할로 보이는 날마다 주식 수 배율로 나눈다.
     * 유상증자·CB 전환처럼 주식 수만 늘고 기준가가 가격제한폭을 넘게 바뀌지 않은 날은 보정하지 않는다 (실제 하락은 그대로 잡음)
     */
    static BigDecimal adjustedClose(List<Price> prices, Price before, Price now) {
        BigDecimal base = before.closePrice();
        Comparator<Price> byDate = Comparator.comparing(Price::tradeDate);
        int i = Collections.binarySearch(prices, before, byDate);
        int end = Collections.binarySearch(prices, now, byDate);
        for (int k = i + 1; k > 0 && k <= end; k++) {
            BigDecimal ratio = splitRatio(prices.get(k - 1), prices.get(k));
            if (ratio != null) {
                base = base.divide(ratio, MathContext.DECIMAL64);
            }
        }
        return base;
    }

    /** 전 거래일 대비 분할·병합으로 보이면 주식 수 배율, 아니면 null */
    static BigDecimal splitRatio(Price prev, Price cur) {
        if (prev.marketCap() == null || cur.marketCap() == null || prev.marketCap().signum() <= 0
                || cur.marketCap().signum() <= 0 || prev.closePrice().signum() <= 0 || cur.closePrice().signum() <= 0) {
            return null;
        }
        BigDecimal ratio = cur.marketCap().multiply(prev.closePrice())
                .divide(prev.marketCap().multiply(cur.closePrice()), MathContext.DECIMAL64);
        boolean sharesJumped = ratio.compareTo(ScoreRules.SHARE_COUNT_CHANGE_RATIO) >= 0
                || ratio.compareTo(BigDecimal.ONE.divide(ScoreRules.SHARE_COUNT_CHANGE_RATIO, MathContext.DECIMAL64)) <= 0;
        BigDecimal dailyMove = cur.closePrice().divide(prev.closePrice(), MathContext.DECIMAL64).subtract(BigDecimal.ONE).abs();
        BigDecimal capMove = cur.marketCap().divide(prev.marketCap(), MathContext.DECIMAL64).subtract(BigDecimal.ONE).abs();
        return sharesJumped && dailyMove.compareTo(ScoreRules.DAILY_PRICE_LIMIT) > 0
                && capMove.compareTo(ScoreRules.DAILY_PRICE_LIMIT) <= 0 ? ratio : null;
    }

    /** D 또는 그 전 가장 가까운 거래일 시세. 10일 넘게 비면 없음 (거래정지 중이면 정지 전 가격을 쓰지 않도록) */
    static Optional<Price> priceOn(List<Price> prices, LocalDate d) {
        int lo = 0;
        int hi = prices.size() - 1;
        int found = -1;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (prices.get(mid).tradeDate().isAfter(d)) {
                hi = mid - 1;
            } else {
                found = mid;
                lo = mid + 1;
            }
        }
        if (found < 0 || ChronoUnit.DAYS.between(prices.get(found).tradeDate(), d) > 10) {
            return Optional.empty();
        }
        return Optional.of(prices.get(found));
    }

    private static BigDecimal change(BigDecimal now, BigDecimal before) {
        return now.subtract(before).multiply(HUNDRED).divide(before, 2, RoundingMode.HALF_UP);
    }

    // ---------------------------------------------------------------- 그룹
    private static CorpScore applyGroups(String corpCode, LocalDate d, List<Reason> reasons) {
        Map<RiskGroup, Reason> best = new EnumMap<>(RiskGroup.class);
        for (Reason r : reasons) {
            best.merge(r.code().riskGroup(), r, (a, b) -> b.score() > a.score() ? b : a);
        }
        List<Reason> result = reasons.stream()
                .map(r -> best.get(r.code().riskGroup()) == r ? r.markApplied() : r)
                .sorted(Comparator.comparing((Reason r) -> !r.applied()).thenComparing(Reason::score, Comparator.reverseOrder()))
                .collect(Collectors.toList());
        int total = best.values().stream().mapToInt(Reason::score).sum();
        return new CorpScore(corpCode, d, total, RiskGrade.fromScore(total), result);
    }

    /** 기업 하나의 기준일 점수 */
    public record CorpScore(String corpCode, LocalDate baseDate, int totalScore, RiskGrade grade, List<Reason> reasons) {
    }

    /** risk_score_reason 한 행 */
    public record Reason(ReasonCode code, BigDecimal measured, BigDecimal threshold, int baseScore, BigDecimal decayFactor,
            int score, boolean applied, String refRceptNo, String refKey) {

        static Reason of(ReasonCode code, BigDecimal measured, BigDecimal threshold, int score, String refRceptNo,
                String refKey) {
            return new Reason(code, measured, threshold, score, BigDecimal.ONE.setScale(2), score, false, refRceptNo, refKey);
        }

        Reason markApplied() {
            return new Reason(code, measured, threshold, baseScore, decayFactor, score, true, refRceptNo, refKey);
        }
    }
}
