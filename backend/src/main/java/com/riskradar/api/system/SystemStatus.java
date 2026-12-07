package com.riskradar.api.system;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.TreeMap;

import com.riskradar.pipeline.freshness.DataFreshness;

/**
 * 데이터 신선도 (합의서 10장 {@code GET /api/system/status}). 판단은 파이프라인의 {@link DataFreshness}를 그대로 쓰고
 * 모양만 합의서 JSON에 맞춘다.
 *
 * @param scoreBaseDate 가장 최근 점수 기준일 (없으면 null)
 * @param lastSuccessAt Job 이름 → 마지막 성공 시각 (수집한 시각). 성공한 적 없는 Job은 없다
 * @param message       화면 상단 안내 문구 (문제 없으면 null)
 */
public record SystemStatus(LocalDate scoreBaseDate, DataBaseDate dataBaseDate, Map<String, LocalDateTime> lastSuccessAt,
        boolean delayed, String message) {

    /**
     * @param price     가장 최근 주가 거래일
     * @param financial 가장 최근 공시된 분기 (예: "2026Q3")
     */
    public record DataBaseDate(LocalDate price, String financial) {
    }

    static SystemStatus from(DataFreshness f) {
        // 보류(held)는 지연이 아니어도 안내가 필요하므로 delayed에 합친다. 문구는 message가 구분한다
        return new SystemStatus(f.scoreBaseDate(), new DataBaseDate(f.priceBaseDate(), f.financialBase()),
                new TreeMap<>(f.lastSuccessAt()), f.delayed() || f.held(), f.message());
    }
}
