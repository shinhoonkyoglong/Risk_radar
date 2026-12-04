package com.riskradar.api.company;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;
import com.riskradar.api.portfolio.PortfolioService;

/**
 * 기업 목록·필터(F101·F102)와 담당 기업 API를 실제 MySQL과 보안 필터로 확인한다.
 * 다른 테스트와 DB를 같이 쓰므로 테스트마다 기업명 접두어(검색어)를 따로 쓰고 그 기업들만 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class CompanyListIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final LocalDate BASE = LocalDate.of(2026, 12, 1);

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Test
    void sortsByScoreGradeChangeAndName() throws Exception {
        String token = login();
        String a = company("정렬가", "KOSPI", "BIO_PHARMA", true);
        String b = company("정렬나", "KOSPI", "BIO_PHARMA", true);
        String c = company("정렬다", "KOSPI", "BIO_PHARMA", true);   // 점수 없음
        String d = company("정렬라", "KOSPI", "BIO_PHARMA", true);
        score(a, 30, "WATCH", BASE.minusDays(20), "NORMAL");
        score(b, 70, "DANGER", null, null);
        score(d, 45, "CAUTION", BASE.minusDays(2), "WATCH");

        assertThat(corpCodes(list(token, "keyword", "정렬"))).containsExactly(b, d, a, c);
        assertThat(corpCodes(list(token, "keyword", "정렬", "sort", "GRADE_CHANGE"))).containsExactly(d, a, b, c);
        assertThat(corpCodes(list(token, "keyword", "정렬", "sort", "NAME"))).containsExactly(a, b, c, d);

        String body = list(token, "keyword", "정렬", "sort", "NAME");
        assertThat((Integer) JsonPath.read(body, "$.data.content[0].totalScore")).isEqualTo(30);
        assertThat((String) JsonPath.read(body, "$.data.content[0].grade")).isEqualTo("WATCH");
        assertThat((String) JsonPath.read(body, "$.data.content[0].lastGradeChangeFrom")).isEqualTo("NORMAL");
        assertThat((String) JsonPath.read(body, "$.data.content[0].baseDate")).isEqualTo(BASE.toString());
        assertThat((Object) JsonPath.read(body, "$.data.content[2].grade")).isNull();
        assertThat((Object) JsonPath.read(body, "$.data.content[2].totalScore")).isNull();
    }

    @Test
    void filtersCombineWithAndValuesWithOr() throws Exception {
        String token = login();
        String bio = company("필터바이오", "KOSDAQ", "BIO_PHARMA", true);
        String build = company("필터건설", "KOSPI", "CONSTRUCTION", true);
        String steel = company("필터철강", "KOSDAQ", "STEEL_METAL", true);
        String noIndustry = company("필터업종없음", "KOSDAQ", null, true);
        company("필터대상아님", "KOSDAQ", "BIO_PHARMA", false);
        score(bio, 65, "DANGER", null, null);
        score(build, 25, "WATCH", null, null);
        score(steel, 5, "NORMAL", null, null);

        assertThat(corpCodes(list(token, "keyword", "필터", "sort", "NAME")))
                .containsExactlyInAnyOrder(bio, build, steel, noIndustry);   // 대상 아닌 기업은 안 나옴
        assertThat(corpCodes(list(token, "keyword", "필터", "industryGroup", "BIO_PHARMA",
                "industryGroup", "CONSTRUCTION"))).containsExactlyInAnyOrder(bio, build);
        assertThat(corpCodes(list(token, "keyword", "필터", "grade", "DANGER", "grade", "WATCH", "market", "KOSDAQ")))
                .containsExactly(bio);
        assertThat(corpCodes(list(token, "keyword", "필터", "market", "KOSDAQ"))).containsExactly(bio, steel, noIndustry);
    }

    @Test
    void keywordMatchesNameOrStockCodePrefixAndEscapesLikeCharacters() throws Exception {
        String token = login();
        String percent = company("검색%회사", "KOSPI", "BIO_PHARMA", true);
        String plain = company("검색일반회사", "KOSPI", "BIO_PHARMA", true);
        String stockCode = jdbc.queryForObject("SELECT stock_code FROM company WHERE corp_code = ?", String.class, plain);

        assertThat(corpCodes(list(token, "keyword", "검색%"))).containsExactly(percent);
        assertThat(corpCodes(list(token, "keyword", stockCode))).containsExactly(plain);
        assertThat(corpCodes(list(token, "keyword", " 검색일반 "))).containsExactly(plain);
    }

    @Test
    void pagingReturnsTotalAndRequestedPage() throws Exception {
        String token = login();
        List<String> codes = List.of(company("페이지1", "KOSPI", "ETC", true), company("페이지2", "KOSPI", "ETC", true),
                company("페이지3", "KOSPI", "ETC", true));

        String body = list(token, "keyword", "페이지", "sort", "NAME", "page", "1", "size", "2");

        assertThat(corpCodes(body)).containsExactly(codes.get(2));
        assertThat((Integer) JsonPath.read(body, "$.data.totalElements")).isEqualTo(3);
        assertThat((Integer) JsonPath.read(body, "$.data.page")).isEqualTo(1);
        assertThat((Integer) JsonPath.read(body, "$.data.size")).isEqualTo(2);
    }

    @Test
    void rejectsBadParametersAndAnonymous() throws Exception {
        String token = login();
        perform(get("/api/companies").param("sort", "WHATEVER"), token).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
        perform(get("/api/companies").param("grade", "BAD"), token).andExpect(status().isBadRequest());
        perform(get("/api/companies").param("size", "101"), token).andExpect(status().isBadRequest());
        perform(get("/api/companies").param("keyword", "가".repeat(51)), token).andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/companies")).andExpect(status().isUnauthorized());
    }

    @Test
    void portfolioAddRemoveAndMineFilter() throws Exception {
        String token = login();
        String mine = company("담당가", "KOSPI", "BIO_PHARMA", true);
        String other = company("담당나", "KOSPI", "BIO_PHARMA", true);
        String notTarget = company("담당대상아님", "KOSPI", "BIO_PHARMA", false);

        perform(post("/api/members/me/portfolio/" + mine), token).andExpect(status().isOk());
        perform(post("/api/members/me/portfolio/" + mine), token).andExpect(status().isOk());   // 다시 불러도 그대로
        perform(post("/api/members/me/portfolio/" + notTarget), token).andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error.code").value("COMPANY_NOT_FOUND"));

        String body = list(token, "keyword", "담당", "sort", "NAME");
        assertThat((List<Boolean>) JsonPath.read(body, "$.data.content[*].mine")).containsExactly(true, false);
        assertThat(corpCodes(list(token, "keyword", "담당", "mine", "true"))).containsExactly(mine);
        assertThat(corpCodes(perform(get("/api/members/me/portfolio"), token).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8), "$.data[*].corpCode"))
                .containsExactly(mine);

        perform(delete("/api/members/me/portfolio/" + mine), token).andExpect(status().isOk());
        perform(delete("/api/members/me/portfolio/" + other), token).andExpect(status().isOk());   // 없어도 성공
        assertThat(corpCodes(list(token, "keyword", "담당", "mine", "true"))).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM audit_log WHERE action = 'PORTFOLIO_ADD' AND target_id = ?",
                Integer.class, mine)).isEqualTo(2);
    }

    @Test
    void portfolioIsLimitedTo50() throws Exception {
        String token = login();
        for (int i = 0; i < PortfolioService.MAX_COMPANIES; i++) {
            perform(post("/api/members/me/portfolio/" + company("한도" + i, "KOSPI", "ETC", true)), token)
                    .andExpect(status().isOk());
        }
        perform(post("/api/members/me/portfolio/" + company("한도초과", "KOSPI", "ETC", true)), token)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("PORTFOLIO_LIMIT_EXCEEDED"));
    }

    @Test
    void withdrawalRemovesPortfolio() throws Exception {
        long memberId = activeMember();
        String token = login(memberId);
        perform(post("/api/members/me/portfolio/" + company("탈퇴담당", "KOSPI", "ETC", true)), token)
                .andExpect(status().isOk());

        perform(delete("/api/members/me"), token).andExpect(status().isOk());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member_portfolio WHERE member_id = ?", Integer.class,
                memberId)).isZero();
    }

    // ---------- helpers ----------

    /** 대상 기업 하나. 기업코드·종목코드는 테스트마다 새로 만든다 */
    private String company(String name, String market, String industryGroup, boolean target) {
        int n = SEQ.incrementAndGet();
        String corpCode = "L" + "%07d".formatted(n);
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, industry_group, listing_status,
                                     is_target, updated_at)
                VALUES (?, ?, ?, ?, ?, 'LISTED', ?, NOW())
                """, corpCode, "9" + "%05d".formatted(n), name, market, industryGroup, target);
        return corpCode;
    }

    private void score(String corpCode, int score, String grade, LocalDate changedOn, String changedFrom) {
        jdbc.update("""
                INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, prev_grade,
                                                 last_grade_change_date, last_grade_change_from, updated_at)
                VALUES (?, ?, ?, ?, NULL, ?, ?, NOW())
                """, corpCode, BASE, score, grade, changedOn, changedFrom);
    }

    private long activeMember() {
        LocalDateTime now = LocalDateTime.now();
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES ('USER', 'ACTIVE', '여신관리부', ?, ?, ?)
                """, now, now, now);
        return jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
    }

    private String login() throws Exception {
        return login(activeMember());
    }

    private String login(long memberId) throws Exception {
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + memberId + "}"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.data.accessToken");
    }

    private ResultActions perform(MockHttpServletRequestBuilder request, String token) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private String list(String token, String... params) throws Exception {
        MockHttpServletRequestBuilder request = get("/api/companies");
        for (int i = 0; i < params.length; i += 2) {
            request.param(params[i], params[i + 1]);
        }
        return perform(request, token).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private static List<String> corpCodes(String body) {
        return corpCodes(body, "$.data.content[*].corpCode");
    }

    private static List<String> corpCodes(String body, String path) {
        return JsonPath.read(body, path);
    }
}
