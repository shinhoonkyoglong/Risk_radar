package com.riskradar.common.code;

public enum CapitalImpairment {
    /** 없음 */
    NONE,
    /** 부분 자본잠식: 자본총계 < 자본금 */
    PARTIAL,
    /** 완전 자본잠식: 자본총계 ≤ 0 */
    FULL
}
