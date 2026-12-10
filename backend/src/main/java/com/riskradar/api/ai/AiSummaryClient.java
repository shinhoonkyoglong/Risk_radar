package com.riskradar.api.ai;

/**
 * 요약 문장을 만드는 LLM 호출. 테스트는 이 인터페이스를 Mock으로 바꾼다.
 * <p>트랜잭션 안에서 부르지 않는다 (응답을 기다리는 동안 DB 커넥션을 잡지 않도록).
 */
public interface AiSummaryClient {

    /**
     * @throws com.riskradar.common.exception.BusinessException 키가 없으면 {@code AI_NOT_CONFIGURED},
     *         호출 실패·거절·빈 응답이면 {@code AI_SUMMARY_FAILED}
     */
    Completion complete(String system, String prompt);

    /**
     * @param model 실제로 응답한 모델 (fallback이 일어나면 요청한 모델과 다를 수 있다)
     */
    record Completion(String text, String model, Long inputTokens, Long outputTokens) {
    }
}
