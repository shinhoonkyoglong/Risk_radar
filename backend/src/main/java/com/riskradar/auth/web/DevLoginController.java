package com.riskradar.auth.web;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthService;
import com.riskradar.auth.AuthService.LoginResult;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.AuditLogRecorder;
import com.riskradar.auth.audit.Audited;
import com.riskradar.auth.web.AuthDtos.DevLoginRequest;
import com.riskradar.auth.web.AuthDtos.TokenResponse;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

/**
 * 로컬 개발 로그인 (docs/service-design.md 2-4). 카카오 없이 seed 회원으로 로그인한다.
 * <p>{@code riskradar.auth.dev-login.enabled=true}일 때만 빈이 생긴다 (local 프로필).
 * dev 서버에서는 엔드포인트 자체가 없다.
 */
@Tag(name = "인증")
@RestController
@ConditionalOnProperty(prefix = "riskradar.auth.dev-login", name = "enabled", havingValue = "true")
public class DevLoginController {

    private final AuthService authService;
    private final AuthController authController;

    public DevLoginController(AuthService authService, AuthController authController) {
        this.authService = authService;
        this.authController = authController;
    }

    @Operation(summary = "[로컬 전용] 개발 로그인", description = "회원 id로 바로 로그인한다. local 프로필에서만 있다.")
    @Audited(action = AuditAction.LOGIN)
    @PostMapping("/api/auth/dev-login")
    public ResponseEntity<ApiResponse<TokenResponse>> devLogin(@Valid @RequestBody DevLoginRequest request) {
        LoginResult result = authService.devLogin(request.memberId());
        AuditLogRecorder.setMemberId(result.member().getId());
        return authController.withRefreshCookie(result);
    }
}
