package com.riskradar.api.company;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import com.riskradar.common.code.RiskGrade;

/** 점수·주가 추이 (F209). 둘 다 날짜 오름차순, {@code from}~{@code to} 안의 데이터가 있는 날만. */
public record CompanyTrend(LocalDate from, LocalDate to, List<ScorePoint> scores, List<PricePoint> prices) {

    public record ScorePoint(LocalDate date, int score, RiskGrade grade) {
    }

    public record PricePoint(LocalDate date, BigDecimal closePrice) {
    }
}
