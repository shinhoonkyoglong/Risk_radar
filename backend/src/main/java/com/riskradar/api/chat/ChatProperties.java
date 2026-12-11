package com.riskradar.api.chat;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * AI 챗봇 설정 ({@code riskradar.chat.*}, docs/service-design.md 5-7). 키·모델·effort는 {@code riskradar.ai.*}를 같이 쓴다.
 *
 * @param dailyLimit       회원 한 명이 하루에 할 수 있는 질문 수 (비용 제한)
 * @param maxToolRounds    질문 하나에서 Claude가 도구를 부를 수 있는 최대 횟수(라운드). 넘으면 실패
 * @param maxHistory       Claude에 보내는 최근 대화 메시지 수 (질문 포함)
 * @param maxMessageLength 메시지 한 개의 최대 글자 수
 * @param maxTokens        Claude 응답 한 번의 최대 토큰 (생각 + 본문)
 */
@ConfigurationProperties(prefix = "riskradar.chat")
public record ChatProperties(
        @DefaultValue("30") int dailyLimit,
        @DefaultValue("6") int maxToolRounds,
        @DefaultValue("10") int maxHistory,
        @DefaultValue("1000") int maxMessageLength,
        @DefaultValue("8000") long maxTokens) {
}
