package com.riskradar.classifier;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;

/** 분류 규칙 적용 방식 (합의서 4-2·4-3). 실제 초기 규칙은 {@code ClassificationRuleSeedTest}에서 본다. */
class EventClassifierTest {

    private static final ClassificationRule EMBEZZLEMENT = rule(1, List.of("횡령ㆍ배임"), List.of(),
            FilerCondition.ANY, EventType.EMBEZZLEMENT, 50);
    private static final ClassificationRule HALT = rule(2, List.of("매매거래정지"), List.of("해제"),
            FilerCondition.EXCHANGE, EventType.TRADING_HALT, 10);
    private static final ClassificationRule DELISTING = rule(3, List.of("상장폐지사유"), List.of(),
            FilerCondition.EXCHANGE, EventType.DELISTING_CAUSE, 90);
    private static final ClassificationRule CAPITAL_INCREASE = rule(4, List.of("유상증자결정"), List.of(),
            FilerCondition.ANY, EventType.CAPITAL_INCREASE, 30);
    private static final ClassificationRule MANAGED = rule(5, List.of("관리종목지정"), List.of("우려", "해제"),
            FilerCondition.EXCHANGE, EventType.MANAGED_STOCK, 60);

    private final EventClassifier classifier = new EventClassifier(
            List.of(EMBEZZLEMENT, HALT, DELISTING, CAPITAL_INCREASE, MANAGED));

    @ParameterizedTest(name = "\"{0}\" → \"{1}\"")
    @CsvSource({
            "'횡령ㆍ배임혐의발생', 횡령배임혐의발생",
            "'횡령·배임 혐의 발생', 횡령배임혐의발생",
            "'횡령 배임', 횡령배임",
            "'주권매매거래정지 (상장폐지사유 발생)', 주권매매거래정지(상장폐지사유발생)"})
    void compactRemovesSpacesAndMiddleDots(String raw, String expected) {
        assertThat(TitleText.compact(raw)).isEqualTo(expected);
    }

    @Test
    void splitTakesAllLeadingBracketPrefixes() {
        TitleText.Split split = TitleText.split("[기재정정][첨부정정] 주요사항보고서(유상증자결정)");

        assertThat(split.prefixes()).containsExactly("기재정정", "첨부정정");
        assertThat(split.body()).isEqualTo("주요사항보고서(유상증자결정)");
        assertThat(split.correction()).isTrue();
        assertThat(TitleText.split("[발행조건확정]증권신고서(지분증권)").correction()).isFalse();
    }

    @Test
    void middleDotVariantsMatchSameRule() {
        assertThat(event("횡령·배임혐의발생", false).rule()).isEqualTo(EMBEZZLEMENT);
        assertThat(event("횡령 배임 혐의 발생", true).rule()).isEqualTo(EMBEZZLEMENT);
    }

    @Test
    void higherPriorityWinsForOverlappingRules() {
        // 매매거래정지 + 상장폐지사유 → 더 구체적인 상장폐지 사유 (3장)
        assertThat(event("주권매매거래정지 (상장폐지사유 발생)", true).rule()).isEqualTo(DELISTING);
    }

    @Test
    void samePriorityPicksSmallerId() {
        ClassificationRule a = rule(7, List.of("소송"), List.of(), FilerCondition.ANY, EventType.LAWSUIT, 20);
        ClassificationRule b = rule(8, List.of("제기"), List.of(), FilerCondition.ANY, EventType.LAWSUIT, 20);

        assertThat(new EventClassifier(List.of(b, a)).match("소송등의제기", false, "x")).contains(a);
    }

    @Test
    void excludeKeywordsAndFilerCondition() {
        assertThat(classifier.classify(disclosure("관리종목지정우려종목", true))).isEqualTo(Classification.NONE);
        assertThat(classifier.classify(disclosure("관리종목지정해제", true))).isEqualTo(Classification.NONE);
        assertThat(event("관리종목지정 (감사의견 거절)", true).rule()).isEqualTo(MANAGED);
        // 거래소 공시만 보는 규칙은 회사 공시에 걸리지 않는다
        assertThat(classifier.classify(disclosure("관리종목지정", false))).isEqualTo(Classification.NONE);
    }

