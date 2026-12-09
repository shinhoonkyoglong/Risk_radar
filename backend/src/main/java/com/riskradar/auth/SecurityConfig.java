package com.riskradar.auth;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.AuditLogInterceptor;
import com.riskradar.auth.audit.AuditLogRecorder;
import com.riskradar.common.exception.ErrorCode;

import jakarta.servlet.http.HttpServletResponse;

/**
 * 보안 설정 (docs/service-design.md 2장).
 * <ul>
 *   <li>세션 없음(STATELESS). Access 토큰은 {@code Authorization: Bearer} JWT</li>
 *   <li>요청마다 회원 상태·권한을 DB에서 확인 ({@link MemberAuthenticationConverter})</li>
 *   <li>{@code PENDING} 회원은 내 정보 조회·추가 정보 입력만 가능, 나머지는 403 {@code ONBOARDING_REQUIRED}</li>
 *   <li>{@code /api/admin/**}는 {@code ROLE_ADMIN} (합의서 9장)</li>
 *   <li>인증 실패·권한 없음도 공통 응답 형식</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfig {

    private static final String[] PUBLIC_PATHS = {
            "/actuator/health",
            "/swagger-ui.html",
            "/swagger-ui/**",
            "/v3/api-docs/**",
            "/error"
    };

    /** 로그인 전에 부르는 인증 API. dev-login은 빈이 없으면(로컬 외) 404가 난다. */
    private static final String[] AUTH_ENTRY_PATHS = {
            "/api/auth/kakao",
            "/api/auth/refresh",
            "/api/auth/logout",
            "/api/auth/dev-login"
    };

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
            MemberAuthenticationConverter memberAuthenticationConverter, AuditLogRecorder auditLogRecorder)
            throws Exception {
        AuthenticationEntryPoint unauthorized = (request, response, e) -> writeError(response, ErrorCode.UNAUTHORIZED);
        AccessDeniedHandler forbidden = (request, response, e) -> {
            writeError(response, isPending() ? ErrorCode.ONBOARDING_REQUIRED : ErrorCode.FORBIDDEN);
            // 관리자 API 권한 거부는 컨트롤러까지 오지 않으므로 여기서 감사 로그를 남긴다 (docs/service-design.md 4장)
            if (AuditLogInterceptor.isAdminRequest(request)) {
                auditLogRecorder.record(request, AuditAction.ADMIN_REQUEST, null, response.getStatus());
            }
        };

        http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers(PUBLIC_PATHS).permitAll()
                        .requestMatchers(HttpMethod.POST, AUTH_ENTRY_PATHS).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/members/me").hasAnyRole("USER", "PENDING")
                        .requestMatchers("/api/members/me/onboarding").hasRole("PENDING")
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().hasRole("USER"))
                .oauth2ResourceServer(oauth2 -> oauth2
                        .jwt(jwt -> jwt.jwtAuthenticationConverter(memberAuthenticationConverter))
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden))
                .exceptionHandling(handling -> handling
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler(forbidden));
        return http.build();
    }

    private static boolean isPending() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getAuthorities().stream()
                .anyMatch(authority -> MemberAuthenticationConverter.ROLE_PENDING.equals(authority.getAuthority()));
    }

    /** 필터 단계라 {@code GlobalExceptionHandler}를 거치지 않으므로 같은 형식을 직접 쓴다. */
    private static void writeError(HttpServletResponse response, ErrorCode code) throws IOException {
        response.setStatus(code.status().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write(
                "{\"success\":false,\"data\":null,\"error\":{\"code\":\"" + code.name()
                        + "\",\"message\":\"" + code.message() + "\"}}");
    }
}
