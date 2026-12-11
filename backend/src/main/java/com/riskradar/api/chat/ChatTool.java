package com.riskradar.api.chat;

import java.util.List;
import java.util.Map;

/**
 * 모델에 알려 주는 도구 정의. SDK 타입을 쓰지 않아 {@link ChatTools}를 SDK 없이 테스트할 수 있다.
 *
 * @param properties 입력 JSON Schema의 properties (이름 → 스키마)
 * @param required   필수 입력 이름
 */
public record ChatTool(String name, String description, Map<String, Object> properties, List<String> required) {
}
