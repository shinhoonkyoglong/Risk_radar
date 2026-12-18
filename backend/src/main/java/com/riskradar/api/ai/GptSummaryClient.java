package com.riskradar.api.ai;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** GPT(GMS) 한 번 호출로 요약 문장을 만든다. */
@Component
public class GptSummaryClient implements AiSummaryClient {

    private static final Logger log = LoggerFactory.getLogger(GptSummaryClient.class);

    private final GmsClient gms;

    public GptSummaryClient(GmsClient gms) {
        this.gms = gms;
    }

    @Override
    public Completion complete(String system, String prompt) {
        ObjectNode body = gms.newRequest(system, gms.properties().maxTokens());
        body.withArray("messages").addObject().put("role", "user").put("content", prompt);

        JsonNode response = gms.chatCompletion(body, ErrorCode.AI_SUMMARY_FAILED);
        JsonNode choice = response.path("choices").path(0);
        String finish = choice.path("finish_reason").asString("");
        JsonNode message = choice.path("message");
        if (!"stop".equals(finish) || GptSummaryClient.refused(message)) {
            log.warn("GPT 응답이 끝나지 않음: finishReason={}", finish);
            throw new BusinessException(ErrorCode.AI_SUMMARY_FAILED);
        }
        JsonNode usage = response.path("usage");
        return new Completion(message.path("content").asString(""), response.path("model").asString(gms.properties().model()),
                usage.path("prompt_tokens").asLong(), usage.path("completion_tokens").asLong());
    }

    /** 모델이 거절하면 {@code message.refusal}에 이유가 온다 */
    public static boolean refused(JsonNode message) {
        JsonNode refusal = message.path("refusal");
        return refusal.isString() && !refusal.asString().isBlank();
    }
}
