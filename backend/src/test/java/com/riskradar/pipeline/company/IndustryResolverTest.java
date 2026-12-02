package com.riskradar.pipeline.company;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.riskradar.common.code.IndustryGroup;
import com.riskradar.pipeline.company.IndustryResolver.Industry;

class IndustryResolverTest {

    private final IndustryResolver resolver = new IndustryResolver(
            List.of(Map.of("code", "264", "name", "통신 및 방송 장비 제조업")),
            List.of(Map.of("ksic_prefix", "26", "industry_group", "SEMICONDUCTOR_ELECTRONICS"),
                    Map.of("ksic_prefix", "64", "industry_group", "ETC"),
                    Map.of("ksic_prefix", "64992", "industry_group", "HOLDING")));

    @Test
    void longestPrefixWins() {
        assertThat(resolver.resolve("64992").group()).isEqualTo(IndustryGroup.HOLDING);
        assertThat(resolver.resolve("649").group()).isEqualTo(IndustryGroup.ETC);
    }

    @Test
    void nameFromKsicTableAndNoWarningWhenBothFound() {
        Industry industry = resolver.resolve("264");
        assertThat(industry).isEqualTo(new Industry("통신 및 방송 장비 제조업", IndustryGroup.SEMICONDUCTOR_ELECTRONICS, null));
    }

    @Test
    void unmappedCodeGoesToEtcWithWarning() {
        Industry industry = resolver.resolve("41221");
        assertThat(industry.group()).isEqualTo(IndustryGroup.ETC);
        assertThat(industry.name()).isNull();
        assertThat(industry.warning()).contains("매핑 없음", "코드표에 없음");
    }

    @Test
    void withoutKsicTableOnlyMappingIsWarned() {
        IndustryResolver noTable = new IndustryResolver(List.of(),
                List.of(Map.of("ksic_prefix", "26", "industry_group", "SEMICONDUCTOR_ELECTRONICS")));
        assertThat(noTable.hasKsicTable()).isFalse();
        assertThat(noTable.resolve("264").warning()).isNull();
        assertThat(noTable.resolve("762").warning()).contains("매핑 없음").doesNotContain("코드표");
    }

    @Test
    void missingCodeIsUnknown() {
        assertThat(resolver.resolve(null)).isEqualTo(new Industry(null, null, null));
        assertThat(resolver.resolve(" ")).isEqualTo(new Industry(null, null, null));
    }

    @Test
    void realSeedMappingCoversTargetCompanies() {
        // 실제 seed 파일: 대상 기업 249곳의 업종코드가 모두 ETC가 아닌 묶음으로 가는지는 기업 마스터 실행 경고로 확인
        IndustryResolver real = new IndustryResolver();
        assertThat(real.resolve("264").group()).isEqualTo(IndustryGroup.SEMICONDUCTOR_ELECTRONICS);
        assertThat(real.resolve("64992").group()).isEqualTo(IndustryGroup.HOLDING);
        assertThat(real.resolve("41221").group()).isEqualTo(IndustryGroup.CONSTRUCTION);
    }
}
