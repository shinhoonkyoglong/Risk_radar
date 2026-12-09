package com.riskradar.api.notification;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;

@Tag(name = "알림 설정", description = "등급 하락·위험 이벤트 알림 켜고 끄기")
@RestController
@RequestMapping("/api/members/me/notification-setting")
public class NotificationSettingController {

    private final NotificationSettingService service;

    public NotificationSettingController(NotificationSettingService service) {
        this.service = service;
    }

    @Operation(summary = "알림 설정", description = "바꾼 적이 없으면 기본값 (등급 하락 켜짐, HIGH 이벤트 꺼짐).")
    @GetMapping
    public ApiResponse<NotificationSetting> get(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(service.get(me.id()));
    }

    @Operation(summary = "알림 설정 변경", description = "두 값을 모두 보낸다. CRITICAL 이벤트는 항상 알린다.")
    @Audited(action = AuditAction.MEMBER_UPDATE)
    @PutMapping
    public ApiResponse<NotificationSetting> update(@AuthenticationPrincipal AuthMember me,
            @Valid @RequestBody NotificationSetting setting) {
        return ApiResponse.ok(service.update(me.id(), setting));
    }
}
