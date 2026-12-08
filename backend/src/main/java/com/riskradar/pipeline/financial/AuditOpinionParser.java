package com.riskradar.pipeline.financial;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.riskradar.common.code.AuditOpinion;
import com.riskradar.pipeline.client.DartClient.AuditRow;

/**
 * 감사의견 API 응답 → 사업연도 하나의 감사의견 (합의서 3장 감사의견 매핑, 근거 D).
 * <ul>
 *   <li>요청한 사업연도의 "(당기)" 행만 쓴다 (기간 이름에 줄바꿈이 섞여 와서 공백을 지우고 비교: "제67기\n(당기)")</li>
 *   <li>당기 행이 여러 개(별도·연결)면 <b>가장 나쁜 의견</b>을 쓴다</li>
 *   <li>원본이 "적정의견" 같은 짧은 값이 아니라 감사보고서 문장 전체로 오는 경우가 있다 (정정 사업보고서, 실제 확인).
 *       문장이면 핵심 표현으로 판단하고, 그래도 모르면 저장하지 않고 경고로 남긴다</li>
 *   <li>"적정(별도,연결)", "적정(주1)", "별도 : 적정 연결 : 적정"처럼 짧은 값에 표시가 붙어 오기도 한다 (실제 확인).
 *       짧은 값은 의견 단어(의견거절·부적정·한정·적정)를 찾아 가장 나쁜 것으로 본다. "거절"만 오는 경우도 의견거절 (실제 확인)</li>
 *   <li>"예외사항 없음(검토)" 같은 짧은 검토의견은 감사의견이 아니므로 경고 없이 건너뛴다 (실제 확인)</li>
 *   <li>문장 중 "적정하게 표시"도 적정으로 본다 ("한국채택국제회계기준에 따라 중요성의 관점에서 적정하게 표시", 실제 확인)</li>
 * </ul>
 */
public final class AuditOpinionParser {

    private static final int RAW_MAX = 50;

    private AuditOpinionParser() {
    }

    public static Result parse(List<AuditRow> rows) {
        Parsed worst = null;
        List<String> unknown = new ArrayList<>();
        for (AuditRow row : rows) {
            if (row.period() == null || !row.period().replaceAll("\\s", "").contains("(당기)")
                    || AuditOpinion.isIgnorableRaw(row.opinion()) || isReviewOpinion(row.opinion())) {
                continue;
            }
            Optional<AuditOpinion> opinion = AuditOpinion.fromRaw(row.opinion())
                    .or(() -> fromShortText(row.opinion()))
                    .or(() -> fromSentence(row.opinion()));
            if (opinion.isEmpty()) {
                unknown.add(cut(row.opinion()));
                continue;
            }
            if (worst == null || opinion.get().ordinal() > worst.opinion().ordinal()) {
                worst = new Parsed(row.rceptNo(), opinion.get(), cut(row.opinion()));
            }
        }
        return new Result(Optional.ofNullable(worst), unknown);
    }

    /** 짧은 값에서 의견 단어를 찾는다. 나쁜 의견부터 본다 ("부적정"에도 "적정"이 들어 있으므로) */
    static Optional<AuditOpinion> fromShortText(String raw) {
        String s = raw.replaceAll("\\s", "");
        if (s.length() >= 20 || s.contains("검토")) {
            return Optional.empty();
        }
        if (s.contains("거절")) {   // "의견거절", 실제로 "거절"만 오기도 한다
            return Optional.of(AuditOpinion.DISCLAIMER);
        }
        if (s.contains("부적정")) {
            return Optional.of(AuditOpinion.ADVERSE);
        }
        if (s.contains("한정")) {
            return Optional.of(AuditOpinion.QUALIFIED);
        }
        if (s.contains("적정")) {
            return Optional.of(AuditOpinion.CLEAN);
        }
        return Optional.empty();
    }

    /** 감사보고서 문장에서 의견을 읽는다. 확실한 표현이 없으면 empty */
    static Optional<AuditOpinion> fromSentence(String raw) {
        String s = raw.replaceAll("\\s", "");
        if (s.length() < 20) {
            return Optional.empty();       // 짧은 값은 매핑표로만 판단 (모르는 값은 경고)
        }
        if (s.contains("의견거절") || s.contains("의견을표명하지않")) {
            return Optional.of(AuditOpinion.DISCLAIMER);
        }
        if (s.contains("부적정")) {
            return Optional.of(AuditOpinion.ADVERSE);
        }
        if (s.contains("한정의견") || s.contains("제외하고는")) {
            return Optional.of(AuditOpinion.QUALIFIED);
        }
        if (s.contains("공정하게표시하고있습니다") || s.contains("적정하게표시")) {
            return Optional.of(AuditOpinion.CLEAN);
        }
        return Optional.empty();
    }

    /** 짧은 검토의견("예외사항 없음(검토)"). 반기·분기 검토 결과라 감사의견이 아니다 */
    static boolean isReviewOpinion(String raw) {
        String s = raw.replaceAll("\\s", "");
        return s.length() < 20 && s.contains("검토");
    }

    private static String cut(String raw) {
        String oneLine = raw.replaceAll("\\s+", " ").strip();
        return oneLine.length() <= RAW_MAX ? oneLine : oneLine.substring(0, RAW_MAX);
    }

    /** @param raw raw_opinion (한 줄로 정리, 50자까지) */
    public record Parsed(String rceptNo, AuditOpinion opinion, String raw) {
    }

    /** @param unknown 매핑할 수 없었던 원본 값 (경고용) */
    public record Result(Optional<Parsed> opinion, List<String> unknown) {
    }
}
