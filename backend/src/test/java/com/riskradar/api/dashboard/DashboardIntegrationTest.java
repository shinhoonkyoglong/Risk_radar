package com.riskradar.api.dashboard;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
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

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;
import com.riskradar.api.company.CompanyQueryService;
import com.riskradar.api.company.CompanySummary;

/** 대시보드(F210)와 데이터 기준일(합의서 10장)을 실제 MySQL로 확인한다. 다른 테스트와 DB를 같이 쓰므로 내 기업만 골라 본다 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class DashboardIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();
    private static final LocalDate TODAY = LocalDate.now();

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    @Autowired
    CompanyQueryService companyQueryService;

    final List<String> corps = new ArrayList<>();
    long memberId;
    String token;

    @BeforeEach
    void member() throws Exception {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES ('USER', 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """);
        memberId = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + memberId + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        token = JsonPath.read(body, "$.data.accessToken");
    }

    /** 다른 테스트가 대상 기업 수를 세므로 남기지 않는다 */
    @AfterEach
    void cleanUp() {
        for (String corp : corps) {
            for (String table : List.of("company", "company_risk_latest", "risk_event", "disclosure_staging",
                    "member_portfolio")) {
                jdbc.update("DELETE FROM " + table + " WHERE corp_code = ?", corp);
            }
        }
        jdbc.update("DELETE FROM batch_job_log WHERE job_name = 'DASHBOARD_TEST'");
    }

    @Test
    void portfolioGradesCountOnlyMyTargetCompanies() throws Exception {
        mine(company(true, "DANGER", null, null));
        mine(company(true, "DANGER", null, null));
        mine(company(true, "WATCH", null, null));
        mine(company(true, null, null, null));          // 점수 계산 전
        mine(company(false, "DANGER", null, null));     // 대상 기업에서 빠짐
        company(true, "CAUTION", null, null);           // 남의 담당

        perform("/api/dashboard").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.portfolio.total").value(4))
                .andExpect(jsonPath("$.data.portfolio.grades.NORMAL").value(0))
                .andExpect(jsonPath("$.data.portfolio.grades.WATCH").value(1))
                .andExpect(jsonPath("$.data.portfolio.grades.CAUTION").value(0))
                .andExpect(jsonPath("$.data.portfolio.grades.DANGER").value(2))
                .andExpect(jsonPath("$.data.portfolio.unscored").value(1));
    }

    @Test
    void downgradesAreRecentWorseningsWithMineFirst() throws Exception {
        String other = company(true, "DANGER", TODAY, "CAUTION");
        String mine = mine(company(true, "WATCH", TODAY.minusDays(7), "NORMAL"));
        String upgraded = mine(company(true, "WATCH", TODAY, "DANGER"));
        String old = mine(company(true, "DANGER", TODAY.minusDays(8), "NORMAL"));
        String excluded = company(false, "DANGER", TODAY, "NORMAL");

        // 공유 DB에 다른 테스트의 하락 기업이 20곳을 넘어도 흔들리지 않게, 거르는 조건은 개수 제한 없이 본다
        List<String> all = companyQueryService
                .recentDowngrades(memberId, TODAY.minusDays(DashboardService.DOWNGRADE_DAYS), Integer.MAX_VALUE)
                .stream().map(CompanySummary::corpCode).filter(corps::contains).toList();
        assertThat(all).containsExactly(mine, other).doesNotContain(upgraded, old, excluded);

        // 화면 응답: 이 회원의 담당 하락 기업은 mine 하나뿐이므로 맨 앞에 와야 한다
        String body = body("/api/dashboard");
        List<String> codes = JsonPath.read(body, "$.data.downgrades[*].corpCode");
        assertThat(codes.get(0)).isEqualTo(mine);
        assertThat(JsonPath.<String>read(body, "$.data.downgrades[0].grade")).isEqualTo("WATCH");
        assertThat(JsonPath.<String>read(body, "$.data.downgrades[0].lastGradeChangeFrom")).isEqualTo("NORMAL");
        assertThat(JsonPath.<Boolean>read(body, "$.data.downgrades[0].mine")).isTrue();
    }

    @Test
    void riskEventsAreRecentHighActiveOriginalsWithMineFirst() throws Exception {
        String mine = mine(company(true, null, null, null));
        String other = company(true, null, null, null);
        String critical = event(other, TODAY, "CRITICAL", "ACTIVE", null, "회생절차개시신청");
        String high = event(mine, TODAY.minusDays(3), "HIGH", "ACTIVE", null, "횡령ㆍ배임혐의발생");
        event(mine, TODAY.minusDays(4), "CRITICAL", "ACTIVE", null, null);          // 기간 밖
        event(mine, TODAY, "MEDIUM", "ACTIVE", null, null);                         // 심각도 낮음
        event(mine, TODAY, "CRITICAL", "NEEDS_REVIEW", null, null);                 // 검수 전
        event(mine, TODAY, "CRITICAL", "WITHDRAWN", null, null);                    // 철회
        event(mine, TODAY, "CRITICAL", "ACTIVE", "20260101000001", null);           // 정정 공시

        String body = body("/api/dashboard");
        List<String> rcepts = JsonPath.read(body, "$.data.riskEvents[*].rceptNo");
        List<String> ours = rcepts.stream().filter(r -> List.of(critical, high).contains(r)).toList();

        assertThat(ours).containsExactly(high, critical);
        assertThat(rcepts.get(0)).isEqualTo(high);
        assertThat(JsonPath.<String>read(body, "$.data.riskEvents[0].title")).isEqualTo("횡령ㆍ배임혐의발생");
        assertThat(JsonPath.<Boolean>read(body, "$.data.riskEvents[0].mine")).isTrue();
    }

    @Test
    void systemStatusFollowsAgreementShape() throws Exception {
        LocalDateTime startedAt = LocalDateTime.now().minusHours(1).withSecond(12).withNano(0);
        jdbc.update("INSERT INTO batch_job_log (job_name, status, started_at, ended_at) VALUES ('DASHBOARD_TEST', "
                + "'SUCCESS', ?, ?)", startedAt, startedAt.plusMinutes(1));

        perform("/api/system/status").andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataBaseDate").exists())
                .andExpect(jsonPath("$.data.lastSuccessAt.DASHBOARD_TEST")
                        .value(startedAt.format(DateTimeFormatter.ISO_LOCAL_DATE_TIME) + "+09:00"))
                .andExpect(jsonPath("$.data.delayed").isBoolean());
        mockMvc.perform(get("/api/system/status")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/dashboard")).andExpect(status().isUnauthorized());
    }

    private String company(boolean target, String grade, LocalDate changedAt, String changedFrom) {
        String corp = "DB%06d".formatted(SEQ.incrementAndGet());
        corps.add(corp);
        jdbc.update("""
                INSERT INTO company (corp_code, stock_code, corp_name, market, listing_status, is_target, updated_at)
                VALUES (?, ?, ?, 'KOSPI', 'LISTED', ?, NOW())
                """, corp, corp.substring(2), "대시보드" + corp, target);
        if (grade != null) {
            jdbc.update("""
                    INSERT INTO company_risk_latest (corp_code, base_date, total_score, grade, prev_grade,
                        last_grade_change_date, last_grade_change_from, updated_at)
                    VALUES (?, ?, 50, ?, NULL, ?, ?, NOW())
                    """, corp, TODAY, grade, changedAt, changedFrom);
        }
        return corp;
    }

    private String mine(String corp) {
        jdbc.update("INSERT INTO member_portfolio (member_id, corp_code, created_at) VALUES (?, ?, NOW())", memberId, corp);
        return corp;
    }

    private String event(String corp, LocalDate date, String severity, String status, String origin, String title) {
        String rcept = date.format(DateTimeFormatter.BASIC_ISO_DATE) + "3%05d".formatted(SEQ.incrementAndGet());
        jdbc.update("""
                INSERT INTO risk_event (corp_code, rcept_no, event_type, severity, event_date, disclosed_date, status,
                    origin_rcept_no, created_at, updated_at)
                VALUES (?, ?, 'REHABILITATION', ?, ?, ?, ?, ?, NOW(), NOW())
                """, corp, rcept, severity, date, date, status, origin);
        if (title != null) {
            jdbc.update("""
                    INSERT INTO disclosure_staging (rcept_no, corp_code, report_name, title_normalized, filer_name,
                        is_exchange, rcept_date, collected_at)
                    VALUES (?, ?, ?, ?, '대시보드', FALSE, ?, NOW())
                    """, rcept, corp, title, title, date);
        }
        return rcept;
    }

    private String body(String url) throws Exception {
        return perform(url).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions perform(String url) throws Exception {
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
