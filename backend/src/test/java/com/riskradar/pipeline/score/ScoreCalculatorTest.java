package com.riskradar.pipeline.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.ReasonCode;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.Severity;
import com.riskradar.pipeline.score.ScoreCalculator.CorpScore;
import com.riskradar.pipeline.score.ScoreCalculator.Reason;
import com.riskradar.pipeline.score.ScoreInputs.Audit;
import com.riskradar.pipeline.score.ScoreInputs.Event;
import com.riskradar.pipeline.score.ScoreInputs.Financial;
import com.riskradar.pipeline.score.ScoreInputs.Price;

class ScoreCalculatorTest {

    private static final LocalDate D = LocalDate.of(2025, 6, 30);

    @Test
    void financialRulesUseLatestQuarterKnownOnTheDay() {
        List<Financial> financials = List.of(
                fin(2024, 4, "20250320000001", "2025-03-20", "250.00", -10L, CapitalImpairment.NONE),
                fin(2025, 1, "20250515000001", "2025-05-15", "180.00", -5L, CapitalImpairment.NONE),
                // 1분기 정정: 기준일 뒤에 공시 → D에는 원본(180%)을 쓴다
                fin(2025, 1, "20250710000001", "2025-07-10", "300.00", -5L, CapitalImpairment.PARTIAL));

        CorpScore score = calc(financials, List.of(), List.of(), List.of(), D);

        assertThat(codes(score)).containsOnly(ReasonCode.CONSECUTIVE_OPERATING_LOSS);   // 부채비율 180%는 기준 이하
        Reason loss = score.reasons().get(0);
        assertThat(loss.measured()).isEqualByComparingTo("2");
        assertThat(loss.refKey()).isEqualTo("2025Q1");
        assertThat(score.totalScore()).isEqualTo(15);

        CorpScore later = calc(financials, List.of(), List.of(), List.of(), LocalDate.of(2025, 7, 10));
        assertThat(codes(later)).contains(ReasonCode.DEBT_RATIO_OVER, ReasonCode.CAPITAL_IMPAIRMENT_PARTIAL);
    }

    @Test
    void staleFinancialsAreIgnored() {
        List<Financial> old = List.of(fin(2023, 4, "20240320000001", "2024-03-20", "500.00", -1L, CapitalImpairment.FULL));
        assertThat(calc(old, List.of(), List.of(), List.of(), LocalDate.of(2025, 3, 30)).totalScore()).isEqualTo(45);   // 완전잠식 30 + 부채비율 15
        assertThat(calc(old, List.of(), List.of(), List.of(), LocalDate.of(2025, 4, 2)).totalScore()).isZero();  // 분기 말 + 15개월 지남
    }

    @Test
    void sameRiskGroupCountsOnlyTheLargest() {
        List<Financial> financials = List.of(fin(2025, 1, "20250515000001", "2025-05-15", null, 1L, CapitalImpairment.FULL));
        List<Event> events = List.of(event("20250520000001", EventType.CAPITAL_IMPAIRMENT_DISCLOSURE, Severity.HIGH,
                "2025-05-20", "2025-05-20", EventStatus.ACTIVE, null));

        CorpScore score = calc(financials, List.of(), events, List.of(), D);

        assertThat(score.totalScore()).isEqualTo(30);
        assertThat(score.reasons()).hasSize(2);
        assertThat(score.reasons().stream().filter(Reason::applied).count()).isEqualTo(1);
        assertThat(score.reasons().get(0).applied()).isTrue();     // 반영된 근거가 앞
    }

