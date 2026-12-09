package com.riskradar.api.report;

import java.time.LocalDate;

import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.auth.AuthMember;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "주간 리포트", description = "내 담당 기업의 한 주 변화 (F216)")
@RestController
@RequestMapping("/api/reports")
public class WeeklyReportController {

    private final WeeklyReportService service;

    public WeeklyReportController(WeeklyReportService service) {
        this.service = service;
    }

    @Operation(summary = "주간 리포트", description = "date(yyyy-MM-dd)가 속한 주(월~일). 없으면 지난주. "
            + "2020-01-01 이후부터 이번 주까지 (아니면 400 INVALID_REQUEST). 이번 주는 오늘까지 본다.")
    @GetMapping("/weekly")
    public ApiResponse<WeeklyReport> weekly(@AuthenticationPrincipal AuthMember me,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {
        return ApiResponse.ok(service.weekly(me.id(), date));
    }
}
