package com.riskradar.api.chat;

import java.util.List;
import java.util.Map;

/**
 * 도구를 쓰는 대화 모델 호출. 테스트는 이 인터페이스를 Mock으로 바꾼다.
 * <p>트랜잭션 안에서 부르지 않는다 (응답과 도구 실행을 기다리는 동안 DB 커넥션을 잡지 않도록).
 */
public interface ChatModel {

    /**
     * 모델이 도구를 부르면 {@code executor}로 실행해 결과를 돌려주고, 모델이 답을 끝낼 때까지 반복한다.
     *
     * @param history     오래된 것부터. 마지막은 회원의 질문
     * @param requireTool 첫 응답에서 도구를 꼭 부르게 한다 (질문에 대상 기업 이름이 있을 때)
     * @throws com.riskradar.common.exception.BusinessException 키가 없으면 {@code AI_NOT_CONFIGURED},
     *         호출 실패·거절·도구 호출 횟수 초과면 {@code AI_CHAT_FAILED}
     */
    Result converse(String system, List<ChatTool> tools, List<Message> history, boolean requireTool,
            ToolExecutor executor);

    /** @param role {@code user} 또는 {@code assistant} */
    record Message(String role, String content) {

        public static final String USER = "user";
        public static final String ASSISTANT = "assistant";
    }

    @FunctionalInterface
    interface ToolExecutor {
        ToolOutput execute(String name, Map<String, Object> input);
    }

    /**
     * @param content 모델에 돌려줄 결과 (JSON 또는 글)
     * @param error   true면 모델에 오류로 알린다 (잘못된 입력, 없는 기업 등)
     * @param source  화면에 "조회한 데이터"로 보여 줄 항목 (없으면 null)
     */
    record ToolOutput(String content, boolean error, ChatAnswer.Source source) {

        public static ToolOutput ok(String content, ChatAnswer.Source source) {
            return new ToolOutput(content, false, source);
        }

        public static ToolOutput error(String message) {
            return new ToolOutput(message, true, null);
        }
    }

    /** 실제로 실행된 도구 호출 (로그·화면용) */
    record ToolCall(String name, Map<String, Object> input, boolean error, ChatAnswer.Source source) {
    }

    /** @param model 실제로 응답한 모델 (fallback이 일어나면 요청한 모델과 다를 수 있다). 토큰은 모든 라운드의 합 */
    record Result(String text, String model, long inputTokens, long outputTokens, List<ToolCall> toolCalls) {
    }
}
