package com.riskradar.pipeline.freshness;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class DataFreshnessTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 8, 15, 0);
    private static final Map<String, LocalDateTime> FRESH = Map.of(
            "DISCLOSURE_COLLECT", LocalDateTime.of(2026, 12, 8, 12, 5),
            "STOCK_PRICE_COLLECT", LocalDateTime.of(2026, 12, 8, 7, 30),
            "RISK_SCORE", LocalDateTime.of(2026, 12, 8, 8, 10));

    @Test
    void freshDataHasNoMessage() {
        DataFreshness f = judge(FRESH, 0, List.of());
        assertThat(f.delayed()).isFalse();
        assertThat(f.held()).isFalse();
        assertThat(f.message()).isNull();
        assertThat(f.financialBase()).isEqualTo("2026Q3");
    }

    @Test
    void delayRules() {
        Map<String, LocalDateTime> oldDisclosure = new java.util.HashMap<>(FRESH);
        oldDisclosure.put("DISCLOSURE_COLLECT", LocalDateTime.of(2026, 12, 8, 8, 59));     // 6시간 1분 전
        assertThat(judge(oldDisclosure, 0, List.of()).reasons()).containsExactly("공시 수집 6시간 넘게 성공 없음");

        assertThat(judge(FRESH, 1, List.of()).delayed()).isFalse();                      // 1영업일은 허용
        DataFreshness price = judge(FRESH, 2, List.of());
        assertThat(price.reasons()).containsExactly("주가 2영업일 지연");
        assertThat(price.message()).isEqualTo("일부 데이터 수집이 지연되고 있어요");

        Map<String, LocalDateTime> noScore = new java.util.HashMap<>(FRESH);
        noScore.remove("RISK_SCORE");
        assertThat(judge(noScore, 0, List.of()).reasons()).containsExactly("점수 1일 넘게 성공 없음");
    }

    @Test
    void heldMessageWinsOverDelay() {
        DataFreshness f = judge(FRESH, 3, List.of("STOCK_PRICE_COLLECT"));
        assertThat(f.held()).isTrue();
        assertThat(f.delayed()).isTrue();
        assertThat(f.message()).isEqualTo("검증 실패로 이전 데이터를 표시 중이에요");
        assertThat(f.reasons()).contains("STOCK_PRICE_COLLECT 품질 게이트 보류");
    }

    @Test
    void expectedPriceDateFollowsApiUpdateAt13AndCollectAt1330() {
        // 2026-12: 7(월) 8(화) … 11(금) 12(토) 13(일) 14(월), 휴장 없음
        java.util.function.Predicate<LocalDate> business = d -> d.getDayOfWeek().getValue() <= 5;
        java.util.function.UnaryOperator<LocalDate> prev = d -> {
            LocalDate p = d.minusDays(1);
            while (!business.test(p)) {
                p = p.minusDays(1);
            }
            return p;
        };
        assertThat(DataFreshness.expectedPriceDate(LocalDateTime.of(2026, 12, 8, 15, 0), business, prev))
                .isEqualTo(LocalDate.of(2026, 12, 7));                                     // 화 15시 → 월
        assertThat(DataFreshness.expectedPriceDate(LocalDateTime.of(2026, 12, 9, 0, 30), business, prev))
                .isEqualTo(LocalDate.of(2026, 12, 7));                                     // 수 00:30 → 월 (화 주가는 수 13시 이후)
        assertThat(DataFreshness.expectedPriceDate(LocalDateTime.of(2026, 12, 12, 10, 0), business, prev))
                .isEqualTo(LocalDate.of(2026, 12, 10));                                    // 토 → 목
        assertThat(DataFreshness.expectedPriceDate(LocalDateTime.of(2026, 12, 14, 9, 0), business, prev))
                .isEqualTo(LocalDate.of(2026, 12, 10));                                    // 월 09시 → 목 (금 주가는 월 13시 이후)
    }

    @Test
    void noPriceDataSaysSoInsteadOfHugeLag() {
        DataFreshness f = DataFreshness.judge(NOW, LocalDate.of(2026, 12, 8), null, "2026Q3", FRESH, 0, List.of());
        assertThat(f.reasons()).containsExactly("주가 데이터 없음");
    }

    private static DataFreshness judge(Map<String, LocalDateTime> last, int lag, List<String> held) {
        return DataFreshness.judge(NOW, LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 5), "2026Q3", last, lag, held);
    }
}
