package com.riskradar.api.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.core.JsonValue;
import com.anthropic.errors.AnthropicException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.models.messages.ContentBlockParam;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.MessageParam;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.StopReason;
import com.anthropic.models.messages.TextBlock;
import com.anthropic.models.messages.Tool;
import com.anthropic.models.messages.ToolResultBlockParam;
import com.anthropic.models.messages.ToolUseBlock;
import com.fasterxml.jackson.core.type.TypeReference;
import com.riskradar.api.ai.AiProperties;
import com.riskradar.api.ai.ClaudeClientHolder;
import com.riskradar.api.ai.ClaudeSummaryClient;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * Claude API(Messages) 도구 호출 루프. 공식 Java SDK를 쓴다.
 * <p>모델이 {@code tool_use}로 멈추면 도구를 실행해 {@code tool_result}로 돌려주고, {@code end_turn}이 올 때까지 반복한다.
 * 모델의 응답(생각 블록 포함)은 {@link com.anthropic.models.messages.Message#toParam()}으로 그대로 다음 요청에 넣는다.
 */
@Component
public class ClaudeChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(ClaudeChatModel.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };

    private final ClaudeClientHolder holder;
    private final ChatProperties chat;

    public ClaudeChatModel(ClaudeClientHolder holder, ChatProperties chat) {
        this.holder = holder;
        this.chat = chat;
    }

    @Override
    public Result converse(String system, List<ChatTool> tools, List<Message> history,
            ToolExecutor executor) {
        AnthropicClient client = holder.client();   // 키가 없으면 여기서 AI_NOT_CONFIGURED
        AiProperties ai = holder.properties();
        List<Tool> sdkTools = tools.stream().map(ClaudeChatModel::toSdk).toList();

        List<MessageParam> messages = new ArrayList<>();
        for (Message m : history) {
            messages.add(Message.USER.equals(m.role())
                    ? MessageParam.ofUser(m.content())
                    : MessageParam.ofAssistant(m.content()));
        }

        List<ToolCall> calls = new ArrayList<>();
        long inputTokens = 0;
        long outputTokens = 0;
        for (int round = 0; ; round++) {
            MessageCreateParams.Builder builder = MessageCreateParams.builder()
                    .model(ai.model())
                    .maxTokens(chat.maxTokens())
                    .system(system)
                    .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.of(ai.effort())).build())
                    .messages(messages);
            sdkTools.forEach(builder::addTool);
            if (ai.fallback()) {
                builder.putAdditionalHeader("anthropic-beta", ClaudeSummaryClient.FALLBACK_BETA)
                        .putAdditionalBodyProperty("fallbacks", JsonValue.from("default"));
            }

            com.anthropic.models.messages.Message response = call(client, builder.build());
            inputTokens += response.usage().inputTokens();
            outputTokens += response.usage().outputTokens();
            StopReason stop = response.stopReason().orElse(null);

            if (StopReason.END_TURN.equals(stop)) {
                String text = response.content().stream()
                        .flatMap(block -> block.text().stream())
                        .map(TextBlock::text)
                        .collect(Collectors.joining("\n"))
                        .strip();
                return new Result(text, response.model().asString(), inputTokens, outputTokens, calls);
            }
            if (!StopReason.TOOL_USE.equals(stop)) {
                log.warn("Claude 응답이 끝나지 않음: stopReason={}, details={}", stop,
                        response.stopDetails().orElse(null));
                throw new BusinessException(ErrorCode.AI_CHAT_FAILED);
            }
            if (round >= chat.maxToolRounds()) {
                log.warn("도구 호출 횟수 초과: rounds={}, calls={}", round, calls.size());
                throw new BusinessException(ErrorCode.AI_CHAT_FAILED);
            }

            messages.add(response.toParam());
            List<ContentBlockParam> results = new ArrayList<>();
            for (var block : response.content()) {
                block.toolUse().ifPresent(use -> results.add(run(use, executor, calls)));
            }
            messages.add(MessageParam.ofUserOfContentBlockParams(results));
        }
    }

    private static ContentBlockParam run(ToolUseBlock use, ToolExecutor executor, List<ToolCall> calls) {
        Map<String, Object> input;
        try {
            input = use._input().convert(MAP);
        } catch (RuntimeException e) {
            input = null;
        }
        ToolOutput output = input == null
                ? ToolOutput.error("입력을 읽을 수 없습니다. JSON 객체로 다시 보내 주세요.")
                : executor.execute(use.name(), input);
        calls.add(new ToolCall(use.name(), input == null ? Map.of() : input, output.error(), output.source()));
        return ContentBlockParam.ofToolResult(ToolResultBlockParam.builder()
                .toolUseId(use.id())
                .content(output.content())
                .isError(output.error())
                .build());
    }

    private static com.anthropic.models.messages.Message call(AnthropicClient client, MessageCreateParams params) {
        try {
            return client.messages().create(params);
        } catch (AnthropicServiceException e) {
            log.warn("Claude API 오류: status={}, type={}", e.statusCode(), e.type().orElse(null));
            throw new BusinessException(ErrorCode.AI_CHAT_FAILED);
        } catch (AnthropicException e) {
            log.warn("Claude API 호출 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.AI_CHAT_FAILED);
        }
    }

    private static Tool toSdk(ChatTool tool) {
        Tool.InputSchema.Properties.Builder properties = Tool.InputSchema.Properties.builder();
        tool.properties().forEach((name, schema) -> properties.putAdditionalProperty(name, JsonValue.from(schema)));
        return Tool.builder()
                .name(tool.name())
                .description(tool.description())
                .inputSchema(Tool.InputSchema.builder()
                        .properties(properties.build())
                        .required(tool.required())
                        .build())
                .build();
    }
}
