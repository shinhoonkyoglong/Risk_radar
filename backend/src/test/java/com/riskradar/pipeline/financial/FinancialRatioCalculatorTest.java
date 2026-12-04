package com.riskradar.pipeline.financial;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.pipeline.client.DartClient.FinancialAccount;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.Item;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.RatioRow;
import com.riskradar.pipeline.financial.FinancialRatioCalculator.Statement;

/** 숫자는 범양건영 2024 연결 실제 값 (verify/probe_financial.py) */
class FinancialRatioCalculatorTest {

    private static final String CORP = "00122694";

    @Test
    void accountNamesWithLossSuffixAndSpacesAreRecognized() {
        assertThat(FinancialRatioCalculator.itemOf("IS", "당기순이익(손실)")).isEqualTo(Item.NET_INCOME);
        assertThat(FinancialRatioCalculator.itemOf("IS", "영업이익(손실)")).isEqualTo(Item.OPERATING_INCOME);
        assertThat(FinancialRatioCalculator.itemOf("BS", "자 본 총 계")).isEqualTo(Item.TOTAL_EQUITY);
        assertThat(FinancialRatioCalculator.itemOf("BS", "이익잉여금")).isNull();
        assertThat(FinancialRatioCalculator.itemOf("IS", "법인세차감전 순이익")).isNull();
        assertThat(FinancialRatioCalculator.itemOf("BS", "매출액")).isNull();   // 표 구분이 다르면 무시
    }

    @Test
    void thirdQuarterUsesQuarterValuesAndDuplicateRowsAreHarmless() {
        Statement q3 = q3Statement();

        RatioRow row = FinancialRatioCalculator.quarter(CORP, 2024, 3, "CFS", q3);

        assertThat(row.revenue()).isEqualTo(23_406_072_736L);
        assertThat(row.operatingIncome()).isEqualTo(-6_051_088_644L);
        assertThat(row.netIncome()).isEqualTo(-6_416_390_482L);
        assertThat(row.debtRatio()).isEqualByComparingTo("433.78");
        assertThat(row.operatingMargin()).isEqualByComparingTo("-25.85");
        assertThat(row.capitalImpairment()).isEqualTo(CapitalImpairment.NONE);
        assertThat(row.disclosedDate()).isEqualTo(LocalDate.of(2024, 11, 14));
        assertThat(row.q4Derived()).isFalse();
    }

    @Test
    void fourthQuarterIsAnnualMinusThirdQuarterCumulative() {
        Statement annual = FinancialRatioCalculator.statements(List.of(
                bs("자산총계", 187_184_486_500L), bs("부채총계", 168_333_689_461L), bs("자본금", 27_479_820_000L),
                bs("자본총계", 18_850_797_039L),
                is("매출액", 101_357_084_787L, null), is("영업이익", -38_232_332_659L, null),
                is("당기순이익(손실)", -46_345_997_273L, null))
                .stream().map(a -> withRcept(a, "20250814003868")).toList()).get("CFS");

        RatioRow row = FinancialRatioCalculator.fourth(CORP, 2024, "CFS", annual, q3Statement());

        assertThat(row.quarter()).isEqualTo(4);
        assertThat(row.q4Derived()).isTrue();
        assertThat(row.sourceRceptNo()).isEqualTo("20250814003868");
        assertThat(row.revenue()).isEqualTo(16_370_190_656L);
        assertThat(row.operatingIncome()).isEqualTo(-17_029_303_608L);
        assertThat(row.netIncome()).isEqualTo(-22_607_047_515L);
        assertThat(row.totalEquity()).isEqualTo(18_850_797_039L);          // 재무상태는 연말 값 그대로
        assertThat(row.debtRatio()).isEqualByComparingTo("892.98");
        assertThat(row.operatingMargin()).isEqualByComparingTo("-104.03");
        assertThat(row.capitalImpairment()).isEqualTo(CapitalImpairment.PARTIAL);   // 자본 < 자본금
    }

