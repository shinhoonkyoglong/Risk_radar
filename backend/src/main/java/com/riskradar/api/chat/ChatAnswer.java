package com.riskradar.api.chat;

import java.util.List;

/**
 * 챗봇 답변.
 *
 * @param sources 답을 만들려고 조회한 데이터 (같은 항목은 한 번만). 화면이 기업 상세 링크로 보여 준다
 * @param model   실제로 응답한 모델
 */
public record ChatAnswer(String answer, List<Source> sources, String model) {

    /** @param corpCode 기업 한 곳에 대한 조회면 고유번호, 아니면 null */
    public record Source(String label, String corpCode) {
    }
}
