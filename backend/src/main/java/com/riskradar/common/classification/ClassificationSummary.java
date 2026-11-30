package com.riskradar.common.classification;

/**
 * 분류 결과 건수.
 *
 * @param total       처리 대상 공시 수
 * @param classified  이벤트로 저장된 수 ({@code ACTIVE})
 * @param needsReview 원 공시를 못 찾아 {@code NEEDS_REVIEW}로 저장된 수
 * @param skipped     규칙에 안 걸린 공시 수
 */
public record ClassificationSummary(int total, int classified, int needsReview, int skipped) {

    public static ClassificationSummary empty() {
        return new ClassificationSummary(0, 0, 0, 0);
    }
}