    @Test
    void fourthQuarterWithoutThirdQuarterHasNoIncome() {
        Statement annual = FinancialRatioCalculator.statements(List.of(
                withRcept(bs("자본총계", 100L), "20250320000001"),
                withRcept(is("매출액", 1_000L, null), "20250320000001"))).get("CFS");

        RatioRow row = FinancialRatioCalculator.fourth(CORP, 2024, "CFS", annual, null);

        assertThat(row.revenue()).isNull();
        assertThat(row.operatingMargin()).isNull();
        assertThat(row.totalEquity()).isEqualTo(100L);
    }

    @Test
    void ratioRules() {
        assertThat(FinancialRatioCalculator.debtRatio(100L, 0L)).isNull();
        assertThat(FinancialRatioCalculator.debtRatio(100L, -5L)).isNull();
        assertThat(FinancialRatioCalculator.debtRatio(null, 5L)).isNull();
        assertThat(FinancialRatioCalculator.debtRatio(1_000_000_000_000L, 1L)).isNull();   // DECIMAL(9,2)를 넘음
        assertThat(FinancialRatioCalculator.operatingMargin(10L, 0L)).isNull();
        assertThat(FinancialRatioCalculator.operatingMargin(1L, 3L)).isEqualTo(new BigDecimal("33.33"));
        assertThat(FinancialRatioCalculator.impairment(0L, 10L)).isEqualTo(CapitalImpairment.FULL);
        assertThat(FinancialRatioCalculator.impairment(5L, 10L)).isEqualTo(CapitalImpairment.PARTIAL);
        assertThat(FinancialRatioCalculator.impairment(10L, 10L)).isEqualTo(CapitalImpairment.NONE);
        assertThat(FinancialRatioCalculator.impairment(10L, null)).isEqualTo(CapitalImpairment.NONE);
        assertThat(FinancialRatioCalculator.impairment(null, 10L)).isNull();
    }

    @Test
    void separatesConsolidatedAndSeparate() {
        List<FinancialAccount> accounts = new ArrayList<>();
        accounts.add(new FinancialAccount(CORP, "CFS", "BS", "자본총계", "20241114003021", 1L, null));
        accounts.add(new FinancialAccount(CORP, "OFS", "BS", "자본총계", "20241114003021", 2L, null));

        Map<String, Statement> statements = FinancialRatioCalculator.statements(accounts);

        assertThat(statements).containsOnlyKeys("CFS", "OFS");
        assertThat(FinancialRatioCalculator.quarter(CORP, 2024, 3, "OFS", statements.get("OFS")).totalEquity()).isEqualTo(2L);
    }

    private static Statement q3Statement() {
        return FinancialRatioCalculator.statements(List.of(
                bs("자산총계", 203_553_166_692L), bs("부채총계", 165_418_892_527L), bs("자본금", 24_831_982_000L),
                bs("이익잉여금", -23_730_141_406L), bs("자본총계", 38_134_274_165L),
                is("매출액", 23_406_072_736L, 84_986_894_131L), is("영업이익", -6_051_088_644L, -21_203_029_051L),
                is("당기순이익(손실)", -6_416_390_482L, -23_738_949_758L),
                is("당기순이익(손실)", -6_416_390_482L, -23_738_949_758L),   // 실제 응답에 두 번 옴
                is("총포괄손익", -6_417_055_819L, -23_999_560_503L))).get("CFS");
    }

    private static FinancialAccount bs(String name, long amount) {
        return new FinancialAccount(CORP, "CFS", "BS", name, "20241114003021", amount, null);
    }

    private static FinancialAccount is(String name, long amount, Long cumulative) {
        return new FinancialAccount(CORP, "CFS", "IS", name, "20241114003021", amount, cumulative);
    }

    private static FinancialAccount withRcept(FinancialAccount a, String rceptNo) {
        return new FinancialAccount(a.corpCode(), a.fsDiv(), a.sjDiv(), a.accountName(), rceptNo, a.current(),
                a.currentCumulative());
    }
}
