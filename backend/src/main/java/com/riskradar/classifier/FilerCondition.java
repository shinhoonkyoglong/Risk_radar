package com.riskradar.classifier;

/** 규칙을 적용할 공시 제출인 (합의서 4-2). classifier 패키지 안에서만 쓴다. */
public enum FilerCondition {
    /** 회사·거래소 공시 모두 */
    ANY,
    /** 거래소 공시만 ({@code is_exchange = TRUE}) */
    EXCHANGE,
    /** 회사 제출 공시만 */
    COMPANY;

    boolean accepts(boolean exchange) {
        return switch (this) {
            case ANY -> true;
            case EXCHANGE -> exchange;
            case COMPANY -> !exchange;
        };
    }
}
