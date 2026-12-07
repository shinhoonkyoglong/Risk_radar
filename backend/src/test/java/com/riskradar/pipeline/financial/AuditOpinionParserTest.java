package com.riskradar.pipeline.financial;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.pipeline.client.DartClient.AuditRow;
import com.riskradar.pipeline.financial.AuditOpinionParser.Result;

/** 원본 값은 실제 감사의견 API 응답 (verify/probe_financial.py) */
class AuditOpinionParserTest {

    @Test
    void usesOnlyCurrentYearRowsWithLineBreaksInPeriod() {
        Result result = AuditOpinionParser.parse(List.of(
                new AuditRow("20250321001823", "제70기\n(당기)", "의견거절"),
                new AuditRow("20250321001823", "제70기\n(당기)", "의견거절"),
                new AuditRow("20250321001823", "제69기\n(전기)", "적정의견"),
                new AuditRow("20250321001823", "제68기\n(전전기)", "적정의견")));

        assertThat(result.opinion()).hasValueSatisfying(p -> {
            assertThat(p.opinion()).isEqualTo(AuditOpinion.DISCLAIMER);
            assertThat(p.raw()).isEqualTo("의견거절");
            assertThat(p.rceptNo()).isEqualTo("20250321001823");
        });
        assertThat(result.unknown()).isEmpty();
    }

    @Test
    void worstOpinionWinsAmongCurrentRows() {
        Result result = AuditOpinionParser.parse(List.of(
                new AuditRow("r", "제10기(당기)", "적정"),
                new AuditRow("r", "제10기(당기)", "한정의견")));
        assertThat(result.opinion().orElseThrow().opinion()).isEqualTo(AuditOpinion.QUALIFIED);
    }

    @Test
    void fullSentenceFromCorrectedReportIsRead() {
        String sentence = "별도 : 우리의 의견으로는 별첨된 회사의 재무제표는 회사의 2023년 12월 31일 현재의 재무상태와 "
                + "동일로 종료되는 보고기간의 재무성과 및 현금흐름을 한국채택국제회계기준에 따라, 중요성의 관점에서 "
                + "공정하게 표시하고 있습니다.\n우리는 또한 ... 적정의견을 표명하였습니다.";
        Result result = AuditOpinionParser.parse(List.of(new AuditRow("20250605000503", "제66기(당기)", sentence)));

        assertThat(result.opinion().orElseThrow().opinion()).isEqualTo(AuditOpinion.CLEAN);
        assertThat(result.opinion().orElseThrow().raw()).hasSize(50).doesNotContain("\n");
    }

    @Test
    void sentenceWithExceptionIsQualifiedAndUnknownShortValueIsReported() {
        assertThat(AuditOpinionParser.fromSentence("문단에서 설명하고 있는 사항이 미칠 수 있는 영향을 제외하고는 "
                + "중요성의 관점에서 공정하게 표시하고 있습니다")).hasValue(AuditOpinion.QUALIFIED);

        Result result = AuditOpinionParser.parse(List.of(
                new AuditRow("r", "제10기(당기)", "None"),
                new AuditRow("r", "제10기(당기)", "공정")));
        assertThat(result.opinion()).isEmpty();
        assertThat(result.unknown()).containsExactly("공정");   // 실제 값. 뜻이 애매해 경고로 남긴다
    }

    @Test
    void shortValuesWithMarksAreRead() {
        assertThat(AuditOpinionParser.fromShortText("적정(별도,연결)")).hasValue(AuditOpinion.CLEAN);
        assertThat(AuditOpinionParser.fromShortText("적정(주1)")).hasValue(AuditOpinion.CLEAN);
        assertThat(AuditOpinionParser.fromShortText("별도 : 적정 연결 : 적정")).hasValue(AuditOpinion.CLEAN);
        assertThat(AuditOpinionParser.fromShortText("별도 : 적정 연결 : 한정")).hasValue(AuditOpinion.QUALIFIED);
        assertThat(AuditOpinionParser.fromShortText("부적정(연결)")).hasValue(AuditOpinion.ADVERSE);
        assertThat(AuditOpinionParser.fromShortText("예외사항 없음(검토)")).isEmpty();   // 검토의견은 감사의견 아님
        assertThat(AuditOpinionParser.fromShortText("한울회계법인")).isEmpty();

        Result result = AuditOpinionParser.parse(List.of(
                new AuditRow("r", "제10기(당기)", "적정(별도,연결)"),
                new AuditRow("r", "제10기(당기)", "의견거절 (별도/연결)")));
        assertThat(result.opinion().orElseThrow().opinion()).isEqualTo(AuditOpinion.DISCLAIMER);
        assertThat(result.unknown()).isEmpty();
    }

    @Test
    void valuesSeenInRealCollectionAreRead() {
        // 2026-12 재무 수집 경고에서 확인한 실제 값
        assertThat(AuditOpinionParser.fromShortText("거절")).hasValue(AuditOpinion.DISCLAIMER);
        assertThat(AuditOpinionParser.fromSentence("한국채택국제회계기준에 따라 중요성의 관점에서 적정하게 표시"))
                .hasValue(AuditOpinion.CLEAN);
        assertThat(AuditOpinionParser.fromSentence("문단의 사항을 제외하고는 중요성의 관점에서 적정하게 표시하고 있습니다"))
                .hasValue(AuditOpinion.QUALIFIED);   // 한정 문구가 먼저

        Result result = AuditOpinionParser.parse(List.of(
                new AuditRow("r", "제10기(당기)", "예외사항 없음(검토)"),
                new AuditRow("r", "제10기(당기)", "거절")));
        assertThat(result.opinion().orElseThrow().opinion()).isEqualTo(AuditOpinion.DISCLAIMER);
        assertThat(result.unknown()).isEmpty();   // 검토의견은 경고 없이 건너뜀
    }

    @Test
    void reviewOpinionOnlyYieldsNothingWithoutWarning() {
        Result result = AuditOpinionParser.parse(List.of(new AuditRow("r", "제10기(당기)", "예외사항 없음(검토)")));
        assertThat(result.opinion()).isEmpty();
        assertThat(result.unknown()).isEmpty();
    }
}
