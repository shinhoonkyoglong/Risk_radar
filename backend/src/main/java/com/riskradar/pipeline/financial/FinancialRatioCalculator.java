package com.riskradar.pipeline.financial;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.pipeline.client.DartClient.FinancialAccount;

/**
 * 주요계정 → 분기 재무비율 행 (합의서 5-3). DB를 쓰지 않는 순수 계산이라 단위 테스트 대상.
 * <ul>
 *   <li>1~3분기: 보고서의 당기 값 (손익은 그 분기 3개월 값)</li>
 *   <li>4분기: 재무상태는 사업보고서 값, 손익은 <b>연간 − 3분기 누적</b> ({@code q4_derived}, 근거 I)</li>
 *   <li>부채비율: 자본총계 ≤ 0이면 NULL / 영업이익률: 매출 0·없음이면 NULL / 자본잠식: 자본 없으면 NULL</li>
 *   <li>DB 칸(DECIMAL(9,2))을 넘는 비율은 의미가 없어 NULL (자본이 거의 0인 경우 등)</li>
 * </ul>
 */
public final class FinancialRatioCalculator {

    /** 비율 칸 DECIMAL(9,2)에 들어가는 최댓값 */
    static final BigDecimal RATIO_MAX = new BigDecimal("9999999.99");
    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private FinancialRatioCalculator() {
    }

    public enum Item {
        TOTAL_ASSETS, TOTAL_LIABILITIES, TOTAL_EQUITY, CAPITAL_STOCK, REVENUE, OPERATING_INCOME, NET_INCOME
    }

    private static final Map<String, Item> BALANCE = Map.of(
            "자산총계", Item.TOTAL_ASSETS,
            "부채총계", Item.TOTAL_LIABILITIES,
            "자본총계", Item.TOTAL_EQUITY,
            "자본금", Item.CAPITAL_STOCK);
    private static final Map<String, Item> INCOME = Map.of(
            "매출액", Item.REVENUE,
            "수익(매출액)", Item.REVENUE,
            "영업수익", Item.REVENUE,
            "영업이익", Item.OPERATING_INCOME,
            "당기순이익", Item.NET_INCOME,
            "당기순손익", Item.NET_INCOME);

    /** 계정 이름 → 항목. 공백과 "(손실)"을 지우고 비교한다 (예: "당기순이익(손실)", "영업이익(손실)") */
    static Item itemOf(String sjDiv, String accountName) {
        if (accountName == null || sjDiv == null) {
            return null;
        }
        String name = accountName.replaceAll("\\s", "").replace("(손실)", "");
        return switch (sjDiv) {
            case "BS" -> BALANCE.get(name);
            case "IS", "CIS" -> INCOME.get(name);
            default -> null;
        };
    }

    /**
     * 한 기업·한 보고서의 계정 → 연결/별도별 재무제표. 같은 계정이 두 번 오면 처음 값을 쓴다.
     *
     * @return fs_div(CFS/OFS) → 재무제표
     */
    public static Map<String, Statement> statements(List<FinancialAccount> accounts) {
        Map<String, Statement> byFsDiv = new HashMap<>();
        for (FinancialAccount a : accounts) {
            Item item = itemOf(a.sjDiv(), a.accountName());
            if (item == null || a.fsDiv() == null) {
                continue;
            }
            Statement s = byFsDiv.computeIfAbsent(a.fsDiv(), k -> new Statement(a.rceptNo()));
            if (a.current() != null) {
                s.current.putIfAbsent(item, a.current());
            }
            if (a.currentCumulative() != null) {
                s.cumulative.putIfAbsent(item, a.currentCumulative());
            }
        }
        return byFsDiv;
    }

    /** 1~3분기 행 */
    public static RatioRow quarter(String corpCode, int year, int quarter, String fsDiv, Statement s) {
        return row(corpCode, year, quarter, fsDiv, false, s.rceptNo(), s.current, s.current);
    }

