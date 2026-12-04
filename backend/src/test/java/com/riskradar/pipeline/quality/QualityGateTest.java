package com.riskradar.pipeline.quality;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

class QualityGateTest {

    @Test
    void countDropComparesWithBaselineOnlyWhenBaselineIsBigEnough() {
        assertThat(QualityGate.countDrop("주가 2026-12-01", 230, 3, 50)).hasValue("주가 2026-12-01 건수 급감 (230 → 3)");
        assertThat(QualityGate.countDrop("주가", 230, 160, 50)).isPresent();          // 70%(161) 미만
        assertThat(QualityGate.countDrop("주가", 230, 161, 50)).isEmpty();
        assertThat(QualityGate.countDrop("주가", 10, 0, 50)).isEmpty();               // 기준이 작으면 검사 안 함
        assertThat(QualityGate.median(List.of(231L, 3L, 230L, 229L, 232L))).isEqualTo(230);
        assertThat(QualityGate.median(List.of())).isZero();
    }

    @Test
    void priceRangeCatchesNonPositiveAndManyLimitBreaks() {
        Map<String, BigDecimal> previous = new HashMap<>();
        Map<String, BigDecimal> today = new HashMap<>();
        for (int i = 0; i < 100; i++) {
            previous.put("c" + i, new BigDecimal("10000"));
            today.put("c" + i, new BigDecimal("10500"));
        }
        assertThat(QualityGate.priceRange("주가", today, previous)).isEmpty();

        for (int i = 0; i < 5; i++) {
            today.put("c" + i, new BigDecimal("14000"));                                // +40%: 5/100은 허용
        }
        assertThat(QualityGate.priceRange("주가", today, previous)).isEmpty();
        today.put("c5", new BigDecimal("100"));                                       // 6/100 > 5%
        assertThat(QualityGate.priceRange("주가", today, previous)).hasValue("주가 가격제한폭(±30%) 초과 종목 6/100");

        today.put("c6", BigDecimal.ZERO);
        assertThat(QualityGate.priceRange("주가", today, previous)).hasValue("주가 종가 0 이하 1건");
    }

    @Test
    void nullShareAndGradeSwing() {
        assertThat(QualityGate.nullShare("재무 자산총계", 20, 100)).isEmpty();
        assertThat(QualityGate.nullShare("재무 자산총계", 21, 100)).hasValue("재무 자산총계 누락 21/100");
        assertThat(QualityGate.gradeSwing("점수", 34, 230)).isEmpty();               // 14.8%
        assertThat(QualityGate.gradeSwing("점수", 35, 230)).hasValue("점수 등급 변동 35/230곳");
        assertThat(QualityGate.gradeSwing("점수", 10, 10)).isEmpty();                // 비교 대상이 적으면 검사 안 함
    }

    @Test
    void missingDaysFindsSkippedAndPartialBusinessDays() {
        List<LocalDate> days = List.of(LocalDate.of(2025, 5, 16), LocalDate.of(2025, 5, 19), LocalDate.of(2025, 5, 20),
                LocalDate.of(2025, 5, 21), LocalDate.of(2025, 5, 22));
        Map<LocalDate, Long> counts = new HashMap<>();
        counts.put(LocalDate.of(2025, 5, 16), 230L);
        counts.put(LocalDate.of(2025, 5, 19), 229L);
        counts.put(LocalDate.of(2025, 5, 21), 20L);     // 일부만 들어온 날
        counts.put(LocalDate.of(2025, 5, 22), 231L);    // 5/20은 통째로 빠짐

        List<LocalDate> missing = QualityGate.missingDays(days, counts);

        assertThat(missing).containsExactly(LocalDate.of(2025, 5, 20), LocalDate.of(2025, 5, 21));
        assertThat(QualityGate.describeMissing("주가", missing))
                .hasValue("주가 빈 영업일 2일 (2025-05-20 ~ 2025-05-21), from을 넘겨 다시 수집 필요");
        assertThat(QualityGate.describeMissing("주가", List.of())).isEmpty();
    }
}
