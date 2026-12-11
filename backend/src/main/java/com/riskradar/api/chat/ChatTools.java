package com.riskradar.api.chat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.stereotype.Component;

import com.riskradar.api.ai.AiSummaryPrompt;
import com.riskradar.api.company.CompanyDetail;
import com.riskradar.api.company.CompanyDetailService;
import com.riskradar.api.company.CompanyQueryService;
import com.riskradar.api.company.CompanyQueryService.CompanyFilter;
import com.riskradar.api.company.CompanySort;
import com.riskradar.api.company.CompanySummary;
import com.riskradar.api.company.CompanyTrend;
import com.riskradar.api.dashboard.DashboardService;
import com.riskradar.api.portfolio.PortfolioService;
import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.code.Market;
import com.riskradar.common.code.RiskGrade;
import com.riskradar.common.exception.BusinessException;
import com.riskradar.common.response.PageResponse;

import tools.jackson.databind.json.JsonMapper;

/**
 * 챗봇이 쓰는 조회 도구 (docs/service-design.md 5-7). 모두 읽기 전용이고, 화면과 같은 서비스를 로그인 회원 기준으로 부른다.
 * <p>메모와 회원 정보는 도구로 주지 않는다 (AI 요약과 같은 기준).
 */
@Component
public class ChatTools {

    static final String SEARCH = "search_companies";
    static final String DETAIL = "get_company_detail";
    static final String TREND = "get_score_trend";
    static final String DASHBOARD = "get_dashboard";
    static final String PORTFOLIO = "list_my_portfolio";

    static final int MAX_SEARCH = 20;
    static final int MAX_TREND_MONTHS = 36;

