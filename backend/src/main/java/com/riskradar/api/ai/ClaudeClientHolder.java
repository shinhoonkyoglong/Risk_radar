package com.riskradar.api.ai;

import org.springframework.stereotype.Component;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.exception.ErrorCode;

/**
 * Claude API 클라이언트를 처음 쓸 때 한 번 만든다 (AI 요약·챗봇 공용).
 * 키가 없으면 만들지 않고 {@code AI_NOT_CONFIGURED}를 던진다. 그래서 키 없이도 서버는 정상으로 뜬다.
 */
@Component
public class ClaudeClientHolder {

    private final AiProperties properties;
    private volatile AnthropicClient client;

    public ClaudeClientHolder(AiProperties properties) {
        this.properties = properties;
    }

    public AiProperties properties() {
        return properties;
    }

    public AnthropicClient client() {
        if (!properties.configured()) {
            throw new BusinessException(ErrorCode.AI_NOT_CONFIGURED);
        }
        AnthropicClient current = client;
        if (current == null) {
            synchronized (this) {
                if (client == null) {
                    AnthropicOkHttpClient.Builder builder = AnthropicOkHttpClient.builder()
                            .apiKey(properties.apiKey())
                            .timeout(properties.timeout());
                    if (properties.baseUrl() != null && !properties.baseUrl().isBlank()) {
                        builder.baseUrl(properties.baseUrl());
                    }
                    client = builder.build();
                }
                current = client;
            }
        }
        return current;
    }
}
