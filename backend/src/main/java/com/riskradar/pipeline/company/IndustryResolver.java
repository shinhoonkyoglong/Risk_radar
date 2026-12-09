package com.riskradar.pipeline.company;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.riskradar.common.code.IndustryGroup;

/**
 * 업종코드 → 업종명·업종 묶음 (합의서 7-1).
 * <ul>
 *   <li>업종명: {@code seed/ksic_codes.csv} (code, name). 코드표에 없으면 NULL + 경고</li>
 *   <li>묶음: {@code seed/industry_group_mapping.csv} (ksic_prefix, industry_group). 가장 길게 일치하는 접두어.
 *       매핑이 없으면 ETC + 경고</li>
 *   <li>업종코드가 없으면 둘 다 NULL ("모름")</li>
 * </ul>
 * 지주회사(64992)도 매핑 파일의 {@code 64992 → HOLDING} 행으로 처리한다.
 */
@Component
public class IndustryResolver {

    static final String KSIC_PATH = "seed/ksic_codes.csv";
    static final String MAPPING_PATH = "seed/industry_group_mapping.csv";

    private final Map<String, String> names;
    private final List<Map.Entry<String, IndustryGroup>> prefixes;

    public IndustryResolver() {
        this(SimpleCsv.read(KSIC_PATH), SimpleCsv.read(MAPPING_PATH));
    }

    IndustryResolver(List<Map<String, String>> ksicRows, List<Map<String, String>> mappingRows) {
        this.names = new HashMap<>();
        ksicRows.forEach(row -> names.put(row.get("code"), row.get("name")));
        this.prefixes = mappingRows.stream()
                .map(row -> Map.entry(row.get("ksic_prefix"), IndustryGroup.valueOf(row.get("industry_group"))))
                .sorted(Comparator.comparingInt((Map.Entry<String, IndustryGroup> e) -> e.getKey().length()).reversed())
                .toList();
    }

    public Industry resolve(String industryCode) {
        if (industryCode == null || industryCode.isBlank()) {
            return new Industry(null, null, null);
        }
        String name = names.get(industryCode);
        IndustryGroup group = prefixes.stream()
                .filter(e -> industryCode.startsWith(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse(null);
        String warning = null;
        if (group == null) {
            warning = "업종 묶음 매핑 없음 " + industryCode + " → ETC";
            group = IndustryGroup.ETC;
        }
        if (name == null && hasKsicTable()) {
            warning = (warning == null ? "" : warning + ", ") + "KSIC 코드표에 없음 " + industryCode;
        }
        return new Industry(name, group, warning);
    }

    /** 코드표 파일이 아예 없으면 기업마다 경고하지 않고, 기업 마스터가 한 번만 알린다 */
    public boolean hasKsicTable() {
        return !names.isEmpty();
    }

    /** @param warning 매핑·코드표에 없을 때 batch_job_log에 남길 내용. 없으면 null */
    public record Industry(String name, IndustryGroup group, String warning) {
    }
}
