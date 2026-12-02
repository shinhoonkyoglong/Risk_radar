package com.riskradar.pipeline.client;

import static com.riskradar.pipeline.client.FakeApiServer.stockItem;
import static com.riskradar.pipeline.client.FakeApiServer.stockResponse;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.PipelineProperties;
import com.riskradar.pipeline.client.StockPriceClient.StockPrice;

class StockPriceClientTest {

    private static final String ENCODED_KEY = "abc%2Fdef%3D%3D";

    private StockPriceClient client(FakeApiServer server, String key) {
        return new StockPriceClient(new PipelineProperties(
                new PipelineProperties.Dart(null, "http://unused", Duration.ZERO),
                new PipelineProperties.Stock(key, server.baseUrl(), Duration.ZERO)));
    }

    @Test
    void parsesAllStocksOfDayAndKeepsEncodedKeyAsIs() throws Exception {
        String items = "{\"item\":[" + stockItem("20261127", "005930", "삼성전자", "KOSPI", "179100") + ","
                + stockItem("20261127", "000660", "SK하이닉스", "KOSPI", "500000") + "]}";
        try (FakeApiServer server = new FakeApiServer("/getStockPriceInfo_V2", q -> stockResponse(2, items))) {
            List<StockPrice> prices = client(server, ENCODED_KEY).pricesOn(LocalDate.of(2026, 11, 27));

            assertThat(prices).hasSize(2);
            StockPrice first = prices.get(0);
            assertThat(first.tradeDate()).isEqualTo(LocalDate.of(2026, 11, 27));
            assertThat(first.stockCode()).isEqualTo("005930");
            assertThat(first.market()).isEqualTo("KOSPI");
            assertThat(first.closePrice()).isEqualByComparingTo(new BigDecimal("179100"));
            assertThat(first.volume()).isEqualTo(1234L);
            assertThat(first.marketCap()).isEqualByComparingTo(new BigDecimal("5000000000"));
            // 인코딩된 키를 다시 인코딩하면(%25 2F) 키 오류가 난다
            assertThat(server.rawQueries.get(0)).contains("serviceKey=" + ENCODED_KEY).contains("basDt=20261127");
        }
    }

    @Test
    void emptyItemsStringAndSingleObjectAreHandled() throws Exception {
        try (FakeApiServer empty = new FakeApiServer("/getStockPriceInfo_V2", q -> stockResponse(0, "\"\""))) {
            assertThat(client(empty, ENCODED_KEY).pricesOn(LocalDate.of(2026, 11, 28))).isEmpty();
        }
        String single = "{\"item\":" + stockItem("20261127", "005930", "삼성전자", "KOSPI", "179100") + "}";
        try (FakeApiServer one = new FakeApiServer("/getStockPriceInfo_V2", q -> stockResponse(1, single))) {
            assertThat(client(one, ENCODED_KEY).pricesOn(LocalDate.of(2026, 11, 27))).hasSize(1);
        }
    }

    @Test
    void historyUsesExclusiveEndAndFiltersExactCode() throws Exception {
        // likeSrtnCd는 앞부분 일치라 다른 종목도 섞여 올 수 있다
        String items = "{\"item\":[" + stockItem("20250410", "001570", "금양", "KOSPI", "9000") + ","
                + stockItem("20250410", "0015701", "다른종목", "KOSPI", "1") + "]}";
        try (FakeApiServer server = new FakeApiServer("/getStockPriceInfo_V2", q -> stockResponse(2, items))) {
            List<StockPrice> rows = client(server, ENCODED_KEY)
                    .history("001570", LocalDate.of(2020, 1, 1), LocalDate.of(2026, 12, 1));

            assertThat(rows).extracting(StockPrice::stockCode).containsExactly("001570");
            assertThat(server.rawQueries.get(0))
                    .contains("likeSrtnCd=001570", "beginBasDt=20200101", "endBasDt=20261202");
        }
    }

    @Test
    void pagesUntilTotalCount() throws Exception {
        String items = "{\"item\":[" + stockItem("20261127", "005930", "삼성전자", "KOSPI", "1") + "]}";
        try (FakeApiServer server = new FakeApiServer("/getStockPriceInfo_V2", q -> stockResponse(7000, items))) {
            client(server, ENCODED_KEY).pricesOn(LocalDate.of(2026, 11, 27));
            assertThat(server.rawQueries).hasSize(2);
            assertThat(server.rawQueries.get(1)).contains("pageNo=2");
        }
    }

    @Test
    void errorResultCodeAndMissingKeyFail() throws Exception {
        String error = "{\"response\":{\"header\":{\"resultCode\":\"30\",\"resultMsg\":\"SERVICE KEY IS NOT REGISTERED\"}}}";
        try (FakeApiServer server = new FakeApiServer("/getStockPriceInfo_V2", q -> error)) {
            assertThatThrownBy(() -> client(server, ENCODED_KEY).pricesOn(LocalDate.of(2026, 11, 27)))
                    .isInstanceOf(PipelineException.class).hasMessageContaining("30");
            assertThatThrownBy(() -> client(server, "").pricesOn(LocalDate.of(2026, 11, 27)))
                    .isInstanceOf(PipelineException.class).hasMessageContaining("DATA_GO_KR_KEY");
        }
    }
}