    @Test
    void eventsDecayAfterSixMonthsAndExpireAfterWindow() {
        Event embezzlement = event("20250101000001", EventType.EMBEZZLEMENT, Severity.HIGH, "2025-01-02", "2025-01-02",
                EventStatus.ACTIVE, null);

        Reason fresh = calc(List.of(), List.of(), List.of(embezzlement), List.of(), LocalDate.of(2025, 7, 1)).reasons().get(0);
        assertThat(fresh.score()).isEqualTo(25);
        assertThat(fresh.decayFactor()).isEqualByComparingTo("1.00");

        Reason decayed = calc(List.of(), List.of(), List.of(embezzlement), List.of(), LocalDate.of(2025, 7, 2)).reasons().get(0);
        assertThat(decayed.decayFactor()).isEqualByComparingTo("0.50");
        assertThat(decayed.score()).isEqualTo(13);                 // 12.5 → 13 (HALF_UP)

        assertThat(calc(List.of(), List.of(), List.of(embezzlement), List.of(), LocalDate.of(2026, 1, 2)).reasons()).isEmpty();
    }

    @Test
    void eventVisibilityFollowsDisclosureAndStatusDates() {
        // 3월 공시, 5월 철회 → 4월 기준일에는 유효, 5월 이후 무효 (6-4 예시)
        Event withdrawn = event("20250310000001", EventType.MAJOR_SHAREHOLDER_CHANGE, Severity.MEDIUM, "2025-03-10",
                "2025-03-10", EventStatus.WITHDRAWN, LocalDate.of(2025, 5, 2));
        Event review = event("20250311000001", EventType.REHABILITATION, Severity.CRITICAL, "2025-03-11", "2025-03-11",
                EventStatus.NEEDS_REVIEW, null);
        List<Event> events = List.of(withdrawn, review);

        assertThat(calc(List.of(), List.of(), events, List.of(), LocalDate.of(2025, 3, 9)).totalScore()).isZero();
        assertThat(calc(List.of(), List.of(), events, List.of(), LocalDate.of(2025, 4, 15)).totalScore()).isEqualTo(10);
        assertThat(calc(List.of(), List.of(), events, List.of(), LocalDate.of(2025, 5, 2)).totalScore()).isZero();
    }

    @Test
    void auditRumorIsReplacedByActualOpinionOrExpires() {
        Event rumor = event("20250315000001", EventType.AUDIT_RUMOR, Severity.HIGH, "2025-03-15", "2025-03-15",
                EventStatus.ACTIVE, null);
        Audit disclaimer = new Audit(2024, "20250321000001", LocalDate.of(2025, 3, 21), AuditOpinion.DISCLAIMER);
        Audit clean = new Audit(2024, "20250321000001", LocalDate.of(2025, 3, 21), AuditOpinion.CLEAN);

        assertThat(calc(List.of(), List.of(disclaimer), List.of(rumor), List.of(), LocalDate.of(2025, 3, 20)).totalScore())
                .isEqualTo(25);                                         // 아직 감사의견 전: 소문 점수
        CorpScore replaced = calc(List.of(), List.of(disclaimer), List.of(rumor), List.of(), LocalDate.of(2025, 3, 21));
        assertThat(codes(replaced)).containsExactly(ReasonCode.AUDIT_NON_CLEAN);
        assertThat(replaced.totalScore()).isEqualTo(40);
        assertThat(calc(List.of(), List.of(clean), List.of(rumor), List.of(), LocalDate.of(2025, 3, 21)).totalScore()).isZero();
        assertThat(calc(List.of(), List.of(), List.of(rumor), List.of(), LocalDate.of(2025, 6, 13)).totalScore()).isZero(); // 90일
        // 감사의견은 공시 후 1년
        assertThat(calc(List.of(), List.of(disclaimer), List.of(), List.of(), LocalDate.of(2026, 3, 22)).totalScore()).isZero();
    }

