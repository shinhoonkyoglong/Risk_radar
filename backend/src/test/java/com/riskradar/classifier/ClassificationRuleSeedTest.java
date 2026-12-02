package com.riskradar.classifier;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import com.riskradar.TestcontainersConfiguration;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;

/**
 * Flyway로 들어간 초기 규칙(V202612021410)을 실제 공시 제목으로 확인한다.
 * 제목은 대상 기업 공시(2019~2026)에서 그대로 가져왔다. X = 거래소 공시, C = 회사 공시.
 */
@SpringBootTest
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class ClassificationRuleSeedTest {

    @Autowired
    ClassificationRuleReader ruleReader;

    EventClassifier classifier;

    @BeforeEach
    void setUp() {
        classifier = new EventClassifier(ruleReader.enabledRules());
    }

    @ParameterizedTest(name = "[{0}] {1} → {2}")
    @CsvSource(delimiter = '|', textBlock = """
            X | 주권매매거래정지기간변경(상장폐지사유 발생)                    | DELISTING_CAUSE
            X | 주권매매거래정지해제(상장폐지에 따른 정리매매 개시)            | DELISTING_CAUSE
            X | 기타시장안내(코스닥시장위원회 개최결과 및 상장폐지결정)         | DELISTING_CAUSE
            X | 투자유의안내(상장폐지기준 해당)                                | DELISTING_CAUSE
            C | 회생절차개시결정                                               | REHABILITATION
            C | 주요사항보고서(회생절차개시신청)                               | REHABILITATION
            X | 주권매매거래정지기간변경(회생절차개시신청)                     | REHABILITATION
            C | 파산신청                                                       | REHABILITATION
            C | 주요사항보고서(부도발생)                                       | DEFAULT_ON_DEBT
            C | 사채원리금미지급발생(제1회차CB)                                 | DEFAULT_ON_DEBT
            C | 투자판단관련주요경영사항(전자방식외상매출채권에대한거래정지처분) | DEFAULT_ON_DEBT
            X | 기타시장안내(상장적격성 실질심사 대상 결정)                     | LISTING_REVIEW
            X | 주권매매거래정지(상장적격성 실질심사 대상(사유발생))            | LISTING_REVIEW
            X | 기타시장안내(상장적격성실질심사사유추가)                       | LISTING_REVIEW
            X | 주권매매거래정지(관리종목지정사유발생)                         | MANAGED_STOCK
            X | 관리종목지정 (감사의견 거절)                                   | MANAGED_STOCK
            X | 투자유의안내                                                   | MANAGED_STOCK
            C | 내부결산시점관리종목지정ㆍ형식적상장폐지ㆍ상장적격성실질심사사유발생 | MANAGED_STOCK
            X | 조회공시요구(풍문또는보도)(감사의견 비적정설)                   | AUDIT_RUMOR
            C | 반기검토(감사)의견부적정등사실확인(자본잠식률100분의50이상또는자기자본10억원미만포함) | CAPITAL_IMPAIRMENT_DISCLOSURE
            C | 자본잠식50%이상또는매출액50억원미만사실발생                     | CAPITAL_IMPAIRMENT_DISCLOSURE
            C | 횡령ㆍ배임혐의발생                                             | EMBEZZLEMENT
            X | 조회공시요구(풍문또는보도)(전대표이사의 횡령ㆍ배임 혐의설)       | EMBEZZLEMENT
            X | 불성실공시법인지정(공시번복)                                   | UNFAITHFUL_DISCLOSURE
            X | 주권매매거래정지(불성실공시법인지정)                           | UNFAITHFUL_DISCLOSURE
            X | 기타시장안내(관리종목지정우려종목)(주가 1,000원 미달)            | MANAGED_WARNING
            X | 주권매매거래정지(투자자보호)                                   | TRADING_HALT
            X | 주권매매거래정지(풍문또는보도관련)                             | TRADING_HALT
            C | 소송등의제기ㆍ신청(경영권분쟁소송)                              | LAWSUIT
            C | 최대주주변경                                                   | MAJOR_SHAREHOLDER_CHANGE
            C | 최대주주변경을수반하는주식양수도계약체결                       | MAJOR_SHAREHOLDER_CHANGE
            C | 주요사항보고서(전환사채권발행결정)                             | CONVERTIBLE_BOND
            C | 주요사항보고서(신주인수권부사채권발행결정)                     | CONVERTIBLE_BOND
            C | [기재정정]주요사항보고서(유상증자결정)                         | CAPITAL_INCREASE
            """)
    void realTitlesAreClassified(String filer, String title, EventType expected) {
        Classification result = classifier.classify(disclosure(title, "X".equals(filer)));

        assertThat(result).isInstanceOfSatisfying(Classification.Event.class,
                event -> assertThat(event.rule().eventType()).isEqualTo(expected));
    }

    @ParameterizedTest(name = "[{0}] {1}")
    @CsvSource(delimiter = '|', textBlock = """
            C | 최대주주등소유주식변동신고서
            C | 최대주주변경을수반하는주식담보제공계약체결
            C | 파산신청기각
            C | 회생절차개시신청기각
            C | 회생절차종결결정
            C | 회생절차개시신청(종속회사의주요경영사항)
            C | 유상증자결정(종속회사의주요경영사항)
            C | 유상증자최종발행가액확정
            C | 소송등의판결ㆍ결정
            C | 소송등의판결ㆍ결정(제3자배정유상증자발행금지등가처분)
            C | 횡령ㆍ배임혐의진행사항
            C | 피보증(담보제공포함)법인의회생절차및파산절차관련사실등발생
            X | 조회공시요구(풍문또는보도)(채권자에의한 파산신청설)
            X | 불성실공시법인미지정(지정유예)
            X | 매매거래정지및정지해제(중요내용공시)
            X | 주권매매거래정지(무상증자)
            X | 관리종목지정해제
            X | 기타시장안내(관리종목지정사유추가관련시장조치사항안내)
            X | 주권매매거래정지기간변경(상장폐지사유 해소)
            X | 주권매매거래정지해제(상장적격성 실질심사 대상 제외 결정)
            X | 기타시장안내(상장적격성 실질심사 대상 결정 기한 안내)
            C | 상장폐지결정(코스닥시장 이전상장)
            C | 정정명령부과(2020.03.25.제출주요사항보고서(전환사채권발행결정))
            """)
    void nonRiskTitlesAreSkipped(String filer, String title) {
        assertThat(classifier.classify(disclosure(title, "X".equals(filer)))).isEqualTo(Classification.NONE);
    }

    @Test
    void unfaithfulDisclosureNoticeIsLow() {
        Classification notice = classifier.classify(disclosure("불성실공시법인지정예고(공시불이행)", true));
        Classification designation = classifier.classify(disclosure("불성실공시법인지정(공시불이행)", true));

        assertThat(((Classification.Event) notice).rule().severity()).isEqualTo(Severity.LOW);
        assertThat(((Classification.Event) designation).rule().severity()).isEqualTo(Severity.MEDIUM);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource(delimiter = '|', textBlock = """
            기타주요경영사항(제3자배정 유상증자 결정 철회)              | CAPITAL_INCREASE
            기타주요경영사항(유상증자(제3자배정)결정 철회)              | CAPITAL_INCREASE
            기타주요경영사항(전환사채권발행결정(제8회차) 철회)          | CONVERTIBLE_BOND
            기타주요경영사항(제11회차 CB 발행결정 철회)                 | CONVERTIBLE_BOND
            기타주요경영사항(전환사채발행결정 철회(제24회차, 제25회차)) | CONVERTIBLE_BOND
            """)
    void withdrawalsFindOriginType(String title, EventType expected) {
        assertThat(classifier.classify(disclosure(title, false))).isInstanceOfSatisfying(
                Classification.Withdrawal.class, w -> assertThat(w.rule().eventType()).isEqualTo(expected));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            기타주요경영사항(임시주주총회 소집 철회)
            기타주요경영사항(자기전환사채(제8회차) 매도결정 철회)
            기타주요경영사항(타법인주식및출자증권취득결정 철회)
            임원ㆍ주요주주특정증권등거래계획철회보고서
            """)
    void withdrawalsOfNonRiskDisclosuresAreIgnored(String title) {
        assertThat(classifier.classify(disclosure(title, false))).isInstanceOfSatisfying(
                Classification.Withdrawal.class, w -> assertThat(w.ignorable()).isTrue());
    }

    private static Disclosure disclosure(String title, boolean exchange) {
        return new Disclosure("20260101000001", "00000001", title, exchange, LocalDate.of(2026, 1, 1));
    }
}
