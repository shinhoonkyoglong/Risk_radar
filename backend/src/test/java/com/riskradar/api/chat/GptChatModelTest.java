package com.riskradar.api.chat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.api.ai.AiProperties;
import com.riskradar.api.ai.GmsClient;
import com.riskradar.api.ai.GptSummaryClient;
import com.riskradar.api.ai.AiSummaryClient;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.json.JsonMapper;

/**
 * GPT(GMS) 호출과 함수 호출 루프를 가짜 Chat Completions 서버로 확인한다 (키·비용 없이 요청·응답 형식까지).
 * 실제 모델의 답 품질은 확인하지 못한다.
 */
class GptChatModelTest {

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
        server.createContext("/v1/chat/completions", exchange -> {
            requests.add(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            Map<String, String> h = new HashMap<>();
            exchange.getRequestHeaders().forEach((k, v) -> h.put(k.toLowerCase(Locale.ROOT), String.join(",", v)));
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
    @SuppressWarnings("unchecked")
    void runsToolsAndSendsResultsBackUntilStop() {
        responses.add(new Object[] {200, """
                {"id":"c1","model":"gpt-5-mini-2025-08-07","choices":[{"index":0,"finish_reason":"tool_calls",
                 "message":{"role":"assistant","content":null,"refusal":null,"tool_calls":[
                   {"id":"call_1","type":"function","function":{"name":"search_companies","arguments":"{\\"keyword\\":\\"삼성\\"}"}},
                   {"id":"call_2","type":"function","function":{"name":"search_companies","arguments":"not json"}}]}}],
                 "usage":{"prompt_tokens":100,"completion_tokens":20}}"""});
        responses.add(new Object[] {200, stop("삼성전자는 정상 등급입니다.")});
        List<String> executed = new ArrayList<>();

        ChatModel.Result result = model(6).converse("시스템", TOOLS, HISTORY, true, (name, input) -> {
            executed.add(name + ":" + input.get("keyword"));
            return ChatModel.ToolOutput.ok("{\"companies\":[]}", new ChatAnswer.Source("기업 검색: 삼성", null));
        });

        assertThat(executed).containsExactly("search_companies:삼성");
        assertThat(result.text()).isEqualTo("삼성전자는 정상 등급입니다.");
        assertThat(result.model()).isEqualTo("gpt-5-mini-2025-08-07");
        assertThat(result.inputTokens()).isEqualTo(101);
        assertThat(result.outputTokens()).isEqualTo(21);
        assertThat(result.toolCalls()).hasSize(2);
        assertThat(result.toolCalls().get(0).source().label()).isEqualTo("기업 검색: 삼성");
        assertThat(result.toolCalls().get(1).error()).isTrue();

        assertThat(requests).hasSize(2);
        String first = requests.get(0);
        assertThat((String) JsonPath.read(first, "$.model")).isEqualTo("gpt-5-mini");
        assertThat((String) JsonPath.read(first, "$.reasoning_effort")).isEqualTo("low");
        assertThat((Integer) JsonPath.read(first, "$.max_completion_tokens")).isEqualTo(8000);
        assertThat((List<String>) JsonPath.read(first, "$.messages[*].role"))
                .containsExactly("system", "user", "assistant", "user");
        assertThat((String) JsonPath.read(first, "$.messages[0].content")).isEqualTo("시스템");
        assertThat((String) JsonPath.read(first, "$.tools[0].type")).isEqualTo("function");
        assertThat((String) JsonPath.read(first, "$.tools[0].function.name")).isEqualTo("search_companies");
        assertThat((String) JsonPath.read(first, "$.tools[0].function.parameters.type")).isEqualTo("object");
        assertThat((String) JsonPath.read(first, "$.tools[0].function.parameters.properties.keyword.type"))
                .isEqualTo("string");
        assertThat(headers.get(0).get("authorization")).isEqualTo("Bearer test-key");

        // 두 번째 요청: 모델의 tool_calls 메시지를 그대로 넣고, 호출마다 tool 메시지를 붙인다
        String second = requests.get(1);
        assertThat((List<String>) JsonPath.read(second, "$.messages[*].role"))
                .containsExactly("system", "user", "assistant", "user", "assistant", "tool", "tool");
        assertThat((String) JsonPath.read(second, "$.messages[4].tool_calls[0].id")).isEqualTo("call_1");
        assertThat((String) JsonPath.read(second, "$.messages[5].tool_call_id")).isEqualTo("call_1");
        assertThat((String) JsonPath.read(second, "$.messages[5].content")).isEqualTo("{\"companies\":[]}");
        assertThat((String) JsonPath.read(second, "$.messages[6].tool_call_id")).isEqualTo("call_2");
        assertThat((String) JsonPath.read(second, "$.messages[6].content")).startsWith(GptChatModel.ERROR_PREFIX);
        // 첫 응답만 도구를 강제한다 (조회 없이 짐작으로 답하지 않게)
        assertThat((String) JsonPath.read(first, "$.tool_choice")).isEqualTo("required");
        assertThat((String) JsonPath.read(second, "$.tool_choice")).isEqualTo("auto");
        assertThat(first).doesNotContain("temperature");   // 비우면 보내지 않는다 (gpt-5 계열은 받지 않는다)
    }

    @Test
    void stopsWhenToolRoundsExceedTheLimit() {
        for (int i = 0; i < 3; i++) {
            responses.add(new Object[] {200, """
                    {"model":"gpt-5-mini","choices":[{"finish_reason":"tool_calls","message":{"role":"assistant",
                     "content":null,"tool_calls":[{"id":"call_%d","type":"function",
                     "function":{"name":"search_companies","arguments":"{}"}}]}}],
                     "usage":{"prompt_tokens":1,"completion_tokens":1}}""".formatted(i)});
        }

        assertThatThrownBy(() -> model(2).converse("시스템", TOOLS, HISTORY, false,
                (name, input) -> ChatModel.ToolOutput.ok("[]", null)))
                .isInstanceOf(BusinessException.class)
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_CHAT_FAILED);
        assertThat(requests).hasSize(3);
    }

    @Test
    void refusalTruncationAndApiErrorsBecomeChatFailed() {
        responses.add(new Object[] {200, """
                {"model":"gpt-5-mini","choices":[{"finish_reason":"stop",
                 "message":{"role":"assistant","content":null,"refusal":"도울 수 없습니다"}}],"usage":{}}"""});
        responses.add(new Object[] {200, """
                {"model":"gpt-5-mini","choices":[{"finish_reason":"length",
                 "message":{"role":"assistant","content":""}}],"usage":{}}"""});
        responses.add(new Object[] {401, """
                {"error":{"type":"invalid_request_error","code":"invalid_api_key","message":"bad key"}}"""});
        for (int i = 0; i < 3; i++) {
            assertThatThrownBy(() -> model(6).converse("시스템", TOOLS, HISTORY, true, (n, in) -> null))
                    .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_CHAT_FAILED);
        }
    }

    @Test
    void withoutKeyNothingIsSent() {
        GmsClient noKey = new GmsClient(new AiProperties("", "gpt-5-mini", "low", 4000, Duration.ofSeconds(5), base(), null),
                JsonMapper.builder().build());
        GptChatModel model = new GptChatModel(noKey, new ChatProperties(30, 6, 10, 1000, 8000));

        assertThatThrownBy(() -> model.converse("시스템", TOOLS, HISTORY, true, (n, i) -> null))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        assertThatThrownBy(() -> new GptSummaryClient(noKey).complete("시스템", "요약"))
                .extracting(e -> ((BusinessException) e).errorCode()).isEqualTo(ErrorCode.AI_NOT_CONFIGURED);
        assertThat(requests).isEmpty();
    }

    @Test
    void summaryClientSendsOneUserMessageAndOmitsBlankReasoningEffort() {
        responses.add(new Object[] {200, stop("- 요약")});
        GmsClient gms = new GmsClient(new AiProperties("test-key", "gpt-4.1-mini", "", 4000,
                Duration.ofSeconds(5), base() + "/", 0.0), JsonMapper.builder().build());

        AiSummaryClient.Completion completion = new GptSummaryClient(gms).complete("시스템", "입력");

        assertThat(completion.text()).isEqualTo("- 요약");
        assertThat(completion.inputTokens()).isEqualTo(1);
        String request = requests.get(0);
        assertThat((String) JsonPath.read(request, "$.model")).isEqualTo("gpt-4.1-mini");
        assertThat((Integer) JsonPath.read(request, "$.max_completion_tokens")).isEqualTo(4000);
        assertThat(request).doesNotContain("reasoning_effort").doesNotContain("\"tools\"");
        assertThat((Double) JsonPath.read(request, "$.temperature")).isEqualTo(0.0);
        assertThat((String) JsonPath.read(request, "$.messages[1].content")).isEqualTo("입력");
    }

    @Test
    void blankModelFallsBackToDefault() {
        assertThat(new AiProperties("k", " ", "low", 1, Duration.ofSeconds(1), base(), null).model()).isEqualTo("gpt-4.1-mini");
    }

    /** 모델 지원 종료 때 로그에 "error= /  / "만 남아 원인을 몰랐다 (GMS가 오류를 한 번 더 감싼다) */
    @Test
    void gmsWrappedErrorsAreLoggedWithTheirMessage() {
        GmsClient gms = new GmsClient(new AiProperties("k", "m", "", 1, Duration.ofSeconds(1), base(), null), JsonMapper.builder().build());
        assertThat(gms.errorSummary("""
                {"message":"[OpenAI 에러] Request failed with status code 404","statusCode":404,
                 "error":{"error":{"message":"The model `gpt-5-mini` has been deprecated","type":"invalid_request_error","code":"model_not_found"}}}"""))
                .isEqualTo("invalid_request_error / model_not_found / The model `gpt-5-mini` has been deprecated");
        assertThat(gms.errorSummary("""
                {"message":"[GMS 에러] Model x is not available in Model","statusCode":400}"""))
                .isEqualTo("[GMS 에러] Model x is not available in Model");
        assertThat(gms.errorSummary("""
                {"error":{"type":"t","code":"c","message":"m"}}""")).isEqualTo("t / c / m");
    }

    private GptChatModel model(int maxToolRounds) {
        GmsClient gms = new GmsClient(new AiProperties("test-key", "gpt-5-mini", "low", 4000,
                Duration.ofSeconds(5), base(), null), JsonMapper.builder().build());
        return new GptChatModel(gms, new ChatProperties(30, maxToolRounds, 10, 1000, 8000));
    }

    private String base() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/v1";
    }

    private static String stop(String text) {
        return """
                {"model":"gpt-5-mini-2025-08-07","choices":[{"index":0,"finish_reason":"stop",
                 "message":{"role":"assistant","content":"%s","refusal":null}}],
                 "usage":{"prompt_tokens":1,"completion_tokens":1}}""".formatted(text);
    }
}
