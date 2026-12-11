package com.riskradar.api.ai;

import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/** Claude API(Messages) 호출. 공식 Java SDK를 쓴다. */
@Component
public class ClaudeSummaryClient implements AiSummaryClient {

    private static final Logger log = LoggerFactory.getLogger(ClaudeSummaryClient.class);
    /** server-side fallback 베타 헤더 값. 챗봇도 같이 쓴다 */
    public static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final ClaudeClientHolder holder;
    private final AiProperties properties;

    public ClaudeSummaryClient(ClaudeClientHolder holder) {
        this.holder = holder;
        this.properties = holder.properties();
    }

    @Override
    public Completion complete(String system, String prompt) {
        MessageCreateParams.Builder builder = MessageCreateParams.builder()
                .model(properties.model())
                .maxTokens(properties.maxTokens())
                .system(system)
                .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(properties.effort())).build())
                .addUserMessage(prompt);
        if (properties.fallback()) {
            // 거절(stop_reason=refusal)되면 서버가 분류별 기본 모델로 다시 시도한다
            builder.putAdditionalHeader("anthropic-beta", FALLBACK_BETA)
                    .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
        }
        Message message;
        try {
            message = holder.client().messages().create(builder.build());
        } catch (AnthropicServiceException e) {
            log.warn("Claude API 오류: status={}, type={}", e.statusCode(), e.type().orElse(null));
            throw new BusinessException(ErrorCode.AI_SUMMARY_FAILED);
        } catch (AnthropicException e) {
            log.warn("Claude API 호출 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.AI_SUMMARY_FAILED);
        }

        StopReason stop = message.stopReason().orElse(null);
        if (!StopReason.END_TURN.equals(stop)) {
            log.warn("Claude 응답이 끝나지 않음: stopReason={}, details={}", stop, message.stopDetails().orElse(null));
            throw new BusinessException(ErrorCode.AI_SUMMARY_FAILED);
        }
        String text = message.content().stream()
                .flatMap(block -> block.text().stream())
                .map(TextBlock::text)
                .collect(Collectors.joining("\n"));
        return new Completion(text, message.model().asString(),
                message.usage().inputTokens(), message.usage().outputTokens());
    }
}
