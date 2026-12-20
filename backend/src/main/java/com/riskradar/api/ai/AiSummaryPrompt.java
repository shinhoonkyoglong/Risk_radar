package com.riskradar.api.ai;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import com.riskradar.api.company.CompanyDetail;
import com.riskradar.api.company.CompanyDetail.Audit;
import com.riskradar.api.company.CompanyDetail.Event;
import com.riskradar.api.company.CompanyDetail.Financial;
import com.riskradar.api.company.CompanyDetail.Reason;
import com.riskradar.api.company.CompanySummary;
import com.riskradar.common.code.AuditOpinion;
import com.riskradar.common.code.CapitalImpairment;
import com.riskradar.common.code.EventStatus;
import com.riskradar.common.code.EventType;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.code.Severity;

/**
 * 기업 상세 데이터를 요약 요청 문장으로 바꾼다 (docs/service-design.md 5-6).
 * <p>메모·회원 정보는 넣지 않는다. 같은 기준일이면 언제 만들어도 같은 입력이 되도록 기간은 기준일로 자른다.
 */
public final class AiSummaryPrompt {

    static final int FINANCIAL_QUARTERS = 4;
    static final int AUDIT_YEARS = 3;
    static final int EVENT_MONTHS = 12;
    static final int MAX_EVENTS = 15;

    public static final String SYSTEM = """
            당신은 은행 여신 담당자를 돕는 기업 신용위험 분석 보조자입니다.
            주어진 점수 근거·공시·재무 데이터만 근거로, 이 기업이 왜 지금 등급인지 한국어로 요약합니다.

            규칙:
            - 3~5줄. 각 줄은 "- "로 시작하는 한 문장이고, 머리말·맺음말은 쓰지 않습니다.
            - 총점에 반영된 큰 근거부터 씁니다. 반영되지 않은 근거는 필요할 때만 짧게 덧붙입니다.
            - 숫자·날짜는 주어진 값을 그대로 옮깁니다. 새로 계산하거나 추정하지 않습니다.
            - 데이터에 없는 사실, 업황·주가 전망, 매수·매도 같은 투자 권유는 쓰지 않습니다.
            - 위험 근거가 없으면 그렇다고 쓰고, 최근 공시 중 살펴볼 것이 있으면 짧게 적습니다.
            - "~함", "~임"으로 끝나는 보고서체로 씁니다.
            """;

    private static final Map<AuditOpinion, String> AUDIT_LABELS = Map.of(
            AuditOpinion.CLEAN, "적정", AuditOpinion.QUALIFIED, "한정",
            AuditOpinion.ADVERSE, "부적정", AuditOpinion.DISCLAIMER, "의견거절");
    private static final Map<Severity, String> SEVERITY_LABELS = Map.of(
            Severity.CRITICAL, "심각", Severity.HIGH, "높음", Severity.MEDIUM, "보통", Severity.LOW, "낮음");
    private static final BigDecimal HUNDRED_MILLION = new BigDecimal("100000000");

    private AiSummaryPrompt() {
    }

    /** @param text 사용자 메시지, evidence 화면에 링크로 보일 공시 */
    public record Input(String text, List<AiSummary.Evidence> evidence) {
    }

    /**
     * 마지막 등급 변동을 방향과 함께 글로 (예: "2026-12-07 주의 → 관심 (개선: 위험이 낮아짐)"). 바뀐 적 없으면 null.
     * <p>"주의 → 관심"만 주면 모델이 하락으로 읽는 일이 있어 방향을 같이 적는다 (서비스 용어: 등급 하락 = 위험 쪽으로 나빠짐).
     */
    public static String gradeChange(CompanySummary c) {
        if (c.lastGradeChangeDate() == null || c.lastGradeChangeFrom() == null || c.grade() == null) {
            return null;
        }
        String direction = c.grade().isWorseThan(c.lastGradeChangeFrom())
                ? "등급 하락: 위험이 높아짐" : "등급 상승(개선): 위험이 낮아짐";
        return c.lastGradeChangeDate() + " " + c.lastGradeChangeFrom().label() + " → " + c.grade().label()
                + " (" + direction + ")";
    }

