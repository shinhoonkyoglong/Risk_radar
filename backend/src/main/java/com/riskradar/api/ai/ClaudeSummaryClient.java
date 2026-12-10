package com.riskradar.api.ai;

import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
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
    private static final String FALLBACK_BETA = "server-side-fallback-2026-07-01";

    private final AiProperties properties;
    private volatile AnthropicClient client;

    public ClaudeSummaryClient(AiProperties properties) {
        this.properties = properties;
    }

    @Override
    public Completion complete(String system, String prompt) {
        if (!properties.configured()) {
            throw new BusinessException(ErrorCode.AI_NOT_CONFIGURED);
        }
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
            message = client().messages().create(builder.build());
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

    private AnthropicClient client() {
        AnthropicClient current = client;
        if (current == null) {
            synchronized (this) {
                if (client == null) {
                    client = AnthropicOkHttpClient.builder()
                            .apiKey(properties.apiKey())
                            .timeout(properties.timeout())
                            .build();
                }
                current = client;
            }
        }
        return current;
    }
}
