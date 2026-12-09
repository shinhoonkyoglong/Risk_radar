package com.riskradar.pipeline.company;

import java.util.List;

import org.springframework.stereotype.Component;

import com.riskradar.common.code.ListingStatus;
import com.riskradar.pipeline.PipelineException;

/** 수집 대상 기업 목록 ({@code seed/target_companies.csv}, 합의서 7장) */
@Component
public class TargetCompanies {

    static final String PATH = "seed/target_companies.csv";

    public List<TargetCompany> load() {
        if (!SimpleCsv.exists(PATH)) {
            throw new PipelineException("대상 기업 목록이 없습니다: " + PATH);
        }
        return SimpleCsv.read(PATH).stream()
                .map(row -> new TargetCompany(
                        row.get("corp_code"),
                        row.get("stock_code"),
                        row.get("corp_name"),
                        ListingStatus.valueOf(row.get("listing_status")),
                        row.get("note")))
                .toList();
    }

    public record TargetCompany(String corpCode, String stockCode, String corpName, ListingStatus listingStatus,
            String note) {
    }
}
