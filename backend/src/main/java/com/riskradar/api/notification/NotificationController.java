package com.riskradar.api.notification;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.common.response.ApiResponse;
import com.riskradar.common.response.PageResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "알림", description = "담당 기업의 등급 하락·위험 이벤트 알림")
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;

    public NotificationController(NotificationService service) {
        this.service = service;
    }

    @Operation(summary = "알림 목록", description = "최근 알림부터.")
    @GetMapping
    public ApiResponse<PageResponse<Notification>> list(@AuthenticationPrincipal AuthMember me,
            @RequestParam(defaultValue = "0") int page, @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.ok(service.list(me.id(), page, size));
    }

    @Operation(summary = "안 읽은 알림 수", description = "화면이 60초마다, 그리고 화면을 옮길 때 부른다.")
    @GetMapping("/unread-count")
    public ApiResponse<UnreadCount> unreadCount(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(new UnreadCount(service.unreadCount(me.id())));
    }

    @Operation(summary = "읽음 처리", description = "본인 알림이 아니면 404 NOTIFICATION_NOT_FOUND.")
    @PatchMapping("/{id}/read")
    public ApiResponse<Void> read(@AuthenticationPrincipal AuthMember me, @PathVariable long id) {
        service.read(me.id(), id);
        return ApiResponse.ok();
    }

    public record UnreadCount(long count) {
    }
}