    /** 점수 기준일이 있는 기업만 부른다. */
    public static Input build(CompanyDetail detail) {
        CompanySummary c = detail.company();
        LocalDate baseDate = c.baseDate();
        StringBuilder sb = new StringBuilder();
        List<AiSummary.Evidence> evidence = new ArrayList<>();

        sb.append("[기업]\n");
        sb.append("- ").append(c.corpName()).append(" (").append(c.market()).append(", 종목코드 ").append(c.stockCode());
        if (c.industryName() != null) {
            sb.append(", 업종 ").append(c.industryName());
        }
        sb.append(")\n");
        if (c.delistedDate() != null) {
            sb.append("- 상장폐지: ").append(c.delistedDate()).append(" (점수는 이날 이후 갱신되지 않음)\n");
        }

        sb.append("\n[리스크 점수]\n");
        sb.append("- 기준일 ").append(baseDate).append(", 총점 ").append(c.totalScore()).append("점, 등급 ")
                .append(c.grade().label()).append('\n');
        String change = gradeChange(c);
        if (change != null) {
            sb.append("- 최근 등급 변동: ").append(change).append('\n');
        }
        sb.append("- 등급 구간: 정상 0~19, 관심 20~39, 주의 40~59, 위험 60점 이상. 같은 위험 그룹의 근거는 가장 큰 것만 총점에 반영\n");

        sb.append("\n[점수 근거]\n");
        if (detail.reasons().isEmpty()) {
            sb.append("- 없음\n");
        }
        for (Reason r : detail.reasons()) {
            sb.append("- ").append(describe(r, detail.auditOpinions())).append(": ").append(r.score()).append("점, ")
                    .append(r.applied() ? "총점에 반영" : "같은 그룹의 더 큰 근거에 가려 미반영");
            if (r.decayFactor() != null && r.decayFactor().compareTo(BigDecimal.ONE) < 0) {
                sb.append(" (6개월이 지나 기본 ").append(r.baseScore()).append("점에서 감소)");
            }
            sb.append('\n');
        }

        sb.append("\n[분기 재무] 금액 단위 억원, 손익은 그 분기 3개월 값, 증감률은 전년 동기 대비\n");
        List<Financial> financials = detail.financials().stream().limit(FINANCIAL_QUARTERS).toList();
        if (financials.isEmpty()) {
            sb.append("- 없음\n");
        }
        for (Financial f : financials) {
            sb.append("- ").append(f.fiscalYear()).append("년 ").append(f.quarter()).append("분기(")
                    .append("CFS".equals(f.fsDiv()) ? "연결" : "별도").append("): 매출 ").append(eok(f.revenue()))
                    .append(yoy(f.revenueYoy())).append(", 영업이익 ").append(eok(f.operatingIncome()))
                    .append(yoy(f.operatingIncomeYoy())).append(", 순이익 ").append(eok(f.netIncome()))
                    .append(", 부채비율 ").append(debtRatio(f)).append(", 자본잠식 ")
                    .append(impairment(f.capitalImpairment())).append('\n');
        }

        sb.append("\n[감사의견]\n");
        List<Audit> audits = detail.auditOpinions().stream().limit(AUDIT_YEARS).toList();
        if (audits.isEmpty()) {
            sb.append("- 없음\n");
        }
        for (Audit a : audits) {
            String label = AUDIT_LABELS.get(a.opinion());
            sb.append("- ").append(a.fiscalYear()).append(" 사업연도: ").append(label);
            if (a.disclosedDate() != null) {
                sb.append(" (").append(a.disclosedDate()).append(" 공시)");
            }
            sb.append('\n');
            if (a.rceptNo() != null) {
                evidence.add(new AiSummary.Evidence(a.rceptNo(), a.fiscalYear() + " 사업연도 감사의견 " + label,
                        a.disclosedDate()));
            }
        }

        sb.append("\n[최근 ").append(EVENT_MONTHS).append("개월 위험 공시]\n");
        LocalDate from = baseDate.minusMonths(EVENT_MONTHS);
        List<Event> events = detail.events().stream()
                .filter(e -> e.status() == EventStatus.ACTIVE)
                .filter(e -> e.eventDate() != null && !e.eventDate().isBefore(from) && !e.eventDate().isAfter(baseDate))
                .limit(MAX_EVENTS)
                .toList();
        if (events.isEmpty()) {
            sb.append("- 없음\n");
        }
        for (Event e : events) {
            sb.append("- ").append(e.eventDate()).append(' ').append(e.eventType().label()).append(" (심각도 ")
                    .append(SEVERITY_LABELS.get(e.severity())).append("): ").append(e.title()).append('\n');
            evidence.add(new AiSummary.Evidence(e.rceptNo(), e.title(), e.disclosedDate()));
        }
        return new Input(sb.toString(), List.copyOf(evidence));
    }

