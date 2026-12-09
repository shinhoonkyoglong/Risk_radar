package com.riskradar.common.code;

import java.util.Map;
import java.util.Optional;

/** 감사의견 표준 코드와 원본 값 매핑 (합의서 3장, 근거 D). */
public enum AuditOpinion {
    /** 적정 */
    CLEAN,
    /** 한정 */
    QUALIFIED,
    /** 부적정 */
    ADVERSE,
    /** 의견거절 */
    DISCLAIMER;

    private static final Map<String, AuditOpinion> RAW_MAPPING = Map.of(
            "적정", CLEAN,
            "적정의견", CLEAN,
            "한정", QUALIFIED,
            "한정의견", QUALIFIED,
            "부적정", ADVERSE,
            "부적정의견", ADVERSE,
            "의견거절", DISCLAIMER);

    /**
     * 감사의견 API 원본 값을 표준 코드로 바꾼다. 공백·줄바꿈은 지우고 비교한다.
     * <p>무시할 값({@link #isIgnorableRaw})이나 표에 없는 값이면 empty. 표에 없는 값은 호출하는 쪽에서 경고를 남긴다.
     */
    public static Optional<AuditOpinion> fromRaw(String raw) {
        if (isIgnorableRaw(raw)) {
            return Optional.empty();
        }
        return Optional.ofNullable(RAW_MAPPING.get(raw.replaceAll("\\s", "")));
    }

    /** {@code None}·빈 값처럼 행 자체를 무시해야 하는 원본 값인지. */
    public static boolean isIgnorableRaw(String raw) {
        if (raw == null) {
            return true;
        }
        String trimmed = raw.strip();
        return trimmed.isEmpty() || trimmed.equalsIgnoreCase("None");
    }
}
