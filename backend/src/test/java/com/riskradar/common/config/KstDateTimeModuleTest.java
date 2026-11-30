package com.riskradar.common.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

class KstDateTimeModuleTest {

    private final JsonMapper mapper = JsonMapper.builder().addModule(new KstDateTimeModule()).build();

    record Sample(LocalDateTime at) {
    }

    @Test
    void serializesLocalDateTimeWithKstOffset() {
        String json = mapper.writeValueAsString(new Sample(LocalDateTime.of(2026, 12, 8, 14, 0, 12, 345_000_000)));

        assertThat(json).isEqualTo("{\"at\":\"2026-12-08T14:00:12+09:00\"}");
    }

    @Test
    void deserializesOffsetToKst() {
        Sample utc = mapper.readValue("{\"at\":\"2026-12-08T05:00:12Z\"}", Sample.class);
        Sample kst = mapper.readValue("{\"at\":\"2026-12-08T14:00:12+09:00\"}", Sample.class);

        assertThat(utc.at()).isEqualTo(LocalDateTime.of(2026, 12, 8, 14, 0, 12));
        assertThat(kst.at()).isEqualTo(LocalDateTime.of(2026, 12, 8, 14, 0, 12));
    }

    @Test
    void deserializesValueWithoutOffsetAsKst() {
        Sample sample = mapper.readValue("{\"at\":\"2026-12-08T14:00:12\"}", Sample.class);

        assertThat(sample.at()).isEqualTo(LocalDateTime.of(2026, 12, 8, 14, 0, 12));
    }

    @Test
    void rejectsNonIsoValue() {
        assertThatThrownBy(() -> mapper.readValue("{\"at\":\"12/08/2026\"}", Sample.class))
                .hasMessageContaining("ISO-8601");
    }
}