    private static final List<ChatTool> DEFINITIONS = List.of(
            new ChatTool(SEARCH, """
                    대상 기업을 찾는다. 기업명·종목코드 검색과 등급·시장·업종·담당 여부 필터, 정렬을 지원한다.
                    기업 이름만 알 때 corp_code(고유번호)를 얻으려면 먼저 이 도구를 쓴다.
                    점수 계산 전 기업은 점수·등급이 null이다.""",
                    props(
                            "keyword", Map.of("type", "string", "description", "기업명 일부 또는 6자리 종목코드"),
                            "grades", Map.of("type", "array", "description", "리스크 등급 (여러 개면 OR)",
                                    "items", enumSchema(RiskGrade.class)),
                            "markets", Map.of("type", "array", "items", enumSchema(Market.class)),
                            "industry_groups", Map.of("type", "array", "items", enumSchema(IndustryGroup.class)),
                            "mine", Map.of("type", "boolean", "description", "true면 로그인한 담당자의 담당 기업만"),
                            "sort", Map.of("type", "string", "enum", names(CompanySort.class),
                                    "description", "SCORE 점수 높은 순(기본), GRADE_CHANGE 등급 변동 최근 순, NAME 이름 순"),
                            "limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_SEARCH,
                                    "description", "최대 결과 수 (기본 10)")),
                    List.of()),
            new ChatTool(DETAIL, """
                    기업 한 곳의 최신 리스크 점수·등급, 점수 근거, 최근 4개 분기 재무(억원), 최근 3년 감사의견,
                    최근 12개월 위험 이벤트(공시)를 준다. 질문이 특정 기업에 관한 것이면 답하기 전에 꼭 부른다.""",
                    props("corp_code", Map.of("type", "string", "description", "8자리 고유번호 (search_companies 결과)")),
                    List.of("corp_code")),
            new ChatTool(TREND, """
                    기업 한 곳의 점수·등급 추이와 월말 종가를 준다. 점수는 바뀐 날만, 종가는 달마다 마지막 거래일만 준다.""",
                    props("corp_code", Map.of("type", "string", "description", "8자리 고유번호"),
                            "months", Map.of("type", "integer", "minimum", 1, "maximum", MAX_TREND_MONTHS,
                                    "description", "최근 몇 개월 (기본 12)")),
                    List.of("corp_code")),
            new ChatTool(DASHBOARD, """
                    로그인한 담당자의 대시보드: 담당 기업 등급 분포, 최근 등급이 떨어진 기업, 최근 높음 이상 위험 이벤트.
                    "요즘 주의할 기업", "이번 주 변화" 같은 질문에 쓴다.""",
                    props(), List.of()),
            new ChatTool(PORTFOLIO, "로그인한 담당자의 담당 기업 목록과 각 기업의 점수·등급을 준다.",
                    props(), List.of()));

    private final CompanyQueryService queryService;
    private final CompanyDetailService detailService;
    private final DashboardService dashboardService;
    private final PortfolioService portfolioService;
    private final JsonMapper json;

    public ChatTools(CompanyQueryService queryService, CompanyDetailService detailService,
            DashboardService dashboardService, PortfolioService portfolioService, JsonMapper json) {
        this.queryService = queryService;
        this.detailService = detailService;
        this.dashboardService = dashboardService;
        this.portfolioService = portfolioService;
        this.json = json;
    }

    public List<ChatTool> definitions() {
        return DEFINITIONS;
    }

    /** 입력이 잘못됐거나 대상 기업이 아니면 예외 대신 오류 결과를 돌려줘 모델이 고쳐 부르게 한다. */
    public ChatModel.ToolOutput execute(long memberId, String name, Map<String, Object> input) {
        try {
            return switch (name) {
                case SEARCH -> search(memberId, input);
                case DETAIL -> detail(memberId, input);
                case TREND -> trend(memberId, input);
                case DASHBOARD -> ChatModel.ToolOutput.ok(json.writeValueAsString(dashboardService.get(memberId)),
                        new ChatAnswer.Source("대시보드", null));
                case PORTFOLIO -> ChatModel.ToolOutput.ok(
                        json.writeValueAsString(portfolioService.list(memberId).stream().map(ChatTools::brief).toList()),
                        new ChatAnswer.Source("담당 기업 목록", null));
                default -> ChatModel.ToolOutput.error("없는 도구입니다: " + name);
            };
        } catch (BusinessException e) {
            return ChatModel.ToolOutput.error(e.getMessage());
        } catch (IllegalArgumentException e) {
            return ChatModel.ToolOutput.error(e.getMessage());
        }
    }

    private ChatModel.ToolOutput search(long memberId, Map<String, Object> input) {
        CompanyFilter filter = new CompanyFilter(
                enums(input, "industry_groups", IndustryGroup.class),
                enums(input, "grades", RiskGrade.class),
                enums(input, "markets", Market.class),
                Boolean.TRUE.equals(input.get("mine")),
                text(input, "keyword"));
        CompanySort sort = input.get("sort") == null ? CompanySort.SCORE
                : parse(CompanySort.class, String.valueOf(input.get("sort")), "sort");
        int limit = integer(input, "limit", 10, 1, MAX_SEARCH);
        PageResponse<CompanySummary> page = queryService.search(memberId, filter, sort, 0, limit);

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totalElements", page.totalElements());
        result.put("companies", page.content().stream().map(ChatTools::brief).toList());
        String keyword = filter.keyword();
        return ChatModel.ToolOutput.ok(json.writeValueAsString(result),
                new ChatAnswer.Source(keyword == null ? "기업 목록 조회" : "기업 검색: " + keyword, null));
    }

    private ChatModel.ToolOutput detail(long memberId, Map<String, Object> input) {
        String corpCode = corpCode(input);
        CompanyDetail detail = detailService.detail(memberId, corpCode);
        CompanySummary c = detail.company();
        ChatAnswer.Source source = new ChatAnswer.Source(c.corpName() + " 상세", corpCode);
        if (c.baseDate() == null) {
            return ChatModel.ToolOutput.ok("corp_code " + corpCode + ": " + c.corpName()
                    + " (" + c.market() + ")은 아직 점수 계산 전이라 점수·근거가 없습니다.", source);
        }
        return ChatModel.ToolOutput.ok("corp_code " + corpCode + "\n" + AiSummaryPrompt.build(detail).text(), source);
    }

    private ChatModel.ToolOutput trend(long memberId, Map<String, Object> input) {
        String corpCode = corpCode(input);
        int months = integer(input, "months", 12, 1, MAX_TREND_MONTHS);
        CompanySummary company = queryService.get(memberId, corpCode);
        CompanyTrend trend = detailService.trend(memberId, corpCode, months);

        // 토큰을 아끼려고 점수는 바뀐 날만, 종가는 월말만
        List<CompanyTrend.ScorePoint> changes = new ArrayList<>();
        for (CompanyTrend.ScorePoint p : trend.scores()) {
            CompanyTrend.ScorePoint last = changes.isEmpty() ? null : changes.getLast();
            if (last == null || last.score() != p.score() || last.grade() != p.grade()) {
                changes.add(p);
            }
        }
        Map<String, CompanyTrend.PricePoint> monthEnd = new LinkedHashMap<>();
        for (CompanyTrend.PricePoint p : trend.prices()) {
            monthEnd.put(p.date().getYear() + "-" + p.date().getMonthValue(), p);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("corpCode", corpCode);
        result.put("corpName", company.corpName());
        result.put("from", trend.from());
        result.put("to", trend.to());
        result.put("latestScore", trend.scores().isEmpty() ? null : trend.scores().getLast());
        result.put("scoreChanges", changes);
        result.put("monthEndClosePrices", monthEnd.values());
        return ChatModel.ToolOutput.ok(json.writeValueAsString(result),
                new ChatAnswer.Source(company.corpName() + " 점수 추이", corpCode));
    }

    /** 목록 한 줄을 모델에 필요한 값만 남겨 줄인다 */
    private static Map<String, Object> brief(CompanySummary c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("corpCode", c.corpCode());
        m.put("stockCode", c.stockCode());
        m.put("corpName", c.corpName());
        m.put("market", c.market());
        m.put("industryName", c.industryName());
        m.put("listingStatus", c.listingStatus());
        m.put("baseDate", c.baseDate());
        m.put("totalScore", c.totalScore());
        m.put("grade", c.grade());
        m.put("lastGradeChangeDate", c.lastGradeChangeDate());
        m.put("lastGradeChangeFrom", c.lastGradeChangeFrom());
        m.put("mine", c.mine());
        return m;
    }

    private static String corpCode(Map<String, Object> input) {
        String code = text(input, "corp_code");
        if (code == null || !code.matches("[0-9A-Za-z]{8}")) {
            throw new IllegalArgumentException("corp_code는 8자리 고유번호입니다. search_companies로 먼저 찾으세요.");
        }
        return code;
    }

    private static String text(Map<String, Object> input, String key) {
        Object v = input.get(key);
        if (v == null) {
            return null;
        }
        String s = String.valueOf(v).strip();
        return s.isEmpty() ? null : s;
    }

    private static int integer(Map<String, Object> input, String key, int defaultValue, int min, int max) {
        Object v = input.get(key);
        if (v == null) {
            return defaultValue;
        }
        if (!(v instanceof Number n) || n.doubleValue() != n.intValue()) {
            throw new IllegalArgumentException(key + "는 정수여야 합니다.");
        }
        return Math.clamp(n.intValue(), min, max);
    }

    private static <E extends Enum<E>> Set<E> enums(Map<String, Object> input, String key, Class<E> type) {
        Object v = input.get(key);
        if (v == null) {
            return null;
        }
        if (!(v instanceof List<?> list)) {
            throw new IllegalArgumentException(key + "는 배열이어야 합니다.");
        }
        if (list.isEmpty()) {
            return null;
        }
        Set<E> set = EnumSet.noneOf(type);
        for (Object item : list) {
            set.add(parse(type, String.valueOf(item), key));
        }
        return set;
    }

    private static <E extends Enum<E>> E parse(Class<E> type, String value, String key) {
        try {
            return Enum.valueOf(type, value.strip().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(key + "에 없는 값입니다: " + value + " (가능한 값: " + names(type) + ")");
        }
    }

    private static <E extends Enum<E>> List<String> names(Class<E> type) {
        return EnumSet.allOf(type).stream().map(Enum::name).toList();
    }

    private static <E extends Enum<E>> Map<String, Object> enumSchema(Class<E> type) {
        return Map.of("type", "string", "enum", names(type));
    }

    private static Map<String, Object> props(Object... pairs) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            m.put((String) pairs[i], pairs[i + 1]);
        }
        return m;
    }
}
