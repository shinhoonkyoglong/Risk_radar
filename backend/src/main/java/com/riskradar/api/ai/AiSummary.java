package com.riskradar.api.ai;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * AI 리스크 요약 (F217, docs/service-design.md 5-6).
 *
 * @param baseDate 요약에 쓴 점수 기준일
 * @param lines    요약 문장 (3~5줄)
 * @param evidence 요약에 넣은 이벤트·감사의견 공시 (화면이 DART 원문 링크로 보여 준다)
 * @param model    응답한 모델
 */
public record AiSummary(String corpCode, LocalDate baseDate, List<String> lines, List<Evidence> evidence,
        String model, LocalDateTime createdAt) {

    public record Evidence(String rceptNo, String title, LocalDate disclosedDate) {
    }
}
