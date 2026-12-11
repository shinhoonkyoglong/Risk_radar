package com.riskradar.api.ai;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Claude API 설정 ({@code riskradar.ai.*}, docs/service-design.md 5-6). 키는 환경변수(.env)로만 받는다.
 *
 * @param apiKey    Anthropic Console에서 발급한 API 키. 비어 있으면 AI 요약만 503이고 서버는 정상 시작한다
 * @param model     모델 ID
 * @param effort    low / medium / high / xhigh / max. 짧은 요약이라 low
 * @param maxTokens 응답 최대 토큰 (생각 + 본문)
 * @param timeout   한 번 호출의 제한 시간
 * @param baseUrl   API 주소. 비우면 공식 주소. 테스트에서 가짜 서버를 가리킬 때만 쓴다
 * @param fallback  안전 분류기가 거절하면 서버 쪽에서 다른 모델로 다시 시도 (server-side fallback, 베타).
 *                  형식이 틀리면 모든 요약이 실패하므로 실제 키로 확인하기 전에는 꺼 둔다
 */
@ConfigurationProperties(prefix = "riskradar.ai")
public record AiProperties(
        String apiKey,
        @DefaultValue("claude-opus-5-5") String model,
        @DefaultValue("low") String effort,
        @DefaultValue("4000") long maxTokens,
        @DefaultValue("60s") Duration timeout,
        String baseUrl,
        @DefaultValue("false") boolean fallback) {

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
