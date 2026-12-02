package com.riskradar.classifier;

import java.util.List;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.riskradar.common.code.EventType;
import com.riskradar.common.code.Severity;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 켜진 분류 규칙을 읽는다. 분류를 시작할 때마다 새로 읽어 관리자가 고친 규칙이 다음 실행에 반영된다. */
@Component
class ClassificationRuleReader {

    private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {
    };

    private final JdbcTemplate jdbc;
    private final JsonMapper json;

    ClassificationRuleReader(JdbcTemplate jdbc, JsonMapper json) {
        this.jdbc = jdbc;
        this.json = json;
    }

    List<ClassificationRule> enabledRules() {
        return jdbc.query("""
                SELECT id, name, include_keywords, exclude_keywords, filer_condition, event_type, severity, priority
                FROM classification_rule
                WHERE enabled
                """, (rs, i) -> new ClassificationRule(
                rs.getLong("id"),
                rs.getString("name"),
                keywords(rs.getString("include_keywords")),
                keywords(rs.getString("exclude_keywords")),
                FilerCondition.valueOf(rs.getString("filer_condition")),
                EventType.valueOf(rs.getString("event_type")),
                Severity.valueOf(rs.getString("severity")),
                rs.getInt("priority")));
    }

    private List<String> keywords(String value) {
        return value == null || value.isBlank() ? List.of() : json.readValue(value, STRING_LIST);
    }
}
