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

    private static DataFreshness judge(Map<String, LocalDateTime> last, int lag, List<String> held) {
        return DataFreshness.judge(NOW, LocalDate.of(2026, 12, 8), LocalDate.of(2026, 12, 5), "2026Q3", last, lag, held);
    }
}