    @Test
    void marketRulesAndGrade() {
        List<Price> prices = List.of(
                new Price(LocalDate.of(2024, 6, 28), new BigDecimal("10000"), new BigDecimal("100000")),
                new Price(LocalDate.of(2025, 3, 28), new BigDecimal("5000"), new BigDecimal("60000")),
                new Price(LocalDate.of(2025, 6, 27), new BigDecimal("2900"), new BigDecimal("29000")));

        CorpScore score = calc(List.of(), List.of(), List.of(), prices, D);

        Map<ReasonCode, Reason> byCode = score.reasons().stream().collect(Collectors.toMap(Reason::code, r -> r));
        assertThat(byCode.get(ReasonCode.PRICE_DROP_3M).measured()).isEqualByComparingTo("-42.00");
        assertThat(byCode.get(ReasonCode.PRICE_DROP_3M).refKey()).isEqualTo("2025-03-28~2025-06-27");
        assertThat(byCode.get(ReasonCode.MARKET_CAP_DROP).measured()).isEqualByComparingTo("-71.00");
        assertThat(score.totalScore()).isEqualTo(15);                   // 같은 MARKET 그룹 → 15만
        assertThat(score.grade()).isEqualTo(RiskGrade.NORMAL);

        // 거래가 10일 넘게 없으면(거래정지) 가격 근거를 쓰지 않는다
        assertThat(calc(List.of(), List.of(), List.of(), prices, LocalDate.of(2025, 7, 10)).reasons()).isEmpty();
    }

    @Test
    void fundingRepeatAddsWhenThreeOrMoreInAYear() {
        List<Event> events = List.of(
                event("20250110000001", EventType.CONVERTIBLE_BOND, Severity.MEDIUM, "2025-01-10", "2025-01-10", EventStatus.ACTIVE, null),
                event("20250301000001", EventType.CAPITAL_INCREASE, Severity.MEDIUM, "2025-03-01", "2025-03-01", EventStatus.ACTIVE, null),
                event("20250610000001", EventType.MAJOR_SHAREHOLDER_CHANGE, Severity.MEDIUM, "2025-06-10", "2025-06-10",
                        EventStatus.ACTIVE, null),
                // 철회된 공시는 세지 않는다
                event("20250615000001", EventType.CONVERTIBLE_BOND, Severity.MEDIUM, "2025-06-15", "2025-06-15",
                        EventStatus.WITHDRAWN, LocalDate.of(2025, 6, 20)));

        CorpScore score = calc(List.of(), List.of(), events, List.of(), D);

        Reason repeat = score.reasons().stream().filter(r -> r.code() == ReasonCode.FUNDING_REPEAT).findFirst().orElseThrow();
        assertThat(repeat.measured()).isEqualByComparingTo("3");
        assertThat(repeat.applied()).isTrue();
        assertThat(repeat.refKey()).isEqualTo("2024-07-01~2025-06-30");
        assertThat(score.totalScore()).isEqualTo(5 + 5 + 10 + 20);   // 개별 이벤트(유형별 단독 그룹)와 따로 더함

        // 1년이 지나 첫 공시가 빠지면 2건 → 가산 없음
        assertThat(calc(List.of(), List.of(), events, List.of(), LocalDate.of(2026, 1, 11)).reasons())
                .noneMatch(r -> r.code() == ReasonCode.FUNDING_REPEAT);
    }

    @Test
    void stockSplitIsNotAPriceDrop() {
        // 4/15 1:5 액면분할: 하루에 종가 100,000 → 20,000(가격제한폭 초과), 주식 수 5배, 시가총액 그대로
        List<Price> split = List.of(
                new Price(LocalDate.of(2025, 3, 28), new BigDecimal("100000"), new BigDecimal("500000")),
                new Price(LocalDate.of(2025, 4, 14), new BigDecimal("100000"), new BigDecimal("500000")),
                new Price(LocalDate.of(2025, 4, 15), new BigDecimal("20000"), new BigDecimal("500000")),
                new Price(LocalDate.of(2025, 6, 27), new BigDecimal("20000"), new BigDecimal("490000")));
        assertThat(calc(List.of(), List.of(), List.of(), split, D).reasons()).isEmpty();

        // 분할 뒤 실제로 반토막 나면 분할만 보정하고 하락(−50%)은 잡는다
        List<Price> splitAndDrop = List.of(
                new Price(LocalDate.of(2025, 3, 28), new BigDecimal("100000"), new BigDecimal("500000")),
                new Price(LocalDate.of(2025, 4, 14), new BigDecimal("100000"), new BigDecimal("500000")),
                new Price(LocalDate.of(2025, 4, 15), new BigDecimal("20000"), new BigDecimal("500000")),
                new Price(LocalDate.of(2025, 6, 27), new BigDecimal("10000"), new BigDecimal("250000")));
        Reason drop = calc(List.of(), List.of(), List.of(), splitAndDrop, D).reasons().get(0);
        assertThat(drop.code()).isEqualTo(ReasonCode.PRICE_DROP_3M);
        assertThat(drop.measured()).isEqualByComparingTo("-50.00");
    }