    /**
     * 4분기 행. 손익은 연간 − 3분기 누적이며, 3분기 보고서(같은 연결/별도)가 없으면 손익은 NULL.
     *
     * @param q3 같은 사업연도 3분기 재무제표 (없으면 null)
     */
    public static RatioRow fourth(String corpCode, int year, String fsDiv, Statement annual, Statement q3) {
        Map<Item, Long> income = new EnumMap<>(Item.class);
        for (Item item : List.of(Item.REVENUE, Item.OPERATING_INCOME, Item.NET_INCOME)) {
            Long full = annual.current.get(item);
            Long upToQ3 = q3 == null ? null : q3.cumulative.get(item);
            if (full != null && upToQ3 != null) {
                income.put(item, full - upToQ3);
            }
        }
        return row(corpCode, year, 4, fsDiv, true, annual.rceptNo(), annual.current, income);
    }

    private static RatioRow row(String corpCode, int year, int quarter, String fsDiv, boolean q4Derived,
            String rceptNo, Map<Item, Long> balance, Map<Item, Long> income) {
        Long assets = balance.get(Item.TOTAL_ASSETS);
        Long liabilities = balance.get(Item.TOTAL_LIABILITIES);
        Long equity = balance.get(Item.TOTAL_EQUITY);
        Long capital = balance.get(Item.CAPITAL_STOCK);
        Long revenue = income.get(Item.REVENUE);
        Long operating = income.get(Item.OPERATING_INCOME);
        Long net = income.get(Item.NET_INCOME);
        return new RatioRow(corpCode, year, quarter, rceptNo, disclosedDate(rceptNo), fsDiv, q4Derived,
                assets, liabilities, equity, capital, revenue, operating, net,
                debtRatio(liabilities, equity), operatingMargin(operating, revenue), impairment(equity, capital));
    }

    /** 부채총계 ÷ 자본총계 × 100. 자본 ≤ 0이면 NULL */
    static BigDecimal debtRatio(Long liabilities, Long equity) {
        if (liabilities == null || equity == null || equity <= 0) {
            return null;
        }
        return percent(liabilities, equity);
    }

    /** 영업이익 ÷ 매출액 × 100. 매출 0·없음이면 NULL */
    static BigDecimal operatingMargin(Long operatingIncome, Long revenue) {
        if (operatingIncome == null || revenue == null || revenue == 0) {
            return null;
        }
        return percent(operatingIncome, revenue);
    }

    static CapitalImpairment impairment(Long equity, Long capitalStock) {
        if (equity == null) {
            return null;
        }
        if (equity <= 0) {
            return CapitalImpairment.FULL;
        }
        if (capitalStock != null && equity < capitalStock) {
            return CapitalImpairment.PARTIAL;
        }
        return CapitalImpairment.NONE;
    }

    private static BigDecimal percent(long numerator, long denominator) {
        BigDecimal value = BigDecimal.valueOf(numerator).multiply(HUNDRED)
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
        return value.abs().compareTo(RATIO_MAX) > 0 ? null : value;
    }

    /** 공시일 = 접수번호 앞 8자리 (근거 J) */
    public static LocalDate disclosedDate(String rceptNo) {
        return LocalDate.parse(rceptNo.substring(0, 8), DateTimeFormatter.BASIC_ISO_DATE);
    }

    /** 한 보고서의 연결 또는 별도 재무제표. {@code cumulative}는 분기·반기 보고서 손익의 누적 값 */
    public static final class Statement {
        private final String rceptNo;
        final Map<Item, Long> current = new EnumMap<>(Item.class);
        final Map<Item, Long> cumulative = new EnumMap<>(Item.class);

        Statement(String rceptNo) {
            this.rceptNo = rceptNo;
        }

        public String rceptNo() {
            return rceptNo;
        }
    }

    /** financial_ratio 한 행 */
    public record RatioRow(String corpCode, int fiscalYear, int quarter, String sourceRceptNo, LocalDate disclosedDate,
            String fsDiv, boolean q4Derived, Long totalAssets, Long totalLiabilities, Long totalEquity,
            Long capitalStock, Long revenue, Long operatingIncome, Long netIncome, BigDecimal debtRatio,
            BigDecimal operatingMargin, CapitalImpairment capitalImpairment) {
    }
}
