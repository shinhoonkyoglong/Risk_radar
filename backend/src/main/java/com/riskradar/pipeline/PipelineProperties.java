package com.riskradar.pipeline;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 데이터 파이프라인 설정 ({@code riskradar.pipeline.*}). API 키는 환경변수(.env)로만 받는다.
 *
 * @param dart  DART OpenAPI (기업개황·공시·재무)
 * @param stock 금융위원회 주식시세정보 (공공데이터포털)
 */
@ConfigurationProperties(prefix = "riskradar.pipeline")
public record PipelineProperties(
        @DefaultValue Dart dart,
        @DefaultValue Stock stock) {

    /**
     * @param apiKey       DART 인증키 ({@code DART_API_KEY})
     * @param callInterval 호출 사이 대기 (일 2만 건 한도, 너무 빠르면 연결을 끊음)
     */
    public record Dart(
            String apiKey,
            @DefaultValue("https://opendart.fss.or.kr/api") String baseUrl,
            @DefaultValue("150ms") Duration callInterval) {
    }

    /**
     * @param serviceKey   공공데이터포털 인증키 ({@code DATA_GO_KR_KEY}). <b>URL 인코딩된 키</b>를 그대로 넣는다
     * @param callInterval 호출 사이 대기 (일 1만 건 한도)
     */
    public record Stock(
            String serviceKey,
            @DefaultValue("https://apis.data.go.kr/1160100/GetStockSecuritiesInfoService_V2") String baseUrl,
            @DefaultValue("300ms") Duration callInterval) {
    }
}