    /** 화면의 describeReason(frontend/src/views/companyDetail.ts)과 같은 뜻으로 쓴다. */
    public static String describe(Reason r, List<Audit> audits) {
        String m = plain(r.measuredValue());
        String t = plain(r.thresholdValue());
        String period = r.refKey() == null ? "" : " (" + r.refKey() + ")";
        return switch (r.reasonCode()) {
            case "DEBT_RATIO_OVER" -> "부채비율 " + m + "% (기준 " + t + "% 초과)" + period;
            case "CONSECUTIVE_OPERATING_LOSS" -> m + "분기 연속 영업손실 (기준 " + t + "분기 이상)" + period;
            case "CAPITAL_IMPAIRMENT_PARTIAL" -> "부분 자본잠식" + period;
            case "CAPITAL_IMPAIRMENT_FULL" -> "완전 자본잠식" + period;
            case "AUDIT_NON_CLEAN" -> "감사의견 " + audits.stream()
                    .filter(a -> a.rceptNo() != null && a.rceptNo().equals(r.refRceptNo()))
                    .map(a -> AUDIT_LABELS.get(a.opinion())).findFirst().orElse("비적정") + period;
            case "PRICE_DROP_3M" -> "3개월 주가 " + m + "% (기준 " + t + "% 이하)" + period;
            case "MARKET_CAP_DROP" -> "시가총액 " + m + "% (기준 " + t + "% 이하)" + period;
            case "FUNDING_REPEAT" -> "자금조달·최대주주 변경 " + m + "건 반복 (기준 " + t + "건 이상)" + period;
            default -> event(r);
        };
    }

    private static String event(Reason r) {
        if (r.reasonCode().startsWith("EVENT_")) {
            try {
                EventType type = EventType.valueOf(r.reasonCode().substring("EVENT_".length()));
                return type.label() + " 공시" + (r.eventDate() == null ? "" : " (" + r.eventDate() + ")");
            } catch (IllegalArgumentException ignored) {
                // 점수 엔진이 코드를 먼저 늘린 경우: 코드 이름 그대로
            }
        }
        return r.reasonCode();
    }

    private static String plain(BigDecimal v) {
        return v == null ? "-" : v.stripTrailingZeros().toPlainString();
    }

    /** 부채비율이 NULL이면 이유를 적는다. "-"만 주면 모델이 "자료 없음"으로 읽어 완전 자본잠식이라는 사실을 놓친다 */
    private static String debtRatio(Financial f) {
        if (f.debtRatio() != null) {
            return percent(f.debtRatio());
        }
        return f.capitalImpairment() == CapitalImpairment.FULL
                ? "계산 불가(자본총계가 0 이하인 완전 자본잠식)" : "값 없음";
    }

    private static String percent(BigDecimal v) {
        return v == null ? "-" : v.setScale(1, RoundingMode.HALF_UP).toPlainString() + "%";
    }

    /** 100억원 미만은 소수 한 자리 (소형 기업 매출 15.45억이 "15억"으로 뭉개지지 않게, 페르소나 테스트 2차) */
    static String eok(BigDecimal v) {
        if (v == null) {
            return "-";
        }
        int scale = v.abs().compareTo(HUNDRED_MILLION.multiply(BigDecimal.valueOf(100))) < 0 ? 1 : 0;
        return v.divide(HUNDRED_MILLION, scale, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString() + "억원";
    }

    private static String yoy(BigDecimal v) {
        if (v == null) {
            return "";
        }
        String s = v.setScale(1, RoundingMode.HALF_UP).toPlainString();
        return " (" + (v.signum() > 0 ? "+" : "") + s + "%)";
    }

    private static String impairment(CapitalImpairment c) {
        if (c == null) {
            return "-";
        }
        return switch (c) {
            case NONE -> "없음";
            case PARTIAL -> "부분";
            case FULL -> "완전";
        };
    }

    /** 응답에서 "- "로 시작하는 줄만 꺼낸다. 그런 줄이 없으면 빈 줄을 뺀 나머지. */
    public static List<String> lines(String text) {
        List<String> all = text == null ? List.of()
                : text.lines().map(String::strip).filter(s -> !s.isEmpty()).toList();
        List<String> bullets = all.stream()
                .filter(s -> s.startsWith("-") || s.startsWith("•"))
                .map(s -> s.substring(1).strip())
                .filter(s -> !s.isEmpty())
                .toList();
        return bullets.isEmpty() ? all : bullets;
    }
}
