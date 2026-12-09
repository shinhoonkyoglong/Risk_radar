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

    @Test
    void parsesFinancialAccountsAndAmounts() throws Exception {
        String json = FakeApiServer.financialResponse(String.join(",",
                FakeApiServer.accountItem("00122694", "CFS", "IS", "매출액", "20241114003021", "23,406,072,736", "84,986,894,131"),
                FakeApiServer.accountItem("00122694", "CFS", "BS", "이익잉여금", "20241114003021", "-23,730,141,406", null),
                FakeApiServer.accountItem("00122694", "OFS", "BS", "자본총계", "20241114003021", "-", null)));
        try (FakeApiServer server = new FakeApiServer("/fnlttMultiAcnt.json", q -> json)) {
            var accounts = client(server).financials(java.util.List.of("00122694", "00106119"), 2024, "11014");

            assertThat(accounts).hasSize(3);
            assertThat(accounts.get(0).current()).isEqualTo(23_406_072_736L);
            assertThat(accounts.get(0).currentCumulative()).isEqualTo(84_986_894_131L);
            assertThat(accounts.get(1).current()).isEqualTo(-23_730_141_406L);
            assertThat(accounts.get(1).currentCumulative()).isNull();
            assertThat(accounts.get(2).current()).isNull();
            assertThat(server.rawQueries.get(0)).contains("bsns_year=2024", "reprt_code=11014", "00122694", "00106119");
        }
        try (FakeApiServer none = new FakeApiServer("/fnlttMultiAcnt.json", q -> "{\"status\":\"013\"}")) {
            assertThat(client(none).financials(java.util.List.of("00122694"), 2026, "11011")).isEmpty();
        }
    }

    @Test
    void parsesAuditRowsKeepingRawText() throws Exception {
        String json = """
                {"status":"000","list":[
                 {"rcept_no":"20250321001823","bsns_year":"제70기\\n(당기)","adtor":"한울\\n회계법인","adt_opinion":"의견거절"},
                 {"rcept_no":"20250321001823","bsns_year":"제69기\\n(전기)","adtor":"삼일","adt_opinion":"적정의견"}]}
                """;
        try (FakeApiServer server = new FakeApiServer("/accnutAdtorNmNdAdtOpinion.json", q -> json)) {
            var rows = client(server).auditOpinions("00106119", 2024);

            assertThat(rows).hasSize(2);
            assertThat(rows.get(0).period()).isEqualTo("제70기\n(당기)");
            assertThat(rows.get(0).opinion()).isEqualTo("의견거절");
            assertThat(server.rawQueries.get(0)).contains("corp_code=00106119", "bsns_year=2024", "reprt_code=11011");
        }
    }
}
