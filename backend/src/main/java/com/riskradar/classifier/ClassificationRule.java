package com.riskradar.classifier;

import java.util.List;

import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;

/**
 * 분류 규칙 한 줄 ({@code classification_rule}, 합의서 4-2). 키워드는 {@link TitleText#compact}로 정리된 상태로 담는다.
 *
 * @param include 모두 포함해야 일치 (AND)
 * @param exclude 하나라도 포함되면 불일치 (OR)
 */
record ClassificationRule(long id, String name, List<String> include, List<String> exclude, FilerCondition filer,
        EventType eventType, Severity severity, int priority) {

    ClassificationRule {
        include = include.stream().map(TitleText::compact).filter(k -> !k.isEmpty()).toList();
        exclude = exclude == null ? List.of() : exclude.stream().map(TitleText::compact).filter(k -> !k.isEmpty()).toList();
        if (include.isEmpty()) {
            throw new IllegalArgumentException("포함 키워드가 없는 규칙: " + id);
        }
    }

    /** @param compactTitle {@link TitleText#compact}·접두어를 뗀 제목 */
    boolean matches(String compactTitle, boolean exchange) {
        return filer.accepts(exchange)
                && include.stream().allMatch(compactTitle::contains)
                && exclude.stream().noneMatch(compactTitle::contains);
    }
}
