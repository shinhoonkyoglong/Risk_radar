package com.riskradar.common.price;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

class SplitAdjustmentTest {

    record P(LocalDate tradeDate, BigDecimal closePrice, BigDecimal marketCap) implements DailyPrice {
        static P of(String date, long close, Long cap) {
            return new P(LocalDate.parse(date), BigDecimal.valueOf(close), cap == null ? null : BigDecimal.valueOf(cap));
        }
    }

    @Test
    void splitIsAdjustedSoNoFakeDrop() {
        // 1:5 액면분할: 종가 100,000 → 20,000, 시가총액 그대로
        List<P> prices = List.of(P.of("2025-04-14", 100_000, 500_000L), P.of("2025-04-15", 20_000, 500_000L),
                P.of("2025-06-27", 20_000, 490_000L));
        assertThat(SplitAdjustment.splitRatio(prices.get(0), prices.get(1))).isEqualByComparingTo("5");
        assertThat(SplitAdjustment.adjustedClose(prices, 0, 2)).isEqualByComparingTo("20000");
    }

    @Test
    void reverseSplitIsAdjusted() {
        // 10:1 병합: 종가 500 → 5,000, 주식 수 0.1배
        List<P> prices = List.of(P.of("2025-04-14", 500, 1_000_000L), P.of("2025-04-15", 5_000, 1_000_000L));
        assertThat(SplitAdjustment.adjustedClose(prices, 0, 1)).isEqualByComparingTo("5000");
    }

    @Test
    void dilutionAndSpinOffAreNotAdjusted() {
        // 유상증자: 주식 수 1.6배지만 하루 종가 변화는 제한폭 안
        P before = P.of("2025-05-02", 8_000, 80_000L);
        P dilution = P.of("2025-05-07", 6_000, 96_000L);
        assertThat(SplitAdjustment.splitRatio(before, dilution)).isNull();
        // 인적분할: 종가·주식 수가 같이 줄어 시가총액도 급감
        P spinOff = P.of("2025-05-07", 9_520, 48_552L);
        assertThat(SplitAdjustment.splitRatio(P.of("2025-05-02", 21_600, 216_000L), spinOff)).isNull();
        // 시가총액이 없으면 판단하지 않음
        assertThat(SplitAdjustment.splitRatio(P.of("2025-05-02", 100_000, null), P.of("2025-05-07", 20_000, null))).isNull();
    }
}
