package com.riskradar.pipeline.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.LocalDate;

import org.junit.jupiter.api.Test;

import com.riskradar.pipeline.PipelineException;
import com.riskradar.pipeline.PipelineProperties;

/** 호출 실패 메시지에 인증키가 남지 않는지 (리뷰 #13) */
class ApiErrorsTest {

    private static final String DART_KEY = "dartsecret123";
    private static final String STOCK_KEY = "abc%2Fdef%3D%3D";   // 공공데이터포털 인코딩 키

    @Test
    void masksKeyInAnyEncodingAndParameterValue() {
        String text = "I/O error on GET request for \"http://x/list.json?crtfc_key=dartsecret123&corp_code=1\""
                + " serviceKey=abc%2Fdef%3D%3D, decoded abc/def==, double abc%252Fdef%253D%253D";

        String masked = ApiErrors.mask(text, DART_KEY, STOCK_KEY);

        assertThat(masked).doesNotContain("dartsecret123", "abc%2Fdef", "abc/def", "abc%252F")
                .contains("crtfc_key=***", "serviceKey=***", "corp_code=1");
    }

    @Test
    void connectionFailureMessageHasNoKeyAndNoCause() throws Exception {
        String deadUrl;
        try (FakeApiServer server = new FakeApiServer("/x", q -> "{}")) {
            deadUrl = server.baseUrl();
        }   // 닫힌 포트 → ResourceAccessException (메시지에 URL 전체가 들어감)
        PipelineProperties properties = new PipelineProperties(
                new PipelineProperties.Dart(DART_KEY, deadUrl, Duration.ZERO),
                new PipelineProperties.Stock(STOCK_KEY, deadUrl, Duration.ZERO));

        assertThatThrownBy(() -> new DartClient(properties).company("00126380"))
                .isInstanceOf(PipelineException.class)
                .hasNoCause()
                .hasMessageContaining("ResourceAccessException")
                .hasMessageNotContaining(DART_KEY);
        assertThatThrownBy(() -> new StockPriceClient(properties).pricesOn(LocalDate.of(2025, 6, 9)))
                .isInstanceOf(PipelineException.class)
                .hasNoCause()
                .hasMessageNotContaining("abc%2Fdef")
                .hasMessageNotContaining("abc/def");
    }
}
