package com.riskradar.pipeline.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.PipelineProperties;
import com.riskradar.pipeline.client.DartClient.DartCompany;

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
}
