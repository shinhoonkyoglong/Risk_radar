package com.riskradar.admin.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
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
import com.riskradar.pipeline.batch.PipelineJobConfig;

/**
 * 배치 모니터링 조회(F212)를 실제 MySQL로 확인한다. 다른 테스트와 DB를 같이 쓰므로
 * 이력 조회는 이 테스트만 쓰는 Job 이름으로, 현황은 다른 테스트가 돌리지 않는 백테스트 Job으로 본다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class BatchMonitorIntegrationTest {

    private static final String TEST_JOB = "MONITOR_TEST";
    private static final String BACKTEST = PipelineJobConfig.BACKTEST;

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    final List<Long> insertedLogs = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (Long id : insertedLogs) {
            jdbc.update("DELETE FROM batch_job_log WHERE id = ?", id);
        }
        jdbc.update("DELETE FROM batch_job_log WHERE job_name = ?", TEST_JOB);
    }

    @Test
    void overviewShowsLastRunLastSuccessAndRecentFailuresPerJob() throws Exception {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        log(BACKTEST, "SUCCESS", now.minusDays(10), 10, 10, 0, null);                 // 기간 밖 성공
        log(BACKTEST, "FAILED", now.minusDays(8), 0, 0, 0, "기간 밖 실패");            // 7일 밖이라 세지 않음
        long success = log(BACKTEST, "SUCCESS", now.minusDays(3), 249, 249, 0, null);
        log(BACKTEST, "FAILED", now.minusDays(2), 5, 0, 5, "IllegalStateException: 실패 1");
        long last = log(BACKTEST, "FAILED", now.minusHours(1), 3, 0, 3, "IllegalStateException: 실패 2");

        String body = body(admin(), "/api/admin/batch/jobs");
        Map<String, Object> backtest = JsonPath.<List<Map<String, Object>>>read(body,
                "$.data.jobs[?(@.jobName == '" + BACKTEST + "')]").get(0);

        assertThat(backtest.get("schedule")).isNull();                               // 정기 실행 없음
        assertThat(backtest.get("running")).isEqualTo(false);
        assertThat(((Number) backtest.get("recentFailures")).longValue()).isEqualTo(2);
        assertThat(JsonPath.<Integer>read(body, "$.data.failureWindowDays")).isEqualTo(7);
        assertThat(JsonPath.<Boolean>read(body, "$.data.schedulerEnabled")).isFalse();   // test 프로필은 꺼짐
        assertThat(JsonPath.<List<?>>read(body, "$.data.alerts")).isNotNull();

        String prefix = "$.data.jobs[?(@.jobName == '" + BACKTEST + "')]";
        assertThat(JsonPath.<List<Integer>>read(body, prefix + ".lastRun.id").get(0).longValue()).isEqualTo(last);
        assertThat(JsonPath.<List<String>>read(body, prefix + ".lastRun.status")).containsExactly("FAILED");
        assertThat(JsonPath.<List<Integer>>read(body, prefix + ".lastRun.failCount")).containsExactly(3);
        assertThat(JsonPath.<List<Integer>>read(body, prefix + ".lastRun.durationSeconds")).containsExactly(60);
        // 파이프라인 테스트가 먼저 돌았으면 그 백테스트 성공이 더 최근일 수 있으므로, 3일 전 성공 이후인지만 본다
        String lastSuccessAt = JsonPath.<List<String>>read(body, prefix + ".lastSuccessAt").get(0);
        assertThat(lastSuccessAt.substring(0, 10)).isGreaterThanOrEqualTo(now.minusDays(3).toLocalDate().toString());
        assertThat(success).isLessThan(last);
    }

    @Test
    void scheduledJobsComeFirstWithTheirSchedule() throws Exception {
        String body = body(admin(), "/api/admin/batch/jobs");
        List<String> names = JsonPath.read(body, "$.data.jobs[*].jobName");
        List<Object> schedules = JsonPath.read(body, "$.data.jobs[*].schedule");

        assertThat(names).contains(PipelineJobConfig.DISCLOSURE_COLLECT, PipelineJobConfig.RISK_SCORE, BACKTEST);
        assertThat(names.get(names.size() - 1)).isEqualTo(BACKTEST);                // 정기 실행 없는 Job은 뒤로
        assertThat(schedules.get(names.indexOf(PipelineJobConfig.RISK_SCORE))).isEqualTo("매일 08:10");
    }

    @Test
    void runsAreNewestFirstAndFilterableByJobAndStatus() throws Exception {
        LocalDateTime now = LocalDateTime.now().withNano(0);
        long oldest = log(TEST_JOB, "SUCCESS", now.minusHours(3), 1, 1, 0, null);
        long held = log(TEST_JOB, "HELD", now.minusHours(2), 1, 1, 0, "품질 게이트: 건수 급감");
        long running = runningLog(TEST_JOB, now.minusMinutes(5));

        String all = body(admin(), "/api/admin/batch/jobs/runs?jobName=" + TEST_JOB + "&size=2");
        assertThat(JsonPath.<Integer>read(all, "$.data.totalElements")).isEqualTo(3);
        assertThat(JsonPath.<List<Integer>>read(all, "$.data.content[*].id").stream().map(Integer::longValue))
                .containsExactly(running, held);
        assertThat(JsonPath.<Object>read(all, "$.data.content[0].endedAt")).isNull();
        assertThat(JsonPath.<Object>read(all, "$.data.content[0].durationSeconds")).isNull();

        String second = body(admin(), "/api/admin/batch/jobs/runs?jobName=" + TEST_JOB + "&size=2&page=1");
        assertThat(JsonPath.<List<Integer>>read(second, "$.data.content[*].id").stream().map(Integer::longValue))
                .containsExactly(oldest);

        String onlyHeld = body(admin(), "/api/admin/batch/jobs/runs?jobName=" + TEST_JOB + "&status=HELD");
        assertThat(JsonPath.<List<String>>read(onlyHeld, "$.data.content[*].message"))
                .containsExactly("품질 게이트: 건수 급감");
    }

    @Test
    void invalidPagingOrStatusIsBadRequest() throws Exception {
        String token = admin();
        perform(token, "/api/admin/batch/jobs/runs?size=101").andExpect(status().isBadRequest());
        perform(token, "/api/admin/batch/jobs/runs?page=-1").andExpect(status().isBadRequest());
        perform(token, "/api/admin/batch/jobs/runs?status=DONE").andExpect(status().isBadRequest());
    }

    @Test
    void onlyAdminsCanSeeBatchMonitor() throws Exception {
        String user = login("USER");
        perform(user, "/api/admin/batch/jobs").andExpect(status().isForbidden());
        perform(user, "/api/admin/batch/jobs/runs").andExpect(status().isForbidden());
        mockMvc.perform(get("/api/admin/batch/jobs/runs")).andExpect(status().isUnauthorized());
    }

    private long log(String job, String status, LocalDateTime startedAt, int read, int write, int fail,
            String message) {
        jdbc.update("""
                INSERT INTO batch_job_log (job_name, status, started_at, ended_at, read_count, write_count, fail_count,
                    message)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, job, status, startedAt, startedAt.plusMinutes(1), read, write, fail, message);
        return lastId();
    }

    private long runningLog(String job, LocalDateTime startedAt) {
        jdbc.update("INSERT INTO batch_job_log (job_name, status, started_at) VALUES (?, 'RUNNING', ?)", job, startedAt);
        return lastId();
    }

    private long lastId() {
        long id = jdbc.queryForObject("SELECT MAX(id) FROM batch_job_log", Long.class);
        insertedLogs.add(id);
        return id;
    }

    private String admin() throws Exception {
        return login("ADMIN");
    }

    private String login(String role) throws Exception {
        jdbc.update("""
                INSERT INTO member (role, status, department, privacy_agreed_at, created_at, updated_at)
                VALUES (?, 'ACTIVE', '여신관리부', NOW(), NOW(), NOW())
                """, role);
        long memberId = jdbc.queryForObject("SELECT MAX(id) FROM member", Long.class);
        String body = mockMvc.perform(post("/api/auth/dev-login").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"memberId\":" + memberId + "}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return JsonPath.read(body, "$.data.accessToken");
    }

    private String body(String token, String url) throws Exception {
        return perform(token, url).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);
    }

    private ResultActions perform(String token, String url) throws Exception {
        return mockMvc.perform(get(url).header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }
}
