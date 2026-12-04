package com.riskradar.api.notification;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;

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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.jayway.jsonpath.JsonPath;
import com.riskradar.TestcontainersConfiguration;

/** 알림 설정 API (F104)를 실제 MySQL과 보안 필터로 확인한다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(TestcontainersConfiguration.class)
class NotificationSettingIntegrationTest {

    private static final String URL = "/api/members/me/notification-setting";

    @Autowired
    MockMvc mockMvc;

    @Autowired
    JdbcTemplate jdbc;

    long memberId;
    String token;

    @BeforeEach
    void login() throws Exception {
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

    @Test
    void defaultsUntilChangedThenKeepsLastValue() throws Exception {
        perform(get(URL)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.gradeDownEnabled").value(true))
                .andExpect(jsonPath("$.data.highEventEnabled").value(false));

        update("{\"gradeDownEnabled\":false,\"highEventEnabled\":true}").andExpect(status().isOk());
        update("{\"gradeDownEnabled\":false,\"highEventEnabled\":false}").andExpect(status().isOk());

        perform(get(URL)).andExpect(jsonPath("$.data.gradeDownEnabled").value(false))
                .andExpect(jsonPath("$.data.highEventEnabled").value(false));
        assertThat(count("audit_log")).isGreaterThanOrEqualTo(2);
    }

    @Test
    void rejectsMissingValueAndAnonymous() throws Exception {
        update("{\"gradeDownEnabled\":false}").andExpect(status().isBadRequest());
        assertThat(count("notification_setting")).isZero();
        mockMvc.perform(get(URL)).andExpect(status().isUnauthorized());
    }

    @Test
    void withdrawalRemovesSetting() throws Exception {
        update("{\"gradeDownEnabled\":false,\"highEventEnabled\":true}").andExpect(status().isOk());

        perform(delete("/api/members/me")).andExpect(status().isOk());

        assertThat(count("notification_setting")).isZero();
    }

    private ResultActions update(String json) throws Exception {
        return perform(put(URL).contentType(MediaType.APPLICATION_JSON).content(json));
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request.header(HttpHeaders.AUTHORIZATION, "Bearer " + token));
    }

    private int count(String table) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM " + table + " WHERE member_id = ?", Integer.class, memberId);
    }
}
