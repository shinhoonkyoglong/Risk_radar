package com.riskradar.common.code;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * {@code seed/industry_group_mapping.csv} (합의서 7-1) 형식 검사.
 * 실제 적용(가장 긴 접두어 일치)은 기업 마스터 수집 Job이 하고, 여기서는 파일이 그 규칙대로 쓸 수 있는지만 본다.
 */
class IndustryGroupMappingCsvTest {

    private static final String PATH = "/seed/industry_group_mapping.csv";

    private static List<String> lines;
    private static Map<String, IndustryGroup> mapping;

    @BeforeAll
    static void load() throws IOException {
        try (InputStream in = IndustryGroupMappingCsvTest.class.getResourceAsStream(PATH)) {
            assertThat(in).as(PATH).isNotNull();
            byte[] bytes = in.readAllBytes();
            String text = new String(bytes, StandardCharsets.UTF_8);
            assertThat(text).as("BOM 없음").doesNotStartWith("﻿");
            lines = text.lines().toList();
        }
        mapping = new LinkedHashMap<>();
        for (String line : lines.subList(1, lines.size())) {
            String[] cols = line.split(",", -1);
            assertThat(cols).as(line).hasSize(2);
            assertThat(mapping.put(cols[0], IndustryGroup.valueOf(cols[1]))).as("중복 접두어 " + cols[0]).isNull();
        }
    }

    @Test
    void headerAndPrefixFormat() {
        assertThat(lines.getFirst()).isEqualTo("ksic_prefix,industry_group");
        assertThat(mapping.keySet()).allSatisfy(prefix -> assertThat(prefix).matches("\\d{2,5}"));
    }

    @Test
    void everyGroupExceptEtcHasPrefix() {
        // ETC는 "매핑 없음"이라 파일에 쓰지 않는다
        Set<IndustryGroup> expected = EnumSet.allOf(IndustryGroup.class);
        expected.remove(IndustryGroup.ETC);
        assertThat(EnumSet.copyOf(mapping.values())).isEqualTo(expected);
    }

    @ParameterizedTest(name = "{0} → {1}")
    @CsvSource({
            "2612, SEMICONDUCTOR_ELECTRONICS",
            "27199, BIO_PHARMA",                  // 271 의료용 기기가 27 기계보다 우선
            "272, MACHINERY",
            "28202, SEMICONDUCTOR_ELECTRONICS",   // 282 전지
            "28302, MACHINERY",
            "5811, MEDIA_ENTERTAINMENT",
            "58222, IT_SOFTWARE",
            "701, BIO_PHARMA",                    // DART가 3자리로만 주는 연구개발업
            "70121, SEMICONDUCTOR_ELECTRONICS",
            "64992, HOLDING",
            "715, HOLDING"})
    void longestPrefixWins(String indutyCode, IndustryGroup expected) {
        assertThat(lookup(indutyCode)).contains(expected);
    }

    @Test
    void financeAndUnmappedCodesHaveNoGroup() {
        // 금융업(64~66, 64992 제외)은 대상에서 빠지고, 739는 범위가 넓어 매핑하지 않는다 → 수집 Job이 ETC로 채움
        assertThat(Arrays.asList("64191", "65110", "739")).allSatisfy(code -> assertThat(lookup(code)).isEmpty());
    }

    private static Optional<IndustryGroup> lookup(String indutyCode) {
        for (int n = indutyCode.length(); n > 0; n--) {
            IndustryGroup group = mapping.get(indutyCode.substring(0, n));
            if (group != null) {
                return Optional.of(group);
            }
        }
        return Optional.empty();
    }
}
