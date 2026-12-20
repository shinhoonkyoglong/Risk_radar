package com.riskradar.api.chat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.riskradar.api.ai.GmsClient;
import com.riskradar.api.ai.GptSummaryClient;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import tools.jackson.core.JacksonException;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * GPT(GMS, OpenAI Chat Completions) 함수 호출 루프.
 * <p>모델이 {@code tool_calls}로 멈추면 도구를 실행해 {@code role: tool} 메시지로 돌려주고, {@code stop}이 올 때까지 반복한다.
 * 모델의 응답 메시지는 그대로 다음 요청에 넣는다.
 */
@Component
public class GptChatModel implements ChatModel {

    private static final Logger log = LoggerFactory.getLogger(GptChatModel.class);
    private static final TypeReference<Map<String, Object>> MAP = new TypeReference<>() {
    };
    /** OpenAI 형식에는 도구 결과의 오류 표시가 없어 내용 앞에 붙인다 */
    static final String ERROR_PREFIX = "[오류] ";

    private final GmsClient gms;
    private final ChatProperties chat;

    public GptChatModel(GmsClient gms, ChatProperties chat) {
        this.gms = gms;
        this.chat = chat;
    }

    @Override
    public Result converse(String system, List<ChatTool> tools, List<Message> history, boolean requireTool,
            ToolExecutor executor) {
        JsonMapper json = gms.json();
        ObjectNode body = gms.newRequest(system, chat.maxTokens());
        ArrayNode messages = body.withArray("messages");
        for (Message m : history) {
            messages.addObject().put("role", m.role()).put("content", m.content());
        }
        ArrayNode toolArray = body.putArray("tools");
        for (ChatTool tool : tools) {
            ObjectNode function = toolArray.addObject().put("type", "function").putObject("function");
            function.put("name", tool.name()).put("description", tool.description());
            ObjectNode parameters = function.putObject("parameters").put("type", "object");
            parameters.set("properties", json.valueToTree(tool.properties()));
            parameters.set("required", json.valueToTree(tool.required()));
        }

        List<ToolCall> calls = new ArrayList<>();
        long inputTokens = 0;
        long outputTokens = 0;
        for (int round = 0; ; round++) {
            // 첫 응답만 도구를 강제한다. 다음부터는 결과를 보고 답하거나 더 조회한다
            body.put("tool_choice", round == 0 && requireTool && !tools.isEmpty() ? "required" : "auto");
            JsonNode response = gms.chatCompletion(body, ErrorCode.AI_CHAT_FAILED);   // 키가 없으면 AI_NOT_CONFIGURED
            inputTokens += response.path("usage").path("prompt_tokens").asLong();
            outputTokens += response.path("usage").path("completion_tokens").asLong();
            JsonNode choice = response.path("choices").path(0);
            String finish = choice.path("finish_reason").asString("");
            JsonNode message = choice.path("message");
            JsonNode toolCalls = message.path("tool_calls");
            boolean wantsTools = toolCalls.isArray() && !toolCalls.isEmpty();

            if (!wantsTools && "stop".equals(finish) && !GptSummaryClient.refused(message)) {
                String text = message.path("content").asString("").strip();
                return new Result(text, response.path("model").asString(gms.properties().model()),
                        inputTokens, outputTokens, calls);
            }
            if (!wantsTools) {
                log.warn("GPT 응답이 끝나지 않음: finishReason={}, refused={}", finish, GptSummaryClient.refused(message));
                throw new BusinessException(ErrorCode.AI_CHAT_FAILED);
            }
            if (round >= chat.maxToolRounds()) {
                log.warn("도구 호출 횟수 초과: rounds={}, calls={}", round, calls.size());
                throw new BusinessException(ErrorCode.AI_CHAT_FAILED);
            }

            messages.add(message);
            for (JsonNode toolCall : toolCalls) {
                ToolOutput output = run(json, toolCall, executor, calls);
                messages.addObject()
                        .put("role", "tool")
                        .put("tool_call_id", toolCall.path("id").asString(""))
                        .put("content", output.error() ? ERROR_PREFIX + output.content() : output.content());
            }
        }
    }

    private static ToolOutput run(JsonMapper json, JsonNode toolCall, ToolExecutor executor, List<ToolCall> calls) {
        String name = toolCall.path("function").path("name").asString("");
        Map<String, Object> input = null;
        try {
            JsonNode arguments = json.readTree(toolCall.path("function").path("arguments").asString("{}"));
            if (arguments.isObject()) {
                input = json.convertValue(arguments, MAP);
            }
        } catch (JacksonException e) {
            input = null;
        }
        ToolOutput output = input == null
                ? ToolOutput.error("입력을 읽을 수 없습니다. JSON 객체로 다시 보내 주세요.")
                : executor.execute(name, input);
        calls.add(new ToolCall(name, input == null ? Map.of() : input, output.error(), output.source()));
        return output;
    }
}
