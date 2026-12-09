package com.riskradar.auth.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthService;
import com.riskradar.auth.AuthService.LoginResult;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.AuditLogRecorder;
import com.riskradar.auth.audit.Audited;
import com.riskradar.auth.web.AuthDtos.KakaoLoginRequest;
import com.riskradar.auth.web.AuthDtos.TokenResponse;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "인증", description = "카카오 로그인, 토큰 재발급, 로그아웃")
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;
    private final RefreshTokenCookies cookies;

    public AuthController(AuthService authService, RefreshTokenCookies cookies) {
        this.authService = authService;
        this.cookies = cookies;
    }

    @Operation(summary = "카카오 로그인", description = "인가 코드로 로그인한다. 처음이면 자동 가입되고 member.status가 PENDING이다. "
            + "Refresh 토큰은 httpOnly 쿠키로 내려간다.")
    @Audited(action = AuditAction.LOGIN)
    @PostMapping("/kakao")
    public ResponseEntity<ApiResponse<TokenResponse>> kakaoLogin(@Valid @RequestBody KakaoLoginRequest request) {
        LoginResult result = authService.loginWithKakao(request.code());
        AuditLogRecorder.setMemberId(result.member().getId());
        return withRefreshCookie(result);
    }

    @Operation(summary = "Access 토큰 재발급", description = "Refresh 쿠키로 새 Access 토큰을 받는다. Refresh 토큰도 새로 바뀐다. "
            + "여러 탭에서 동시에 부르지 않도록 프런트엔드에서 한 번만 호출한다.")
    @PostMapping("/refresh")
    public ResponseEntity<ApiResponse<TokenResponse>> refresh(
            @CookieValue(name = "${riskradar.auth.refresh.cookie-name:refresh_token}", required = false) String refreshToken) {
        return withRefreshCookie(authService.refresh(refreshToken));
    }

    @Operation(summary = "로그아웃", description = "Refresh 토큰을 폐기하고 쿠키를 지운다.")
    @Audited(action = AuditAction.LOGOUT)
    @PostMapping("/logout")
    public ResponseEntity<ApiResponse<Void>> logout(
            @CookieValue(name = "${riskradar.auth.refresh.cookie-name:refresh_token}", required = false) String refreshToken) {
        authService.logout(refreshToken);
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.clear().toString())
                .body(ApiResponse.ok());
    }

    ResponseEntity<ApiResponse<TokenResponse>> withRefreshCookie(LoginResult result) {
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, cookies.create(result.refreshToken()).toString())
                .body(ApiResponse.ok(TokenResponse.from(result)));
    }
}
