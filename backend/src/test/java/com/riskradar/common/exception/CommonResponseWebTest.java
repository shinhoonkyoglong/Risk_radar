package com.riskradar.common.exception;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.MemberAuthenticationConverter;
import com.riskradar.auth.SecurityConfig;
import com.riskradar.auth.audit.AuditLogRecorder;
import com.riskradar.common.response.ApiResponse;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;

/** 공통 응답 형식, 예외 변환, 보안 응답, JSON 일시 형식을 실제 MVC 설정으로 확인한다. */
@WebMvcTest(controllers = CommonResponseWebTest.SampleController.class)
@Import({SecurityConfig.class, CommonResponseWebTest.SampleController.class})
class CommonResponseWebTest {

    @Autowired
    MockMvc mockMvc;

    // 보안 설정이 쓰는 빈. 이 테스트는 @WithMockUser로 인증하므로 실제 JWT·DB는 필요 없다
    @MockitoBean
    JwtDecoder jwtDecoder;

    @MockitoBean
    MemberAuthenticationConverter memberAuthenticationConverter;

    // 감사 로그 인터셉터·권한 거부 처리가 쓰는 빈 (DB 없이 확인)
    @MockitoBean
    AuditLogRecorder auditLogRecorder;

    @RestController
    static class SampleController {

        record TimeBody(LocalDateTime at) {
        }

        record CreateRequest(@NotBlank String name) {
        }

        @GetMapping("/api/sample/time")
        ApiResponse<TimeBody> time() {
            return ApiResponse.ok(new TimeBody(LocalDateTime.of(2026, 12, 8, 14, 0, 12)));
        }

        @GetMapping("/api/sample/missing-company")
        ApiResponse<Void> missingCompany() {
            throw new BusinessException(ErrorCode.COMPANY_NOT_FOUND);
        }

        @PostMapping("/api/sample/create")
        ApiResponse<Void> create(@Valid @RequestBody CreateRequest request) {
            return ApiResponse.ok();
        }

        @GetMapping("/api/admin/sample")
        ApiResponse<Void> admin() {
            return ApiResponse.ok();
        }
    }

    @Test
    @WithMockUser
    void successUsesCommonFormatAndKstOffset() throws Exception {
        mockMvc.perform(get("/api/sample/time"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.at").value("2026-12-08T14:00:12+09:00"))
                .andExpect(jsonPath("$.error").doesNotExist());
    }

    @Test
    @WithMockUser
    void businessExceptionBecomesErrorBody() throws Exception {
        mockMvc.perform(get("/api/sample/missing-company"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.data").doesNotExist())
                .andExpect(jsonPath("$.error.code").value("COMPANY_NOT_FOUND"))
                .andExpect(jsonPath("$.error.message").value("기업을 찾을 수 없습니다."));
    }

    @Test
    @WithMockUser
    void validationFailureIsInvalidRequest() throws Exception {
        mockMvc.perform(post("/api/sample/create").contentType(MediaType.APPLICATION_JSON).content("{\"name\":\"\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("INVALID_REQUEST"));
    }

    @Test
    void unauthenticatedRequestGets401InCommonFormat() throws Exception {
        mockMvc.perform(get("/api/sample/time"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.success").value(false))
                .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"));
    }

    @Test
    @WithMockUser(roles = "USER")
    void adminApiRequiresAdminRole() throws Exception {
        mockMvc.perform(get("/api/admin/sample"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.error.code").value("FORBIDDEN"));
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanCallAdminApi() throws Exception {
        mockMvc.perform(get("/api/admin/sample"))
                .andExpect(status().isOk());
    }
}
