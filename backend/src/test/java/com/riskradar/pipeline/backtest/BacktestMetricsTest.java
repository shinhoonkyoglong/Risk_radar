package com.riskradar.pipeline.backtest;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

import com.riskradar.common.code.ListingStatus;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.pipeline.backtest.BacktestMetrics.Label;
import com.riskradar.pipeline.backtest.BacktestMetrics.Result;
import com.riskradar.pipeline.company.TargetCompanies.TargetCompany;

class BacktestMetricsTest {

    private static final LocalDate FROM = LocalDate.of(2021, 1, 1);
    private static final LocalDate TO = LocalDate.of(2025, 12, 31);

    @Test
    void labelsComeFromTargetNotes() {
        List<Label> labels = BacktestMetrics.labels(List.of(
                target("A", "부실: 2025-04-10 감사의견·완전자본잠식 / 상장폐지사유발생"),
                target("B", "정상: HOLDING / 일반지주(주요 자회사 제약)"),
                target("C", "")));

        assertThat(labels).containsExactly(
                new Label("A", "A사", LocalDate.of(2025, 4, 10)),
                new Label("B", "B사", null));
    }

    @Test
    void detectionLeadTimeAndFalseAlarms() {
        List<Label> labels = List.of(
                new Label("D1", "잡은 부실", LocalDate.of(2024, 6, 1)),
                new Label("D2", "놓친 부실", LocalDate.of(2024, 6, 1)),
                new Label("D3", "너무 이른 부실", LocalDate.of(2021, 3, 1)),   // 발생 전 1년이 기간 밖 → 제외
                new Label("N1", "오경보 정상", null),
                new Label("N2", "조용한 정상", null));
        Map<String, NavigableMap<LocalDate, RiskGrade>> grades = Map.of(
                "D1", series(LocalDate.of(2023, 1, 1), RiskGrade.DANGER,       // 창(2023-06-02~) 밖이라 안 셈
                        LocalDate.of(2024, 2, 1), RiskGrade.CAUTION,
                        LocalDate.of(2024, 7, 1), RiskGrade.DANGER),
                "D2", series(LocalDate.of(2024, 6, 1), RiskGrade.DANGER),      // 발생 당일은 사전 탐지 아님
                "N1", series(LocalDate.of(2022, 5, 1), RiskGrade.CAUTION),
                "N2", series(LocalDate.of(2022, 5, 1), RiskGrade.WATCH));

        Result r = BacktestMetrics.evaluate(labels, grades, FROM, TO, RiskGrade.CAUTION);

        assertThat(r.distressed()).isEqualTo(2);
        assertThat(r.detected()).isEqualTo(1);
        assertThat(r.detectionRate()).isEqualByComparingTo("50.00");
        assertThat(r.avgLeadDays()).isEqualTo(121);                       // 2024-02-01 → 2024-06-01
        assertThat(r.missed()).containsExactly("놓친 부실");
        assertThat(r.normal()).isEqualTo(2);
        assertThat(r.falseAlarmRate()).isEqualByComparingTo("50.00");

        Result watch = BacktestMetrics.evaluate(labels, grades, FROM, TO, RiskGrade.WATCH);
        assertThat(watch.falseAlarms()).isEqualTo(2);
        assertThat(watch.summary()).startsWith("WATCH 이상: 탐지 1/2 (50.00%), 오경보 2/2 (100.00%)");
    }

    private static TargetCompany target(String code, String note) {
        return new TargetCompany(code, "000000", code + "사", ListingStatus.LISTED, note);
    }

    private static NavigableMap<LocalDate, RiskGrade> series(Object... pairs) {
        NavigableMap<LocalDate, RiskGrade> map = new TreeMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            map.put((LocalDate) pairs[i], (RiskGrade) pairs[i + 1]);
        }
        return map;
    }
}
