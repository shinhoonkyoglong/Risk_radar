package com.riskradar.pipeline.score;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.Test;

/** 점수 품질 게이트가 한 번 걸려도 계속 막히지 않는지 (#21 리뷰 1번) */
class RiskScoreGateTest {

    private static final LocalDate D = LocalDate.of(2026, 3, 31);
    private static final Optional<String> SWING = Optional.of("점수 2026-03-31 등급 변동 5/25곳");

    @Test
    void firstSwingIsHeldWithHowToApply() {
        List<String> passed = new ArrayList<>();
        Optional<String> hold = RiskScoreService.gate(D, SWING, false, false, passed);
        assertThat(hold).hasValueSatisfying(h -> assertThat(h)
                .contains("다음 정기 실행에서도 같으면 반영")
                .contains("--riskradar.job.from=2026-03-31")
                .contains("--riskradar.quality.force=true"));
        assertThat(passed).isEmpty();
    }

    @Test
    void sameSwingOnNextScheduledRunIsApplied() {
        List<String> passed = new ArrayList<>();
        assertThat(RiskScoreService.gate(D, SWING, true, false, passed)).isEmpty();
        assertThat(passed).containsExactly("점수 2026-03-31 등급 변동 5/25곳, 직전 정기 실행도 보류 → 실제 변화로 보고 반영");
    }

    @Test
    void forceAppliesImmediately() {
        List<String> passed = new ArrayList<>();
        assertThat(RiskScoreService.gate(D, SWING, false, true, passed)).isEmpty();
        assertThat(passed).singleElement().asString().contains("강제 반영");
    }

    @Test
    void noProblemNoWarning() {
        List<String> passed = new ArrayList<>();
        assertThat(RiskScoreService.gate(D, Optional.empty(), true, true, passed)).isEmpty();
        assertThat(passed).isEmpty();
    }
}
