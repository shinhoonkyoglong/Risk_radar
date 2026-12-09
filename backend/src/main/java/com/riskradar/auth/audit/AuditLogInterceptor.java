package com.riskradar.auth.audit;

import java.util.Map;

import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * 요청이 끝난 뒤 감사 로그를 남긴다 (docs/service-design.md 4장).
 * <ul>
 *   <li>{@link Audited}가 붙은 컨트롤러 메서드</li>
 *   <li>{@code /api/admin/**}의 변경 요청(GET·HEAD 외)은 어노테이션이 없어도 ({@link AuditAction#ADMIN_REQUEST})</li>
 * </ul>
 * 관리자 조회(GET·HEAD)는 어노테이션이 없으면 남기지 않는다. 배치 모니터링처럼 화면이 주기적으로 다시 읽으면
 * 의미 없는 행이 계속 쌓여 정작 찾아야 할 변경 기록이 묻히기 때문이다.
 * 보안 필터에서 막힌 요청은 여기까지 오지 않는다. 관리자 API 권한 거부는 {@code SecurityConfig}에서 따로 기록한다.
 */
@Component
public class AuditLogInterceptor implements HandlerInterceptor {

    public static final String ADMIN_PATH_PREFIX = "/api/admin/";

    private final AuditLogRecorder recorder;

    public AuditLogInterceptor(AuditLogRecorder recorder) {
        this.recorder = recorder;
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler,
            Exception ex) {
        Audited audited = handler instanceof HandlerMethod method ? method.getMethodAnnotation(Audited.class) : null;
        AuditAction action;
        String targetId = null;
        if (audited != null) {
            action = audited.action();
            targetId = pathVariable(request, audited.target());
        } else if (isAdminRequest(request) && !isRead(request)) {
            action = AuditAction.ADMIN_REQUEST;
        } else {
            return;
        }
        recorder.record(request, action, targetId, resultStatus(response, ex));
    }

    public static boolean isAdminRequest(HttpServletRequest request) {
        return request.getRequestURI().startsWith(ADMIN_PATH_PREFIX);
    }

    private static boolean isRead(HttpServletRequest request) {
        String method = request.getMethod();
        return HttpMethod.GET.matches(method) || HttpMethod.HEAD.matches(method);
    }

    /** 처리되지 않은 예외로 끝났는데 상태가 아직 성공이면 500으로 본다. */
    private static int resultStatus(HttpServletResponse response, Exception ex) {
        int status = response.getStatus();
        return ex != null && status < 400 ? HttpStatus.INTERNAL_SERVER_ERROR.value() : status;
    }

    @SuppressWarnings("unchecked")
    private static String pathVariable(HttpServletRequest request, String name) {
        if (!StringUtils.hasText(name)) {
            return null;
        }
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return variables instanceof Map<?, ?> map ? (String) ((Map<String, String>) map).get(name) : null;
    }
}