    @Test
    void dilutionIsNotTreatedAsSplit() {
        // 유상증자·CB 전환: 주식 수 1.6배지만 하루 종가 변화는 제한폭 안 → 보정하지 않고 종가 −55%를 그대로 잡는다
        List<Price> dilution = List.of(
                new Price(LocalDate.of(2025, 3, 28), new BigDecimal("10000"), new BigDecimal("100000")),
                new Price(LocalDate.of(2025, 5, 2), new BigDecimal("8000"), new BigDecimal("80000")),
                new Price(LocalDate.of(2025, 5, 7), new BigDecimal("6000"), new BigDecimal("96000")),
                new Price(LocalDate.of(2025, 6, 27), new BigDecimal("4500"), new BigDecimal("72000")));
        Reason drop = calc(List.of(), List.of(), List.of(), dilution, D).reasons().get(0);
        assertThat(drop.code()).isEqualTo(ReasonCode.PRICE_DROP_3M);
        assertThat(drop.measured()).isEqualByComparingTo("-55.00");

        // 인적분할: 종가 −56%, 주식 수 0.51배로 둘 다 줄어 시가총액도 급감 → 분할 보정 대상이 아니다
        List<Price> spinOff = List.of(
                new Price(LocalDate.of(2025, 3, 28), new BigDecimal("21600"), new BigDecimal("216000")),
                new Price(LocalDate.of(2025, 5, 2), new BigDecimal("21600"), new BigDecimal("216000")),
                new Price(LocalDate.of(2025, 5, 7), new BigDecimal("9520"), new BigDecimal("48552")),
                new Price(LocalDate.of(2025, 6, 27), new BigDecimal("9520"), new BigDecimal("48552")));
        assertThat(calc(List.of(), List.of(), List.of(), spinOff, D).reasons().get(0).measured())
                .isEqualByComparingTo("-55.93");
    }

    @Test
    void severityOverrideLowersEventScore() {
        assertThat(ScoreRules.eventScore(EventType.UNFAITHFUL_DISCLOSURE, Severity.MEDIUM)).isEqualTo(10);
        assertThat(ScoreRules.eventScore(EventType.UNFAITHFUL_DISCLOSURE, Severity.LOW)).isEqualTo(5);
        assertThat(ScoreRules.eventScore(EventType.MANAGED_STOCK, Severity.CRITICAL)).isEqualTo(50);
        assertThat(ScoreRules.eventScore(EventType.REHABILITATION, Severity.CRITICAL)).isEqualTo(50);
    }

    private static CorpScore calc(List<Financial> f, List<Audit> a, List<Event> e, List<Price> p, LocalDate d) {
        return ScoreCalculator.calculate(new ScoreInputs("00000001", null, f, a, e, p), d);
    }

    private static List<ReasonCode> codes(CorpScore score) {
        return score.reasons().stream().map(Reason::code).toList();
    }

    private static Financial fin(int year, int quarter, String rcept, String disclosed, String debtRatio, Long op,
            CapitalImpairment impairment) {
        return new Financial(year, quarter, rcept, LocalDate.parse(disclosed),
                debtRatio == null ? null : new BigDecimal(debtRatio), op, impairment);
    }

    private static Event event(String rcept, EventType type, Severity severity, String eventDate, String disclosed,
            EventStatus status, LocalDate effective) {
        return new Event(rcept, type, severity, LocalDate.parse(eventDate), LocalDate.parse(disclosed), status, effective);
    }
}
