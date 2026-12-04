package com.riskradar.api.portfolio;

import java.util.List;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.riskradar.api.company.CompanySummary;
import com.riskradar.auth.AuthMember;
import com.riskradar.auth.audit.AuditAction;
import com.riskradar.auth.audit.Audited;
import com.riskradar.common.response.ApiResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;

@Tag(name = "담당 기업", description = "내 담당 기업 (최대 50곳)")
@RestController
@RequestMapping("/api/members/me/portfolio")
public class PortfolioController {

    private final PortfolioService portfolioService;

    public PortfolioController(PortfolioService portfolioService) {
        this.portfolioService = portfolioService;
    }

    @Operation(summary = "담당 기업 목록", description = "기업명 순. 목록 항목은 기업 목록 API와 같다.")
    @GetMapping
    public ApiResponse<List<CompanySummary>> list(@AuthenticationPrincipal AuthMember me) {
        return ApiResponse.ok(portfolioService.list(me.id()));
    }

    @Operation(summary = "담당 기업 추가", description = "대상 기업만 (아니면 404 COMPANY_NOT_FOUND). "
            + "50곳이 차 있으면 409 PORTFOLIO_LIMIT_EXCEEDED. 이미 있으면 그대로 성공.")
    @Audited(action = AuditAction.PORTFOLIO_ADD, target = "corpCode")
    @PostMapping("/{corpCode}")
    public ApiResponse<Void> add(@AuthenticationPrincipal AuthMember me, @PathVariable String corpCode) {
        portfolioService.add(me.id(), corpCode);
        return ApiResponse.ok();
    }

    @Operation(summary = "담당 기업 해제", description = "없는 기업이어도 성공.")
    @Audited(action = AuditAction.PORTFOLIO_REMOVE, target = "corpCode")
    @DeleteMapping("/{corpCode}")
    public ApiResponse<Void> remove(@AuthenticationPrincipal AuthMember me, @PathVariable String corpCode) {
        portfolioService.remove(me.id(), corpCode);
        return ApiResponse.ok();
    }
}
