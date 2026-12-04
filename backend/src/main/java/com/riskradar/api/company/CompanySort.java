package com.riskradar.api.company;

/**
 * 기업 목록 정렬 (F101). 점수·등급이 아직 없는 기업(점수 계산 전)은 항상 뒤로 간다.
 */
public enum CompanySort {
    /** 리스크 점수 높은 순 */
    SCORE("(l.total_score IS NULL), l.total_score DESC, c.corp_name, c.corp_code"),
    /** 등급 변동일 최근 순 */
    GRADE_CHANGE("(l.last_grade_change_date IS NULL), l.last_grade_change_date DESC, l.total_score DESC, "
            + "c.corp_name, c.corp_code"),
    /** 기업명 가나다 순 */
    NAME("c.corp_name, c.corp_code");

    private final String orderBy;

    CompanySort(String orderBy) {
        this.orderBy = orderBy;
    }

    String orderBy() {
        return orderBy;
    }
}