    @Test
    void correctionPrefixIsKeptForResolver() {
        Classification.Event event = event("[기재정정]주요사항보고서(유상증자결정)", false);

        assertThat(event.rule()).isEqualTo(CAPITAL_INCREASE);
        assertThat(event.correction()).isTrue();
        assertThat(event.body()).isEqualTo("주요사항보고서(유상증자결정)");
    }

    @ParameterizedTest(name = "\"{0}\" → \"{1}\"")
    @CsvSource({
            "'기타주요경영사항(유상증자결정(제3자배정)철회)', 유상증자결정(제3자배정)",
            "'기타주요경영사항(유상증자결정-철회)', 유상증자결정",
            "'기타주요경영사항(유상증자결정철회의건)', 유상증자결정",
            "'기타주요경영사항(자율공시)(유상증자결정 철회)', 유상증자결정",
            "'유상증자결정철회', 유상증자결정"})
    void withdrawnNameIsInsideEnclosingParenthesis(String title, String expected) {
        assertThat(EventClassifier.withdrawnName(TitleText.compact(title))).isEqualTo(expected);
    }

    @Test
    void companyWithdrawalUsesRuleOfOriginName() {
        Classification result = classifier.classify(disclosure("기타주요경영사항(유상증자결정(제3자배정)철회)", false));

        assertThat(result).isInstanceOfSatisfying(Classification.Withdrawal.class, w -> {
            assertThat(w.rule()).isEqualTo(CAPITAL_INCREASE);
            assertThat(w.ignorable()).isFalse();
        });
    }

    @Test
    void withdrawalOfNonRiskDisclosureIsIgnored() {
        assertThat(classifier.classify(disclosure("기타주요경영사항(자기전환사채매도결정철회)", false)))
                .isInstanceOfSatisfying(Classification.Withdrawal.class, w -> assertThat(w.ignorable()).isTrue());
        // 철회 공시의 정정은 다시 적용하지 않는다
        assertThat(classifier.classify(disclosure("[기재정정]기타주요경영사항(유상증자결정철회)", false)))
                .isInstanceOfSatisfying(Classification.Withdrawal.class, w -> assertThat(w.ignorable()).isTrue());
    }

    @Test
    void correctionOrderItselfIsNotEvent() {
        assertThat(classifier.classify(disclosure("정정명령부과(2020.03.25.제출주요사항보고서(유상증자결정))", false)))
                .isEqualTo(Classification.NONE);
    }

    @Test
    void exchangeTitleWithWithdrawalWordIsNotWithdrawal() {
        // 철회 식별은 회사 공시만 (4-3)
        assertThat(classifier.classify(disclosure("주권매매거래정지 (상장폐지사유 발생, 유상증자 철회)", true)))
                .isInstanceOf(Classification.Event.class);
    }

    private Classification.Event event(String title, boolean exchange) {
        Classification result = classifier.classify(disclosure(title, exchange));
        assertThat(result).isInstanceOf(Classification.Event.class);
        return (Classification.Event) result;
    }

    private static Disclosure disclosure(String title, boolean exchange) {
        return new Disclosure("20260101000001", "00000001", title, exchange, LocalDate.of(2026, 1, 1));
    }

    private static ClassificationRule rule(long id, List<String> include, List<String> exclude, FilerCondition filer,
            EventType type, int priority) {
        return new ClassificationRule(id, type.label(), include, exclude, filer, type, type.defaultSeverity(), priority);
    }

    @Test
    void severityComesFromRule() {
        ClassificationRule low = new ClassificationRule(9, "예고", List.of("불성실공시법인지정예고"), List.of("미지정"),
                FilerCondition.EXCHANGE, EventType.UNFAITHFUL_DISCLOSURE, Severity.LOW, 40);
        Classification result = new EventClassifier(List.of(low)).classify(disclosure("불성실공시법인지정예고(공시번복)", true));

        assertThat(((Classification.Event) result).rule().severity()).isEqualTo(Severity.LOW);
    }
}
