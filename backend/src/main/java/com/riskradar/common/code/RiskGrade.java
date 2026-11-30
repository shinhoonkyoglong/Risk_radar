package com.riskradar.common.code;

/**
 * 리스크 등급 (합의서 3장).
 * <p><b>선언 순서를 바꾸지 않는다.</b> 등급 하락 판단이 이 순서({@code NORMAL < WATCH < CAUTION < DANGER})를 쓴다 (합의서 8장).
 */
public enum RiskGrade {
    NORMAL(0, "정상"),
    WATCH(20, "관심"),
    CAUTION(40, "주의"),
    DANGER(60, "위험");

    private final int minScore;
    private final String label;

    RiskGrade(int minScore, String label) {
        this.minScore = minScore;
        this.label = label;
    }

    public int minScore() {
        return minScore;
    }

    public String label() {
        return label;
    }

    /** 총점 → 등급. 0~19 정상, 20~39 관심, 40~59 주의, 60 이상 위험. 음수는 정상으로 본다. */
    public static RiskGrade fromScore(int totalScore) {
        RiskGrade result = NORMAL;
        for (RiskGrade grade : values()) {
            if (totalScore >= grade.minScore) {
                result = grade;
            }
        }
        return result;
    }

    /** 이 등급이 {@code other}보다 더 위험한지. 등급 하락 알림 판단에 쓴다. */
    public boolean isWorseThan(RiskGrade other) {
        return other != null && this.compareTo(other) > 0;
    }
}
