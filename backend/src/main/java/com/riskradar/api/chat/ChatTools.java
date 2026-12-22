package com.riskradar.api.chat;

import java.util.ArrayList;
import java.util.Comparator;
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
import com.riskradar.api.dashboard.Dashboard;
import com.riskradar.api.dashboard.DashboardService;
import com.riskradar.api.portfolio.PortfolioService;
import com.riskradar.api.report.WeeklyReportService;
import com.riskradar.common.code.IndustryGroup;
import com.riskradar.common.code.ListingStatus;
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
    /** 담당 기업은 화면처럼 이름 순으로 오는데, "가장 위험한 곳" 질문에 모델이 순서를 잘못 잡아 점수 높은 순으로 준다 */
    static final Comparator<CompanySummary> BY_SCORE_DESC = Comparator.comparing(CompanySummary::totalScore,
            Comparator.nullsLast(Comparator.<Integer>reverseOrder()));
    static final int MAX_TREND_MONTHS = 36;
    static final int MAX_GRADE_CHANGES = 3;
    static final String OWN_SCOPE = "지금 로그인한 회원 본인의";
    static final String MINE = "회원님 담당";
    /**
     * 기업 상세·추이의 대상. gpt-4.1-mini가 고유번호를 지어내 "없는 기업"을 받고 "대상 기업 아님"이라고 답해서
     * (2026-12-18 페르소나 재확인) 이름으로도 받아 서버가 찾는다
     */
    static final Map<String, Object> COMPANY_SCHEMA = Map.of("type", "string",
            "description", "기업 이름(예: 태영건설), 6자리 종목코드, 또는 화면에서 받은 8자리 고유번호. 고유번호를 지어내지 말고 모르면 이름을 넣는다");
    static final int MAX_CANDIDATES = 5;
    static final int DASHBOARD_PORTFOLIO = 10;
    static final String NOT_MINE = "담당 아님";

    /** 업종 묶음 한국어 이름. 프런트엔드 constants/labels.ts의 INDUSTRY_GROUP_LABELS와 같게 둔다 */
    static final Map<IndustryGroup, String> INDUSTRY_LABELS = Map.ofEntries(
            Map.entry(IndustryGroup.SEMICONDUCTOR_ELECTRONICS, "반도체·전자"),
            Map.entry(IndustryGroup.AUTO_PARTS, "자동차·부품"),
            Map.entry(IndustryGroup.CHEMICAL_MATERIAL, "화학·소재"),
            Map.entry(IndustryGroup.BIO_PHARMA, "바이오·제약"),
            Map.entry(IndustryGroup.STEEL_METAL, "철강·금속"),
            Map.entry(IndustryGroup.MACHINERY, "기계"),
            Map.entry(IndustryGroup.CONSTRUCTION, "건설"),
            Map.entry(IndustryGroup.FOOD_BEVERAGE, "음식료"),
            Map.entry(IndustryGroup.CONSUMER_RETAIL, "소비재·유통"),
            Map.entry(IndustryGroup.IT_SOFTWARE, "IT·소프트웨어"),
            Map.entry(IndustryGroup.MEDIA_ENTERTAINMENT, "미디어·엔터테인먼트"),
            Map.entry(IndustryGroup.TRANSPORT_LOGISTICS, "운송·물류"),
            Map.entry(IndustryGroup.ENERGY_UTILITY, "에너지·유틸리티"),
            Map.entry(IndustryGroup.HOLDING, "지주회사"),
            Map.entry(IndustryGroup.ETC, "기타"));

    private static final List<ChatTool> DEFINITIONS = List.of(
            new ChatTool(SEARCH, """
                    대상 기업을 찾는다. 기업명·종목코드 검색과 등급·시장·업종·담당 여부 필터, 정렬을 지원한다.
                    업종·등급 조건으로 찾을 때 쓴다. 기업 하나의 상세·추이는 기업 이름으로 바로 조회하면 된다.
                    totalElements는 보여 준 목록 수가 아니라 조건에 맞는 대상 기업 전체 수, gradeCounts는 그중 등급별 수다.
                    "대상 기업 전체 몇 곳", "등급별 몇 곳"은 이 두 값으로 답한다.
                    점수 계산 전 기업은 점수·등급이 null이다. mine은 회원님 담당인지 표시일 뿐이고,
                    담당이 아닌 기업도 상세·추이를 모두 조회해 답한다.""",
                    props(
                            "keyword", Map.of("type", "string", "description", "기업명 일부 또는 6자리 종목코드"),
                            "grades", Map.of("type", "array", "description", "리스크 등급 (여러 개면 OR)",
                                    "items", enumSchema(RiskGrade.class)),
                            "markets", Map.of("type", "array", "items", enumSchema(Market.class)),
                            "industry_groups", Map.of("type", "array", "items", enumSchema(IndustryGroup.class),
                                    "description", "업종 묶음 (답에는 코드 대신 이름을 쓴다): " + industryLabels()),
                            "mine", Map.of("type", "boolean", "description",
                                    "true면 로그인한 회원의 담당 기업만. 담당이 아닌 기업도 모두 조회할 수 있다"),
                            "sort", Map.of("type", "string", "enum", names(CompanySort.class),
                                    "description", "SCORE 점수 높은 순(기본), GRADE_CHANGE 등급 변동 최근 순, NAME 이름 순"),
                            "limit", Map.of("type", "integer", "minimum", 1, "maximum", MAX_SEARCH,
                                    "description", "최대 결과 수 (기본 10)")),
                    List.of()),
            new ChatTool(DETAIL, """
                    기업 한 곳의 최신 리스크 점수·등급, 점수 근거, 최근 4개 분기 재무(억원), 최근 3년 감사의견,
                    최근 12개월 위험 이벤트(공시)를 준다. 질문이 특정 기업에 관한 것이면 답하기 전에 꼭 부른다.""",
                    props("company", COMPANY_SCHEMA),
                    List.of("company")),
            new ChatTool(TREND, """
                    기업 한 곳의 점수·등급 추이와 월말 종가를 준다. 점수는 바뀐 날만, 종가는 달마다 마지막 거래일만 준다.
                    gradeChanges에 기간 안 등급 변동(최근 3번)과 그 전날 대비 바뀐 근거(reasonChanges)를 준다.
                    "등급이 왜 바뀌었나"는 이 도구로 답한다.""",
                    props("company", COMPANY_SCHEMA,
                            "months", Map.of("type", "integer", "minimum", 1, "maximum", MAX_TREND_MONTHS,
                                    "description", "최근 몇 개월 (기본 12)")),
                    List.of("company")),
            new ChatTool(DASHBOARD, """
                    지금 로그인한 회원 본인의 대시보드: 본인 담당 기업 등급 분포, 최근 등급이 떨어진 기업, 최근 높음 이상 위험 이벤트.
                    "요즘 주의할 기업", "이번 주 변화" 같은 질문에 쓴다.
                    본인 담당 기업은 등급 분포와 점수 높은 순 10곳을 준다. 10곳이 넘으면 나머지는 list_my_portfolio로 본다.""",
                    props(), List.of()),
            new ChatTool(PORTFOLIO, "지금 로그인한 회원 본인의 담당 기업 목록과 점수·등급을 점수 높은 순으로 준다. 다른 회원의 목록은 줄 수 없다.",
                    props(), List.of()));

    private final CompanyQueryService queryService;
    private final CompanyDetailService detailService;
    private final DashboardService dashboardService;
    private final PortfolioService portfolioService;
    private final WeeklyReportService reportService;
    private final JsonMapper json;

    public ChatTools(CompanyQueryService queryService, CompanyDetailService detailService,
            DashboardService dashboardService, PortfolioService portfolioService, WeeklyReportService reportService,
            JsonMapper json) {
        this.reportService = reportService;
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
                case DASHBOARD -> ChatModel.ToolOutput.ok(json.writeValueAsString(dashboard(memberId)),
                        new ChatAnswer.Source("대시보드", null));
                case PORTFOLIO -> ChatModel.ToolOutput.ok(json.writeValueAsString(portfolio(memberId)),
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
        // 목록은 limit만큼만 주므로 등급별 개수는 서버가 센다 (2026-12-20: 10곳만 보고 "정상 1곳"이라고 답함)
        Map<String, Long> gradeCounts = new LinkedHashMap<>();
        queryService.countByGrade(memberId, filter).forEach((grade, count) -> gradeCounts.put(grade.label(), count));
        result.put("gradeCounts", gradeCounts);
        if (page.totalElements() > page.content().size()) {
            result.put("listNote", "조건에 맞는 " + page.totalElements() + "곳 중 " + page.content().size()
                    + "곳만 보여 줍니다. 개수는 totalElements·gradeCounts로 답합니다");
        }
        result.put("companies", page.content().stream().map(ChatTools::brief).toList());
        String keyword = filter.keyword();
        if (keyword != null && page.totalElements() == 0) {
            // 모델에게 "다시 찾아보라"고 하면 찾지도 않고 찾아봤다고 했다 (2026-12-18). 서버가 비슷한 이름을 같이 준다
            List<String> similar = similarNames(keyword, queryService.targetNames());
            result.put("similarNames", similar.isEmpty()
                    ? "'" + keyword + "'와 비슷한 이름의 대상 기업도 없습니다. 리스크레이더의 대상 기업이 아닙니다."
                    : similar);
        }
        return ChatModel.ToolOutput.ok(json.writeValueAsString(result),
                new ChatAnswer.Source(keyword == null ? "기업 목록 조회" : "기업 검색: " + keyword, null));
    }

    private static String industryLabels() {
        return java.util.Arrays.stream(IndustryGroup.values())
                .map(g -> g.name() + " " + INDUSTRY_LABELS.get(g))
                .collect(java.util.stream.Collectors.joining(", "));
    }

    /** 질문에 대상 기업 이름(두 글자 이상, 띄어쓰기 무시)이 들어 있는지 */
    public boolean mentionsTargetCompany(String question) {
        if (question == null || question.isBlank()) {
            return false;
        }
        String q = question.replace(" ", "");
        return queryService.targetNames().stream()
                .map(n -> n.replace(" ", ""))
                .anyMatch(n -> n.length() >= 2 && q.contains(n));
    }

    /** 글자 차이(편집 거리)가 작은 이름. 4글자 이하는 1글자, 그보다 길면 2글자까지 다른 것 */
    static List<String> similarNames(String keyword, List<String> names) {
        String k = keyword.replace(" ", "");
        int max = k.length() <= 4 ? 1 : 2;
        return names.stream()
                .map(n -> Map.entry(n, distance(k, n.replace(" ", ""))))
                .filter(e -> e.getValue() <= max)
                .sorted(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey()))
                .limit(MAX_CANDIDATES)
                .map(Map.Entry::getKey)
                .toList();
    }

    private static int distance(String a, String b) {
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    /** 범위 문장을 붙인다: 없으면 "김여신 담당 목록 보여줘"에 본인 목록을 그 사람 것처럼 보여 줬다 (페르소나 테스트 2차 C2) */
    private Map<String, Object> portfolio(long memberId) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("scope", OWN_SCOPE + " 담당 기업 (점수 높은 순). 질문에 다른 사람 이름이 나와도 그 사람 것이 아닙니다. 다른 회원의 담당 기업은 조회할 수 없습니다.");
        result.put("companies", portfolioService.list(memberId).stream().sorted(BY_SCORE_DESC).map(ChatTools::brief).toList());
        return result;
    }

    /** 대시보드와 같은 값에 각 칸의 기간·범위를 글로 붙인다 (docs/service-design.md 5-3) */
    private Map<String, Object> dashboard(long memberId) {
        Dashboard d = dashboardService.get(memberId);
        Map<String, Object> grades = new LinkedHashMap<>();
        d.portfolio().grades().forEach((grade, count) -> grades.put(grade.label(), count));
        Map<String, Object> portfolio = new LinkedHashMap<>();
        portfolio.put("total", d.portfolio().total());
        portfolio.put("grades", grades);
        portfolio.put("unscored", d.portfolio().unscored());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("myPortfolioScope", OWN_SCOPE + " 담당 기업의 등급 분포와 점수 높은 순 최대 "
                + DASHBOARD_PORTFOLIO + "곳");
        result.put("myPortfolioGrades", portfolio);
        // 분포만 주면 "손봐야 할 곳 3개"에 기업 이름·점수를 지어냈다 (2026-12-20, 3번 중 2번). 같이 준다
        result.put("myPortfolioTop", portfolioService.list(memberId).stream().sorted(BY_SCORE_DESC)
                .limit(DASHBOARD_PORTFOLIO).map(ChatTools::brief).toList());
        result.put("downgradesScope", "대상 기업 전체(담당 기업 먼저) 중 오늘 포함 최근 8일 안에 등급이 하락한(위험이 높아진) 기업, 최대 20곳."
                + " 등급이 그대로인 점수 변화와 점수가 오른·내린 기업 목록은 대시보드에 없다");
        result.put("downgrades", d.downgrades().stream().map(ChatTools::brief).toList());
        result.put("riskEventsScope", "대상 기업 전체(담당 기업 먼저)의 오늘 포함 최근 4일 안 공시 중 심각도 높음(HIGH) 이상 위험 이벤트, 최대 20건");
        result.put("riskEvents", d.riskEvents());
        return result;
    }

    private ChatModel.ToolOutput detail(long memberId, Map<String, Object> input) {
        String corpCode = resolve(memberId, input);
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
        String corpCode = resolve(memberId, input);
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
        if (trend.scores().isEmpty()) {
            result.put("note", "이 기간에 점수 기록이 없습니다.");
        } else if (trend.scores().getFirst().date().isAfter(trend.from())) {
            // 요청 기간보다 기록이 짧으면 모델이 "6개월 동안"처럼 기간 전체를 본 것처럼 말하지 않게
            result.put("note", "점수 기록은 " + trend.scores().getFirst().date() + "부터 있습니다. 그 전은 기록이 없습니다.");
        }
        if (company.delistedDate() != null) {
            result.put("delisted", company.delistedDate() + " 상장폐지. 점수는 이날 이후 갱신되지 않습니다.");
        }
        result.put("gradeChanges", gradeChanges(corpCode, trend.scores()));
        result.put("latestScore", trend.scores().isEmpty() ? null : point(trend.scores().getLast()));
        result.put("scoreChanges", changes.stream().map(ChatTools::point).toList());
        result.put("monthEndClosePrices", monthEnd.values());
        return ChatModel.ToolOutput.ok(json.writeValueAsString(result),
                new ChatAnswer.Source(company.corpName() + " 점수 추이", corpCode));
    }

    /**
     * 기간 안 등급 변동(최근 것부터 최대 {@value #MAX_GRADE_CHANGES}번)과 그 전날 대비 근거 변화.
     * 페르소나 테스트(2026-12-11)에서 모델이 지금 근거를 "등급이 바뀐 이유"로 말해서, 바뀐 근거를 직접 준다.
     */
    private List<Map<String, Object>> gradeChanges(String corpCode, List<CompanyTrend.ScorePoint> scores) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (int i = scores.size() - 1; i > 0 && result.size() < MAX_GRADE_CHANGES; i--) {
            CompanyTrend.ScorePoint before = scores.get(i - 1);
            CompanyTrend.ScorePoint after = scores.get(i);
            if (before.grade() == after.grade() || before.grade() == null || after.grade() == null) {
                continue;
            }
            Map<String, Object> change = new LinkedHashMap<>();
            change.put("date", after.date());
            change.put("change", before.grade().label() + " → " + after.grade().label() + " ("
                    + (after.grade().isWorseThan(before.grade()) ? "등급 하락: 위험이 높아짐" : "등급 상승(개선): 위험이 낮아짐") + ")");
            change.put("score", before.date() + " " + before.score() + "점 → " + after.date() + " " + after.score() + "점");
            reportService.reasonChanges(corpCode, before.date(), before.score(), after.date(), after.score())
                    .ifPresentOrElse(changes -> change.put("reasonChanges", changes.stream().map(c -> {
                        Map<String, Object> m = new LinkedHashMap<>();
                        CompanyDetail.Reason r = c.after() != null ? c.after() : c.before();
                        m.put("reason", AiSummaryPrompt.describe(r, List.of()));
                        m.put("before", c.before() == null ? "없음" : applied(c.before()));
                        m.put("after", c.after() == null ? "없음" : applied(c.after()));
                        m.put("delta", c.delta());
                        return m;
                    }).toList()), () -> change.put("reasonChanges",
                            "변동 전후 근거 기록이 없어 어떤 근거가 바뀌었는지 알 수 없습니다."));
            result.add(change);
        }
        return result;
    }

    private static String applied(CompanyDetail.Reason r) {
        return r.score() + "점" + (r.applied() ? "" : "(같은 그룹의 더 큰 근거에 가려 미반영)");
    }

    private static Map<String, Object> point(CompanyTrend.ScorePoint p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("date", p.date());
        m.put("score", p.score());
        m.put("grade", p.grade() == null ? null : p.grade().label());
        return m;
    }

    /** 목록 한 줄을 모델에 필요한 값만 남겨 줄인다. 등급은 한국어 이름, 등급 변동은 방향까지 글로 준다 */
    private static Map<String, Object> brief(CompanySummary c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("corpCode", c.corpCode());
        m.put("stockCode", c.stockCode());
        m.put("corpName", c.corpName());
        m.put("market", c.market());
        m.put("industryName", c.industryName());
        m.put("listingStatus", c.listingStatus() == ListingStatus.DELISTED ? "상장폐지" : "상장");
        if (c.delistedDate() != null) {
            m.put("delisted", c.delistedDate() + " 상장폐지. 점수는 이날 이후 갱신되지 않음");
        }
        m.put("baseDate", c.baseDate());
        m.put("totalScore", c.totalScore());
        m.put("grade", c.grade() == null ? null : c.grade().label());
        m.put("lastGradeChange", AiSummaryPrompt.gradeChange(c));
        // 불리언이면 "담당 아님 = 조회 불가"로 읽고 거절했다 (페르소나 테스트 3차 D2·R5)
        m.put("mine", c.mine() ? MINE : NOT_MINE);
        return m;
    }

    /**
     * company(이름·종목코드·고유번호, 예전 이름 corp_code도 받음)를 고유번호로 바꾼다.
     * 고유번호로 못 찾으면 "없는 기업"이 아니라 이름으로 다시 부르라고 알린다
     */
    String resolve(long memberId, Map<String, Object> input) {
        String value = text(input, "company");
        if (value == null) {
            value = text(input, "corp_code");
        }
        if (value == null) {
            throw new IllegalArgumentException("company에 기업 이름을 넣어 주세요.");
        }
        final String query = value;
        boolean codeLike = query.matches("[0-9A-Za-z]{8}");
        if (codeLike) {
            try {
                return queryService.get(memberId, query).corpCode();
            } catch (BusinessException e) {
                // 8글자 이름일 수도 있으니 이름으로도 찾아본다
            }
        }
        List<CompanySummary> found = queryService.search(memberId,
                new CompanyFilter(null, null, null, false, query), CompanySort.NAME, 0, 20).content();
        if (found.isEmpty()) {
            if (codeLike) {
                throw new IllegalArgumentException("고유번호 " + query
                        + "는 없는 번호입니다. 고유번호를 짐작하지 말고 company에 기업 이름을 넣어 다시 조회하세요.");
            }
            List<String> similar = similarNames(query, queryService.targetNames());
            throw new IllegalArgumentException("'" + query + "'(으)로 찾은 대상 기업이 없습니다. " + (similar.isEmpty()
                    ? "비슷한 이름의 대상 기업도 없습니다. 리스크레이더의 대상 기업이 아닙니다."
                    : "비슷한 이름의 대상 기업: " + String.join(", ", similar)));
        }
        String name = query.replace(" ", "");
        List<CompanySummary> exact = found.stream()
                .filter(c -> c.corpName().replace(" ", "").equalsIgnoreCase(name) || query.equals(c.stockCode()))
                .toList();
        if (exact.size() == 1) {
            return exact.getFirst().corpCode();
        }
        if (found.size() == 1) {
            return found.getFirst().corpCode();
        }
        throw new IllegalArgumentException("'" + query + "'(으)로 여러 기업이 찾아졌습니다. 정확한 이름으로 다시 조회하세요: "
                + found.stream().limit(MAX_CANDIDATES).map(CompanySummary::corpName)
                        .collect(java.util.stream.Collectors.joining(", ")));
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
