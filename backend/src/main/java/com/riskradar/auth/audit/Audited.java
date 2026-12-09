package com.riskradar.auth.audit;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * 감사 로그를 남길 컨트롤러 메서드에 붙인다 (docs/service-design.md 4장).
 * 성공·실패(4xx·5xx) 모두 상태 코드와 함께 기록된다.
 * <p>{@code /api/admin/**}의 변경 요청은 붙이지 않아도 {@link AuditAction#ADMIN_REQUEST}로 기록된다.
 * 더 구체적인 행위로 남기려면 붙인다. 관리자 조회(GET)는 붙여야만 기록된다.
 *
 * <pre>{@code
 * @Audited(action = AuditAction.COMPANY_VIEW, target = "corpCode")
 * @GetMapping("/api/companies/{corpCode}")
 * }</pre>
 */
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
@Documented
public @interface Audited {

    AuditAction action();

    /** {@code target_id}로 남길 경로 변수 이름 (예: {@code corpCode}). 없으면 비운다. */
    String target() default "";
}
