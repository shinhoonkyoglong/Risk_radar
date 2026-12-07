package com.riskradar.api.dashboard;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "대시보드", description = "대시보드, 데이터 기준일")
@RestController
public class DashboardController {

    private final DashboardService dashboardService;

    public DashboardController(DashboardService dashboardService) {
        this.dashboardService = dashboardService;
    }

    @Operation(summary = "대시보드", description = """
            담당 기업 등급 분포, 최근 7일 등급 하락 기업, 최근 3일 위험 이벤트(높음 이상) (F210).
            하락 기업과 이벤트는 대상 기업 전체에서 담당 기업을 먼저, 각각 최대 20개.""")
    @GetMapping("/api/dashboard")
    public ApiResponse<Dashboard> dashboard(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(dashboardService.get(me.id()));
    }
}
