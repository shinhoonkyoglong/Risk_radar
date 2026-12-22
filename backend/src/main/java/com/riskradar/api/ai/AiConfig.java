package com.riskradar.api.ai;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import com.riskradar.api.chat.ChatProperties;

@Configuration
@EnableConfigurationProperties({AiProperties.class, ChatProperties.class})
public class AiConfig {
}
