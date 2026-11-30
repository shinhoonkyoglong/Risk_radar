package com.riskradar.common.config;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

import tools.jackson.core.JsonGenerator;
import tools.jackson.core.JsonParser;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.SerializationContext;
import tools.jackson.databind.ValueDeserializer;
import tools.jackson.databind.ValueSerializer;
import tools.jackson.databind.module.SimpleModule;

/**
 * JSON 일시 형식 (합의서 11장): 코드·DB는 {@code LocalDateTime}(KST), JSON은 오프셋을 붙인다.
 * <pre>LocalDateTime 2026-12-08T14:00:12 → "2026-12-08T14:00:12+09:00"</pre>
 * 브라우저 {@code new Date()}가 사용자 PC 시간대와 상관없이 같은 시각으로 해석하게 하려는 것이다.
 * <p>요청 본문은 오프셋이 있으면 KST로 바꾸고, 없으면 KST로 보고 그대로 받는다.
 * <p>Spring Boot가 {@code JacksonModule} 빈을 자동으로 등록한다.
 */
@Component
public class KstDateTimeModule extends SimpleModule {

    public static final ZoneId KST = ZoneId.of("Asia/Seoul");

    public KstDateTimeModule() {
        super("kst-date-time");
        addSerializer(LocalDateTime.class, new KstLocalDateTimeSerializer());
        addDeserializer(LocalDateTime.class, new KstLocalDateTimeDeserializer());
    }

    static class KstLocalDateTimeSerializer extends ValueSerializer<LocalDateTime> {

        @Override
        public void serialize(LocalDateTime value, JsonGenerator gen, SerializationContext ctxt) {
            OffsetDateTime withOffset = value.truncatedTo(ChronoUnit.SECONDS).atZone(KST).toOffsetDateTime();
            gen.writeString(withOffset.format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        }
    }

    static class KstLocalDateTimeDeserializer extends ValueDeserializer<LocalDateTime> {

        @Override
        public LocalDateTime deserialize(JsonParser p, DeserializationContext ctxt) {
            String text = p.getValueAsString();
            if (text == null || text.isBlank()) {
                return null;
            }
            String trimmed = text.strip();
            try {
                return OffsetDateTime.parse(trimmed).atZoneSameInstant(KST).toLocalDateTime();
            } catch (DateTimeParseException withoutOffset) {
                try {
                    return LocalDateTime.parse(trimmed);
                } catch (DateTimeParseException e) {
                    return (LocalDateTime) ctxt.handleWeirdStringValue(LocalDateTime.class, trimmed,
                            "ISO-8601 일시가 아닙니다 (예: 2026-12-08T14:00:12+09:00)");
                }
            }
        }
    }
}
