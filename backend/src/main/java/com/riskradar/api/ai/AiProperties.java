package com.riskradar.api.ai;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * LLM 설정 ({@code riskradar.ai.*}, docs/service-design.md 5-6). SSAFY GMS(OpenAI 호환 프록시)로 GPT를 부른다.
 * 키는 환경변수(.env)로만 받는다.
 *
 * @param apiKey          GMS 키. 비어 있으면 AI 요약·챗봇만 503이고 서버는 정상 시작한다
 * @param model           모델 ID (예: gpt-4.1-mini)
 * @param reasoningEffort 추론 모델(gpt-5 계열)의 {@code reasoning_effort}. 비우면 보내지 않는다 (gpt-4.1 계열은 비워야 한다)
 * @param maxTokens       응답 최대 토큰 ({@code max_completion_tokens}, 추론 토큰 포함)
 * @param timeout         한 번 호출의 제한 시간
 * @param baseUrl         OpenAI 형식 API 주소 ({@code /chat/completions} 앞까지)
 * @param temperature     비우면 보내지 않는다 (gpt-5 계열은 받지 않는다). gpt-4.1-mini는 0으로 둔다:
 *                        같은 질문에도 실행마다 조회를 건너뛰거나 없는 기업을 지어냈다 (2026-12-18 페르소나 재확인)
 */
@ConfigurationProperties(prefix = "riskradar.ai")
public record AiProperties(
        String apiKey,
        @DefaultValue(AiProperties.DEFAULT_MODEL) String model,
        @DefaultValue("low") String reasoningEffort,
        @DefaultValue("4000") long maxTokens,
        @DefaultValue("60s") Duration timeout,
        @DefaultValue("https://gms.ssafy.io/gmsapi/api.openai.com/v1") String baseUrl,
        Double temperature) {

    /** gpt-5-mini는 2026-12 GMS에서 지원 종료(404 model_not_found)되어 바꿨다 */
    public static final String DEFAULT_MODEL = "gpt-4.1-mini";

    public AiProperties {
        // .env에 AI_MODEL= 처럼 빈 값으로 있으면 ${AI_MODEL:기본값}의 기본값이 쓰이지 않아 빈 모델 이름이 나간다
        if (model == null || model.isBlank()) {
            model = DEFAULT_MODEL;
        }
    }

    public boolean configured() {
        return apiKey != null && !apiKey.isBlank();
    }
}
