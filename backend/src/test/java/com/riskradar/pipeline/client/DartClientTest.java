package com.riskradar.pipeline.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.PipelineProperties;
import com.riskradar.pipeline.client.DartClient.DartApiException;
import com.riskradar.pipeline.client.DartClient.DartCompany;
import com.riskradar.pipeline.client.DartClient.DisclosurePage;

class DartClientTest {

    private DartClient client(FakeApiServer server) {
        return new DartClient(new PipelineProperties(
                new PipelineProperties.Dart("dart-key", server.baseUrl(), Duration.ZERO),
                new PipelineProperties.Stock(null, "http://unused", Duration.ZERO)));
    }

    @Test
    void parsesCompany() throws Exception {
        String json = """
                {"status":"000","message":"정상","corp_code":"00126380","corp_name":"삼성전자(주)",
                 "stock_code":"005930","corp_cls":"Y","induty_code":"264"}
                """;
        try (FakeApiServer server = new FakeApiServer("/company.json", q -> json)) {
            DartCompany company = client(server).company("00126380").orElseThrow();

            assertThat(company).isEqualTo(new DartCompany("00126380", "삼성전자(주)", "005930", "Y", "264"));
            assertThat(server.rawQueries.get(0)).contains("crtfc_key=dart-key", "corp_code=00126380");
        }
    }

    @Test
    void blankStockAndIndustryBecomeNull() throws Exception {
        String json = """
                {"status":"000","corp_name":"폐지기업","stock_code":" ","corp_cls":"E","induty_code":""}
                """;
        try (FakeApiServer server = new FakeApiServer("/company.json", q -> json)) {
            DartCompany company = client(server).company("00000001").orElseThrow();
            assertThat(company.stockCode()).isNull();
            assertThat(company.indutyCode()).isNull();
        }
    }

    @Test
    void noDataIsEmptyAndOtherStatusFails() throws Exception {
        try (FakeApiServer none = new FakeApiServer("/company.json", q -> "{\"status\":\"013\",\"message\":\"없음\"}")) {
            assertThat(client(none).company("99999999")).isEmpty();
        }
        try (FakeApiServer limit = new FakeApiServer("/company.json",
                q -> "{\"status\":\"020\",\"message\":\"요청 제한을 초과하였습니다.\"}")) {
            assertThatThrownBy(() -> client(limit).company("00126380"))
                    .isInstanceOf(PipelineException.class).hasMessageContaining(" 020 ");
        }
    }

    @Test
    void parsesDisclosurePageKeepingRawTitle() throws Exception {
        String json = FakeApiServer.disclosureResponse(1, 2,
                FakeApiServer.disclosureItem("20250410900123", "00126380", "관리종목지정    (감사의견 거절)", "코스닥시장본부"));
        try (FakeApiServer server = new FakeApiServer("/list.json", q -> json)) {
            DisclosurePage page = client(server).disclosures(null, LocalDate.of(2025, 4, 9), LocalDate.of(2025, 4, 10), 1);

            assertThat(page.totalPage()).isEqualTo(2);
            assertThat(page.hasNext()).isTrue();
            assertThat(page.items()).singleElement().satisfies(d -> {
                assertThat(d.rceptNo()).isEqualTo("20250410900123");
                assertThat(d.reportName()).isEqualTo("관리종목지정    (감사의견 거절)");
                assertThat(d.filerName()).isEqualTo("코스닥시장본부");
                assertThat(d.rceptDate()).isEqualTo(LocalDate.of(2025, 4, 10));
            });
            // 시장 전체 조회: corp_code 없이, 접수일 오름차순
            assertThat(server.rawQueries.get(0))
                    .contains("bgn_de=20250409", "end_de=20250410", "sort_mth=asc", "page_no=1", "page_count=100")
                    .doesNotContain("corp_code");
        }
    }

    @Test
    void noDisclosuresIsEmptyPageAndLimitIsFatal() throws Exception {
        LocalDate day = LocalDate.of(2025, 4, 10);
        try (FakeApiServer none = new FakeApiServer("/list.json", q -> "{\"status\":\"013\",\"message\":\"없음\"}")) {
            DisclosurePage page = client(none).disclosures("00126380", day, day, 1);
            assertThat(page.items()).isEmpty();
            assertThat(page.hasNext()).isFalse();
            assertThat(none.rawQueries.get(0)).contains("corp_code=00126380");
        }
        try (FakeApiServer limit = new FakeApiServer("/list.json", q -> "{\"status\":\"020\",\"message\":\"초과\"}")) {
            assertThatThrownBy(() -> client(limit).disclosures(null, day, day, 1))
                    .isInstanceOfSatisfying(DartApiException.class, e -> assertThat(e.fatal()).isTrue());
        }
        try (FakeApiServer other = new FakeApiServer("/list.json", q -> "{\"status\":\"100\",\"message\":\"부적절한 값\"}")) {
            assertThatThrownBy(() -> client(other).disclosures("00126380", day, day, 1))
                    .isInstanceOfSatisfying(DartApiException.class, e -> assertThat(e.fatal()).isFalse());
        }
    }
}
