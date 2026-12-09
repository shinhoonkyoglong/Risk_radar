package com.riskradar.common.code;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class CommonCodeTest {

    @ParameterizedTest(name = "{0}점 → {1}")
    @CsvSource({
            "-5, NORMAL", "0, NORMAL", "19, NORMAL",
            "20, WATCH", "39, WATCH",
            "40, CAUTION", "59, CAUTION",
            "60, DANGER", "150, DANGER"})
    void riskGradeFromScoreUsesAgreedBoundaries(int score, RiskGrade expected) {
        assertThat(RiskGrade.fromScore(score)).isEqualTo(expected);
    }

    @Test
    void riskGradeOrderMeansDowngrade() {
        assertThat(RiskGrade.CAUTION.isWorseThan(RiskGrade.WATCH)).isTrue();
        assertThat(RiskGrade.WATCH.isWorseThan(RiskGrade.CAUTION)).isFalse();
        assertThat(RiskGrade.WATCH.isWorseThan(RiskGrade.WATCH)).isFalse();
        assertThat(RiskGrade.DANGER.isWorseThan(null)).isFalse();
    }

    @ParameterizedTest(name = "\"{0}\" → {1}")
    @CsvSource({
            "적정, CLEAN", "적정의견, CLEAN", "'적정\n의견', CLEAN", "' 한정 ', QUALIFIED",
            "부적정의견, ADVERSE", "의견거절, DISCLAIMER"})
    void auditOpinionMapsRawValues(String raw, AuditOpinion expected) {
        assertThat(AuditOpinion.fromRaw(raw)).contains(expected);
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"None", "  "})
    void auditOpinionIgnoresBlankRows(String raw) {
        assertThat(AuditOpinion.isIgnorableRaw(raw)).isTrue();
        assertThat(AuditOpinion.fromRaw(raw)).isEmpty();
    }

    @Test
    void auditOpinionUnknownValueIsEmptyButNotIgnorable() {
        assertThat(AuditOpinion.isIgnorableRaw("범위제한")).isFalse();
        assertThat(AuditOpinion.fromRaw("범위제한")).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(EventType.class)
    void everyEventTypeHasEventReasonCode(EventType type) {
        ReasonCode code = ReasonCode.ofEvent(type);
        assertThat(code.eventType()).isEqualTo(type);
        assertThat(code.reasonType()).isEqualTo(ReasonType.EVENT);
    }

    @Test
    void groupedSignalsShareRiskGroup() {
        // 합의서 6-2: 같은 위험으로 이중 계산하지 않도록 묶이는 신호
        assertThat(ReasonCode.CAPITAL_IMPAIRMENT_FULL.riskGroup())
                .isEqualTo(ReasonCode.EVENT_CAPITAL_IMPAIRMENT_DISCLOSURE.riskGroup());
        assertThat(ReasonCode.AUDIT_NON_CLEAN.riskGroup()).isEqualTo(ReasonCode.EVENT_AUDIT_RUMOR.riskGroup());
        assertThat(ReasonCode.EVENT_DELISTING_CAUSE.riskGroup()).isEqualTo(RiskGroup.LISTING);
        assertThat(ReasonCode.EVENT_MANAGED_WARNING.riskGroup()).isEqualTo(RiskGroup.LISTING);
        assertThat(ReasonCode.PRICE_DROP_3M.riskGroup()).isEqualTo(ReasonCode.MARKET_CAP_DROP.riskGroup());
    }
}
