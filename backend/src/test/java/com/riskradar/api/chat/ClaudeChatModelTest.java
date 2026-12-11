package com.riskradar.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.api.ai.AiProperties;
import com.riskradar.api.ai.ClaudeClientHolder;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;

/**
 * Claude 도구 호출 루프를 가짜 Messages API 서버로 확인한다 (키·비용 없이 SDK 요청·응답 형식까지).
 * 실제 모델의 답 품질은 확인하지 못한다.
 */
class ClaudeChatModelTest {

    private static final List<ChatTool> TOOLS = List.of(new ChatTool("search_companies", "기업 검색",
            Map.of("keyword", Map.of("type", "string")), List.of()));
    private static final List<ChatModel.Message> HISTORY = List.of(
            new ChatModel.Message("user", "안녕"), new ChatModel.Message("assistant", "무엇을 도와드릴까요?"),
            new ChatModel.Message("user", "삼성 찾아줘"));

    HttpServer server;
    final List<String> requests = new ArrayList<>();
    final List<Map<String, String>> headers = new ArrayList<>();
    final ConcurrentLinkedQueue<Object[]> responses = new ConcurrentLinkedQueue<>();   // {status, body}

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> h = new java.util.HashMap<>();
            exchange.getRequestHeaders().forEach((k, v) -> h.put(k.toLowerCase(java.util.Locale.ROOT), String.join(",", v)));
            headers.add(h);
            Object[] next = responses.poll();
            byte[] body = ((String) next[1]).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders((int) next[0], body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void runsToolsAndSendsResultsBackUntilEndTurn() {
        responses.add(new Object[] {200, """
                {"id":"msg_1","type":"message","role":"assistant","model":"claude-opus-5-5",
                 "content":[{"type":"thinking","thinking":"검색이 필요하다","signature":"sig-1"},
                            {"type":"tool_use","id":"toolu_1","name":"search_companies","input":{"keyword":"삼성"}}],
                 "stop_reason":"tool_use","stop_sequence":null,"usage":{"input_tokens":100,"output_tokens":20}}"""});
        responses.add(new Object[] {200, """
                {"id":"msg_2","type":"message","role":"assistant","model":"claude-opus-5-5",
                 "content":[{"type":"text","text":"삼성전자는 정상 등급입니다."}],
                 "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":300,"output_tokens":40}}"""});
        List<String> executed = new ArrayList<>();

        ChatModel.Result result = model(false).converse("시스템", TOOLS, HISTORY, (name, input) -> {
            executed.add(name + ":" + input.get("keyword"));
            return ChatModel.ToolOutput.ok("{\"companies\":[]}", new ChatAnswer.Source("기업 검색: 삼성", null));
        });

        assertThat(executed).containsExactly("search_companies:삼성");
        assertThat(result.text()).isEqualTo("삼성전자는 정상 등급입니다.");
        assertThat(result.model()).isEqualTo("claude-opus-5-5");
        assertThat(result.inputTokens()).isEqualTo(400);
        assertThat(result.outputTokens()).isEqualTo(60);
        assertThat(result.toolCalls()).singleElement().satisfies(call -> {
            assertThat(call.name()).isEqualTo("search_companies");
            assertThat(call.error()).isFalse();
            assertThat(call.source().label()).isEqualTo("기업 검색: 삼성");
        });

        assertThat(requests).hasSize(2);
        String first = requests.get(0);
        assertThat((String) JsonPath.read(first, "$.model")).isEqualTo("claude-opus-5-5");
        assertThat((String) JsonPath.read(first, "$.system")).isEqualTo("시스템");
        assertThat((String) JsonPath.read(first, "$.tools[0].name")).isEqualTo("search_companies");
        assertThat((String) JsonPath.read(first, "$.tools[0].input_schema.properties.keyword.type")).isEqualTo("string");
        assertThat((List<String>) JsonPath.read(first, "$.messages[*].role")).containsExactly("user", "assistant", "user");
        assertThat((String) JsonPath.read(first, "$.output_config.effort")).isEqualTo("low");
        assertThat(headers.get(0).values()).anySatisfy(v -> assertThat(v).contains("test-key"));
        assertThat(headers.get(0).get("anthropic-beta")).isNull();

        // 두 번째 요청: 모델 응답(생각 블록 포함)을 그대로 넣고, 도구 결과를 user 메시지로 붙인다
        String second = requests.get(1);
        assertThat((List<String>) JsonPath.read(second, "$.messages[*].role"))
                .containsExactly("user", "assistant", "user", "assistant", "user");
        assertThat((String) JsonPath.read(second, "$.messages[3].content[0].type")).isEqualTo("thinking");
        assertThat((String) JsonPath.read(second, "$.messages[3].content[0].signature")).isEqualTo("sig-1");
        assertThat((String) JsonPath.read(second, "$.messages[3].content[1].id")).isEqualTo("toolu_1");
        assertThat((String) JsonPath.read(second, "$.messages[4].content[0].type")).isEqualTo("tool_result");
        assertThat((String) JsonPath.read(second, "$.messages[4].content[0].tool_use_id")).isEqualTo("toolu_1");
        assertThat((Boolean) JsonPath.read(second, "$.messages[4].content[0].is_error")).isFalse();
    }

    @Test
    void sendsFallbackBetaOnlyWhenEnabled() {
        responses.add(new Object[] {200, endTurn("답")});
        model(true).converse("시스템", TOOLS, HISTORY, (name, input) -> ChatModel.ToolOutput.error("안 불림"));

        assertThat(headers.get(0).get("anthropic-beta")).contains("server-side-fallback-2026-07-01");
        assertThat((String) JsonPath.read(requests.get(0), "$.fallbacks")).isEqualTo("default");
    }

    @Test
    void stopsWhenToolRoundsExceedTheLimit() {
        for (int i = 0; i < 3; i++) {
            responses.add(new Object[] {200, """
                    {"id":"msg","type":"message","role":"assistant","model":"claude-opus-5-5",
                     "content":[{"type":"tool_use","id":"toolu_%d","name":"search_companies","input":{}}],
                     "stop_reason":"tool_use","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}"""
                    .formatted(i)});
        }
        ClaudeChatModel model = new ClaudeChatModel(holder(false), new ChatProperties(30, 2, 10, 1000, 8000));

        assertThatThrownBy(() -> model.converse("시스템", TOOLS, HISTORY,
                (name, input) -> ChatModel.ToolOutput.ok("[]", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_CHAT_FAILED);
        assertThat(requests).hasSize(3);
    }

    @Test
    void refusalAndApiErrorsBecomeChatFailed() {
        responses.add(new Object[] {200, """
                {"id":"msg","type":"message","role":"assistant","model":"claude-opus-5-5","content":[],
                 "stop_reason":"refusal","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":0}}"""});
        assertThatThrownBy(() -> model(false).converse("시스템", TOOLS, HISTORY, (n, i) -> null))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_CHAT_FAILED);

        responses.add(new Object[] {400, """
                {"type":"error","error":{"type":"invalid_request_error","message":"bad"}}"""});
        assertThatThrownBy(() -> model(false).converse("시스템", TOOLS, HISTORY, (n, i) -> null))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_CHAT_FAILED);
    }

    @Test
    void withoutKeyNothingIsSent() {
        AiProperties noKey = new AiProperties("", "claude-opus-5-5", "low", 4000, Duration.ofSeconds(5), base(), false);
        ClaudeChatModel model = new ClaudeChatModel(new ClaudeClientHolder(noKey), new ChatProperties(30, 6, 10, 1000, 8000));

        assertThatThrownBy(() -> model.converse("시스템", TOOLS, HISTORY, (n, i) -> null))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        assertThat(requests).isEmpty();
    }

    private ClaudeChatModel model(boolean fallback) {
        return new ClaudeChatModel(holder(fallback), new ChatProperties(30, 6, 10, 1000, 8000));
    }

    private ClaudeClientHolder holder(boolean fallback) {
        return new ClaudeClientHolder(new AiProperties("test-key", "claude-opus-5-5", "low", 4000,
                Duration.ofSeconds(5), base(), fallback));
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }

    private static String endTurn(String text) {
        return """
                {"id":"msg","type":"message","role":"assistant","model":"claude-opus-5-5",
                 "content":[{"type":"text","text":"%s"}],
                 "stop_reason":"end_turn","stop_sequence":null,"usage":{"input_tokens":1,"output_tokens":1}}"""
                .formatted(text);
    }
}
