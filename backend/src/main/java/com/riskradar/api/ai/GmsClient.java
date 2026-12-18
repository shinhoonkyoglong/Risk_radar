package com.riskradar.api.ai;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * SSAFY GMS(OpenAI 호환) Chat Completions 호출 (AI 요약·챗봇 공용).
 * SDK 없이 JDK HttpClient로 {@code POST {baseUrl}/chat/completions}를 부른다.
 * 키가 없으면 요청을 보내지 않고 {@code AI_NOT_CONFIGURED}를 던진다. 그래서 키 없이도 서버는 정상으로 뜬다.
 */
@Component
public class GmsClient {

    private static final Logger log = LoggerFactory.getLogger(GmsClient.class);

    private final AiProperties properties;
    private final JsonMapper json;
    private final HttpClient http;

    public GmsClient(AiProperties properties, JsonMapper json) {
        this.properties = properties;
        this.json = json;
        this.http = HttpClient.newBuilder().connectTimeout(properties.timeout()).build();
    }

    public AiProperties properties() {
        return properties;
    }

    public JsonMapper json() {
        return json;
    }

    /** 모델·최대 토큰·추론 정도·system 메시지를 채운 요청 본문. 호출하는 쪽이 messages에 대화를 더한다 */
    public ObjectNode newRequest(String system, long maxTokens) {
        ObjectNode body = json.createObjectNode();
        body.put("model", properties.model());
        body.put("max_completion_tokens", maxTokens);
        if (properties.reasoningEffort() != null && !properties.reasoningEffort().isBlank()) {
            body.put("reasoning_effort", properties.reasoningEffort());
        }
        if (properties.temperature() != null) {
            body.put("temperature", properties.temperature());
        }
        ArrayNode messages = body.putArray("messages");
        messages.addObject().put("role", "system").put("content", system);
        return body;
    }

    /**
     * @return 응답 JSON 전체
     * @throws BusinessException 키가 없으면 {@code AI_NOT_CONFIGURED}, 호출 실패·오류 응답이면 {@code failure}
     */
    public JsonNode chatCompletion(ObjectNode body, ErrorCode failure) {
        if (!properties.configured()) {
            throw new BusinessException(ErrorCode.AI_NOT_CONFIGURED);
        }
        HttpRequest request = HttpRequest.newBuilder(URI.create(stripSlash(properties.baseUrl()) + "/chat/completions"))
                .timeout(properties.timeout())
                .header("Content-Type", "application/json")
                .header("Authorization", "Bearer " + properties.apiKey())
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(body), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response;
        try {
            response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (IOException e) {
            log.warn("GMS 호출 실패: {}", e.toString());
            throw new BusinessException(failure);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new BusinessException(failure);
        }
        if (response.statusCode() / 100 != 2) {
            log.warn("GMS 오류 응답: status={}, error={}", response.statusCode(), errorSummary(response.body()));
            throw new BusinessException(failure);
        }
        try {
            return json.readTree(response.body());
        } catch (JacksonException e) {
            log.warn("GMS 응답을 읽지 못함: {}", e.getOriginalMessage());
            throw new BusinessException(failure);
        }
    }

    /** 오류 본문에서 종류·메시지만 (키·요청 내용은 남기지 않는다) */
    public String errorSummary(String body) {
        try {
            JsonNode root = json.readTree(body);
            JsonNode error = root.path("error");
            // GMS는 OpenAI 오류를 {"message": "...", "error": {"error": {...}}}처럼 한 번 더 감싼다
            if (error.path("error").isObject()) {
                error = error.path("error");
            }
            if (!error.isObject() && root.path("message").isString()) {
                return root.path("message").asString();
            }
            if (error.isObject()) {
                return error.path("type").asString("") + " / " + error.path("code").asString("") + " / "
                        + error.path("message").asString("");
            }
        } catch (JacksonException ignored) {
            // 아래에서 앞부분만 남긴다
        }
        return body == null ? "" : body.substring(0, Math.min(body.length(), 200));
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
