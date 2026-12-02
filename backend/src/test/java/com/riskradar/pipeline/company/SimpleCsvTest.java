package com.riskradar.pipeline.company;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.riskradar.common.code.ListingStatus;
import com.riskradar.pipeline.company.TargetCompanies.TargetCompany;

class SimpleCsvTest {

    @Test
    void handlesBomQuotesCommasAndCrlf() {
        List<Map<String, String>> rows = SimpleCsv.parse(
                "﻿corp_code,note\r\n00126380,\"쉼표, 포함 \"\"따옴표\"\"\"\r\n00000001,\r\n");

        assertThat(rows).hasSize(2);
        assertThat(rows.get(0)).containsEntry("corp_code", "00126380").containsEntry("note", "쉼표, 포함 \"따옴표\"");
        assertThat(rows.get(1)).containsEntry("note", "");
    }

    @Test
    void keepsLeadingZerosAsText() {
        assertThat(SimpleCsv.parse("stock_code\n009140\n").get(0)).containsEntry("stock_code", "009140");
    }

    @Test
    void realTargetCompaniesFileLoads() {
        List<TargetCompany> targets = new TargetCompanies().load();

        assertThat(targets).hasSize(250);
        assertThat(targets).allSatisfy(t -> {
            assertThat(t.corpCode()).hasSize(8);
            assertThat(t.stockCode()).hasSize(6);
        });
        assertThat(targets).extracting(TargetCompany::listingStatus).contains(ListingStatus.DELISTED);
        assertThat(targets).extracting(TargetCompany::corpCode).doesNotHaveDuplicates();
    }
}
