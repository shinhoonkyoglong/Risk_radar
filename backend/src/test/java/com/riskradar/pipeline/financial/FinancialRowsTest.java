package com.riskradar.pipeline.financial;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.client.DartClient.FinancialAccount;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.RatioRow;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.Statement;

/** 연결·별도 우선 구분과 대체 (5-2 개정) */
class FinancialRowsTest {

    private static final String CORP = "00288343";

    @Test
    void preferredDivisionFallsBackPerQuarter() {
        // 연결 우선 기업인데 2020년에는 자회사가 없어 별도만 냄 → 예전 규칙이면 2020년 행이 없었다
        Map<Integer, Map<String, Statement>> quarters = Map.of(
                1, statements("OFS", "20200515000001", 100L, null),
                2, statements("OFS", "20200814000001", 110L, null),
                3, statements("OFS", "20201116000001", 120L, 300L),
                4, statements("OFS", "20210322000001", 420L, null));

        List<RatioRow> rows = FinancialCollectService.rowsOf(CORP, 2020, "CFS", quarters);

        assertThat(rows).hasSize(4).allMatch(r -> r.fsDiv().equals("OFS"));
        assertThat(rows.get(3).revenue()).isEqualTo(120L);           // 4분기 = 연간 420 − 3분기 누적 300
    }

    @Test
    void preferredDivisionWinsWhenBothExist() {
        Map<String, Statement> both = new java.util.HashMap<>(statements("CFS", "20200515000001", 100L, null));
        both.putAll(statements("OFS", "20200515000001", 90L, null));

        List<RatioRow> rows = FinancialCollectService.rowsOf(CORP, 2020, "CFS", Map.of(1, both));

        assertThat(rows).singleElement().satisfies(r -> {
            assertThat(r.fsDiv()).isEqualTo("CFS");
            assertThat(r.revenue()).isEqualTo(100L);
        });
    }

    @Test
    void fourthQuarterUsesThirdQuarterOfTheSameDivision() {
        // 사업보고서는 연결만, 3분기는 별도만 → 누적을 섞어 빼지 않고 4분기 손익은 비운다
        Map<Integer, Map<String, Statement>> quarters = Map.of(
                3, statements("OFS", "20201116000001", 120L, 300L),
                4, statements("CFS", "20210322000001", 420L, null));

        RatioRow q4 = FinancialCollectService.rowsOf(CORP, 2020, "CFS", quarters).stream()
                .filter(r -> r.quarter() == 4).findFirst().orElseThrow();

        assertThat(q4.fsDiv()).isEqualTo("CFS");
        assertThat(q4.revenue()).isNull();
    }

    private static Map<String, Statement> statements(String fsDiv, String rcept, Long revenue, Long cumulative) {
        return FinancialRatioCalculator.statements(List.of(
                new FinancialAccount(CORP, fsDiv, "BS", "자산총계", rcept, 1_000L, null),
                new FinancialAccount(CORP, fsDiv, "IS", "매출액", rcept, revenue, cumulative)));
    }
}
