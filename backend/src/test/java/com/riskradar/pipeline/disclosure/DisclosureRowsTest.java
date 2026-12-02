package com.riskradar.pipeline.disclosure;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.client.DartClient.Disclosure;

class DisclosureRowsTest {

    @Test
    void normalizesRunsOfSpacesInTitle() {
        assertThat(DisclosureCollectService.normalizeTitle("  관리종목지정    (감사의견 거절)\n ")).isEqualTo("관리종목지정 (감사의견 거절)");
        assertThat(DisclosureCollectService.normalizeTitle("[기재정정]주요사항보고서(유상증자결정)"))
                .isEqualTo("[기재정정]주요사항보고서(유상증자결정)");
    }

    @Test
    void exchangeFilersAreMarked() {
        assertThat(DisclosureCollectService.isExchange("유가증권시장본부")).isTrue();
        assertThat(DisclosureCollectService.isExchange("코스닥시장본부")).isTrue();
        assertThat(DisclosureCollectService.isExchange("코넥스시장본부")).isTrue();
        assertThat(DisclosureCollectService.isExchange("삼성전자")).isFalse();
        assertThat(DisclosureCollectService.isExchange(null)).isFalse();
    }

    @Test
    void rowKeepsRawTitleAndCutsLongValues() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 2, 14, 0);
        Disclosure d = new Disclosure("20250410900123", "00126380", "회사", "005930",
                "투자주의환기종목지정    (사유)", "코스닥시장본부", LocalDate.of(2025, 4, 10), null);

        Object[] row = DisclosureCollectService.toRow(d, now);

        assertThat(row).containsExactly("20250410900123", "00126380", "투자주의환기종목지정    (사유)",
                "투자주의환기종목지정 (사유)", "코스닥시장본부", true, LocalDate.of(2025, 4, 10), now);

        Disclosure longTitle = new Disclosure("20250410900124", "00126380", "회사", null, "가".repeat(400),
                "회사", LocalDate.of(2025, 4, 10), null);
        assertThat(((String) DisclosureCollectService.toRow(longTitle, now)[2])).hasSize(300);
    }
}
