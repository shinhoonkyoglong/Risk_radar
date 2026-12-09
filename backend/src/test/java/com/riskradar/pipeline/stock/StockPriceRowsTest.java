package com.riskradar.pipeline.stock;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.client.StockPriceClient.StockPrice;
import com.riskradar.pipeline.stock.StockPriceCollectService.Target;

class StockPriceRowsTest {

    private static final LocalDate DAY = LocalDate.of(2025, 6, 2);

    private static StockPrice price(String code, String close) {
        return new StockPrice(DAY, code, "x", "KOSDAQ", close == null ? null : new BigDecimal(close), 10L,
                new BigDecimal("100"));
    }

    @Test
    void keepsOnlyTargetsWithPrice() {
        Map<String, Target> targets = Map.of("005930", new Target("00126380", null));

        List<Object[]> rows = StockPriceCollectService.toRows(
                List.of(price("005930", "70000"), price("000660", "1"), price("005930", null)), targets, DAY);

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0)[0]).isEqualTo("00126380");
        assertThat(rows.get(0)[1]).isEqualTo(DAY);
    }

    @Test
    void skipsDelistedCompanyOnAndAfterDelistedDate() {
        Map<String, Target> delistedToday = Map.of("127160", new Target("00806972", DAY));
        Map<String, Target> delistedTomorrow = Map.of("127160", new Target("00806972", DAY.plusDays(1)));

        assertThat(StockPriceCollectService.toRows(List.of(price("127160", "800")), delistedToday, DAY)).isEmpty();
        assertThat(StockPriceCollectService.toRows(List.of(price("127160", "800")), delistedTomorrow, DAY)).hasSize(1);
    }
}
